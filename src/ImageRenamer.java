/*
 * Image Renamer - rename JPG photos one at a time.
 * Copyright (C) 2026 minguinrd
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

import javax.imageio.ImageIO;
import javax.imageio.ImageReadParam;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.text.*;
import java.awt.*;
import java.awt.datatransfer.DataFlavor;
import java.awt.dnd.DnDConstants;
import java.awt.event.*;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.*;
import java.time.LocalDate;
import java.util.List;
import java.util.*;
import java.util.function.Consumer;
import java.util.prefs.Preferences;
import java.util.stream.Collectors;
import java.util.stream.Stream;

public class ImageRenamer extends JFrame {

    private static final String PREFS_NODE = ImageRenamer.class.getName();
    private static final String PREF_SOURCE = "lastSource";
    private static final String PREF_DEST = "lastDest";
    private static final String PREF_WIDTH = "windowWidth";
    private static final String PREF_HEIGHT = "windowHeight";
    private static final String PREF_X = "windowX";
    private static final String PREF_Y = "windowY";
    private static final String PREF_DIVIDER = "splitDivider";

    private static final int MIN_WIDTH = 1000;
    private static final int MIN_HEIGHT = 700;
    private static final int NAME_UPDATE_DELAY_MS = 300;

    private final Preferences prefs = Preferences.userNodeForPackage(ImageRenamer.class);

    private JTextField sourceField;
    private JTextField destField;
    private JTextField nameField;
    private JSpinner yearSpinner;
    private JLabel fileCounterLabel;
    private JLabel currentNameLabel;
    private JLabel generatedNameLabel;
    private ImagePreviewPanel previewPanel;
    private JButton renameNextButton;
    private JButton skipButton;
    private JButton prevButton;
    private JButton nextButton;
    private JButton undoButton;
    private JButton openDestButton;
    private JTextPane logPane;
    private StyledDocument logDoc;
    private JLabel statusLabel;
    private JProgressBar progressBar;
    private JSplitPane splitPane;

    private List<Path> imageFiles = new ArrayList<>();
    private int currentIndex = -1;
    private SwingWorker<?, ?> currentWorker = null;
    private Operation lastOperation = null;
    private javax.swing.Timer nameUpdateTimer;
    private Set<String> destinationFileNames = new HashSet<>();

    private SimpleAttributeSet normalAttr;
    private SimpleAttributeSet successAttr;
    private SimpleAttributeSet errorAttr;
    private SimpleAttributeSet warningAttr;

    private enum Style { NORMAL, SUCCESS, ERROR, WARNING }

    private static class Operation {
        final Path source;
        final Path destination;

        Operation(Path source, Path destination) {
            this.source = source;
            this.destination = destination;
        }
    }

    public ImageRenamer() {
        super("Image Renamer");
        setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        setMinimumSize(new Dimension(MIN_WIDTH, MIN_HEIGHT));
        initStyles();
        initUI();
        loadPreferences();
        setupKeyboardShortcuts();
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                savePreferences();
            }
        });
    }

    private void initStyles() {
        normalAttr = new SimpleAttributeSet();
        StyleConstants.setForeground(normalAttr, Color.BLACK);

        successAttr = new SimpleAttributeSet();
        StyleConstants.setForeground(successAttr, new Color(0, 128, 0));

        errorAttr = new SimpleAttributeSet();
        StyleConstants.setForeground(errorAttr, new Color(180, 0, 0));

        warningAttr = new SimpleAttributeSet();
        StyleConstants.setForeground(warningAttr, new Color(180, 120, 0));
    }

    private void initUI() {
        setLayout(new BorderLayout(8, 8));
        ((JPanel) getContentPane()).setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));

        // Top form panel
        JPanel formPanel = new JPanel(new GridBagLayout());
        GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = new Insets(5, 5, 5, 5);
        gbc.fill = GridBagConstraints.HORIZONTAL;

        // Source folder
        gbc.gridx = 0; gbc.gridy = 0; gbc.weightx = 0;
        formPanel.add(new JLabel("Source Folder:"), gbc);
        sourceField = new JTextField();
        sourceField.setTransferHandler(new FolderDropHandler(f -> {
            sourceField.setText(f.getAbsolutePath());
            loadSourceFolder();
        }));
        gbc.gridx = 1; gbc.weightx = 1.0;
        formPanel.add(sourceField, gbc);
        JButton sourceBrowse = new JButton("Browse...");
        gbc.gridx = 2; gbc.weightx = 0;
        formPanel.add(sourceBrowse, gbc);

        // Destination folder
        gbc.gridx = 0; gbc.gridy = 1;
        formPanel.add(new JLabel("Destination Folder:"), gbc);
        destField = new JTextField();
        destField.setTransferHandler(new FolderDropHandler(f -> {
            destField.setText(f.getAbsolutePath());
            refreshDestinationFiles();
            updateGeneratedNamePreview();
        }));
        gbc.gridx = 1; gbc.weightx = 1.0;
        formPanel.add(destField, gbc);
        JButton destBrowse = new JButton("Browse...");
        gbc.gridx = 2; gbc.weightx = 0;
        formPanel.add(destBrowse, gbc);

        // Load button
        JButton loadButton = new JButton("Load Images");
        gbc.gridx = 3; gbc.gridy = 0; gbc.gridheight = 2; gbc.fill = GridBagConstraints.BOTH;
        formPanel.add(loadButton, gbc);

        add(formPanel, BorderLayout.NORTH);

        // Left control panel
        JPanel controlPanel = new JPanel(new GridBagLayout());
        controlPanel.setBorder(BorderFactory.createTitledBorder("Controls"));
        controlPanel.setMinimumSize(new Dimension(320, 0));
        controlPanel.setPreferredSize(new Dimension(350, 0));
        GridBagConstraints cgbc = new GridBagConstraints();
        cgbc.insets = new Insets(4, 8, 4, 8);
        cgbc.fill = GridBagConstraints.HORIZONTAL;
        cgbc.gridx = 0;
        cgbc.weightx = 1.0;

        // File counter
        fileCounterLabel = new JLabel("No images loaded");
        fileCounterLabel.setFont(fileCounterLabel.getFont().deriveFont(Font.BOLD, 14));
        cgbc.gridy = 0;
        controlPanel.add(fileCounterLabel, cgbc);

        // Current name
        currentNameLabel = new JLabel(" ");
        currentNameLabel.setFont(currentNameLabel.getFont().deriveFont(Font.PLAIN, 12));
        cgbc.gridy = 1;
        controlPanel.add(currentNameLabel, cgbc);

        // Year: for organizing, so it starts at the current year but can be changed
        int thisYear = LocalDate.now().getYear();
        yearSpinner = new JSpinner(new SpinnerNumberModel(thisYear, 1900, 2999, 1));
        yearSpinner.setEditor(new JSpinner.NumberEditor(yearSpinner, "#")); // "2026", not "2,026"
        // Commit while typing, so the preview and a rename never use a stale year
        ((javax.swing.text.DefaultFormatter) ((JSpinner.DefaultEditor) yearSpinner.getEditor())
                .getTextField().getFormatter()).setCommitsOnValidEdit(true);
        JPanel yearRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        yearRow.add(new JLabel("Year: "));
        yearRow.add(yearSpinner);
        cgbc.gridy = 2;
        controlPanel.add(yearRow, cgbc);

        // Custom name
        cgbc.gridy = 3;
        controlPanel.add(new JLabel("Custom Name:"), cgbc);
        nameField = new JTextField();
        nameField.setEnabled(false);
        cgbc.gridy = 4;
        controlPanel.add(nameField, cgbc);

        cgbc.gridy = 5;
        controlPanel.add(new JLabel("(A-Z, a-z, 0-9, _, -)"), cgbc);

        // Generated name
        cgbc.gridy = 6;
        controlPanel.add(new JLabel("New Name:"), cgbc);
        generatedNameLabel = new JLabel(" ");
        generatedNameLabel.setFont(generatedNameLabel.getFont().deriveFont(Font.BOLD, 13));
        cgbc.gridy = 7;
        controlPanel.add(generatedNameLabel, cgbc);

        // Buttons
        JPanel buttonsPanel = new JPanel(new GridLayout(4, 1, 8, 8));
        renameNextButton = new JButton("Rename & Next (Enter)");
        skipButton = new JButton("Skip (Esc)");
        prevButton = new JButton("Previous (←)");
        nextButton = new JButton("Next (→)");
        undoButton = new JButton("Undo Last");
        openDestButton = new JButton("Open Destination");

        renameNextButton.setEnabled(false);
        skipButton.setEnabled(false);
        prevButton.setEnabled(false);
        nextButton.setEnabled(false);
        undoButton.setEnabled(false);
        openDestButton.setEnabled(false);

        buttonsPanel.add(renameNextButton);
        buttonsPanel.add(skipButton);
        // Paired rows keep every control visible at the minimum window height
        JPanel navRow = new JPanel(new GridLayout(1, 2, 8, 0));
        navRow.add(prevButton);
        navRow.add(nextButton);
        buttonsPanel.add(navRow);
        JPanel undoRow = new JPanel(new GridLayout(1, 2, 8, 0));
        undoRow.add(undoButton);
        undoRow.add(openDestButton);
        buttonsPanel.add(undoRow);

        cgbc.gridy = 8;
        cgbc.fill = GridBagConstraints.HORIZONTAL;
        cgbc.weighty = 0;
        controlPanel.add(buttonsPanel, cgbc);

        // Push remaining space down
        cgbc.gridy = 10;
        cgbc.weighty = 1.0;
        cgbc.fill = GridBagConstraints.BOTH;
        controlPanel.add(Box.createVerticalGlue(), cgbc);

        // Preview panel
        previewPanel = new ImagePreviewPanel();
        previewPanel.setBorder(BorderFactory.createTitledBorder("Preview"));
        previewPanel.setBackground(Color.DARK_GRAY);

        // Split pane
        splitPane = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, controlPanel, previewPanel);
        splitPane.setResizeWeight(0.0);
        splitPane.setDividerLocation(350);
        add(splitPane, BorderLayout.CENTER);

        // Log and status panel
        logPane = new JTextPane();
        logPane.setEditable(false);
        logPane.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        logDoc = logPane.getStyledDocument();
        JScrollPane logScroll = new JScrollPane(logPane);
        logScroll.setBorder(BorderFactory.createTitledBorder("Log"));
        logScroll.setPreferredSize(new Dimension(0, 120));

        JPanel statusPanel = new JPanel(new BorderLayout(8, 0));
        statusLabel = new JLabel("Ready");
        progressBar = new JProgressBar();
        progressBar.setStringPainted(true);
        progressBar.setVisible(false);
        statusPanel.add(statusLabel, BorderLayout.CENTER);
        statusPanel.add(progressBar, BorderLayout.EAST);

        JPanel southPanel = new JPanel(new BorderLayout(0, 4));
        southPanel.add(statusPanel, BorderLayout.NORTH);
        southPanel.add(logScroll, BorderLayout.CENTER);
        add(southPanel, BorderLayout.SOUTH);

        yearSpinner.addChangeListener(e -> updateGeneratedNamePreview());

        // Name update timer
        nameUpdateTimer = new javax.swing.Timer(NAME_UPDATE_DELAY_MS, e -> updateGeneratedNamePreview());
        nameUpdateTimer.setRepeats(false);

        // Document listener for custom name
        nameField.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                restartNameTimer();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                restartNameTimer();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                restartNameTimer();
            }
        });

        // Actions
        sourceBrowse.addActionListener(e -> chooseFolder(sourceField, this::onSourceSelected));
        destBrowse.addActionListener(e -> chooseFolder(destField, this::onDestinationSelected));
        loadButton.addActionListener(e -> loadSourceFolder());
        renameNextButton.addActionListener(e -> renameAndNext());
        skipButton.addActionListener(e -> skip());
        prevButton.addActionListener(e -> previous());
        nextButton.addActionListener(e -> next());
        undoButton.addActionListener(e -> undoLast());
        openDestButton.addActionListener(e -> openDestinationFolder());

        // Focus listener to update on field exit
        destField.addFocusListener(new FocusAdapter() {
            @Override
            public void focusLost(FocusEvent e) {
                refreshDestinationFiles();
                updateGeneratedNamePreview();
            }
        });
    }

    private void setupKeyboardShortcuts() {
        ActionMap am = getRootPane().getActionMap();

        // Arrow keys: ancestor scope so text fields keep cursor movement
        InputMap ancestorIm = getRootPane().getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT);
        ancestorIm.put(KeyStroke.getKeyStroke(KeyEvent.VK_LEFT, 0), "previous");
        am.put("previous", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                if (prevButton.isEnabled()) previous();
            }
        });

        ancestorIm.put(KeyStroke.getKeyStroke(KeyEvent.VK_RIGHT, 0), "next");
        am.put("next", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                if (nextButton.isEnabled()) next();
            }
        });

        // Enter/Escape: global shortcuts
        InputMap windowIm = getRootPane().getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW);
        windowIm.put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "renameNext");
        am.put("renameNext", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                // Not gated on the button: it only enables after the 300 ms name debounce,
                // and renameAndNext() validates and logs on its own
                renameAndNext();
            }
        });

        windowIm.put(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), "skip");
        am.put("skip", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                if (skipButton.isEnabled()) skip();
            }
        });
    }

    private void loadPreferences() {
        sourceField.setText(prefs.get(PREF_SOURCE, ""));
        destField.setText(prefs.get(PREF_DEST, ""));

        int width = prefs.getInt(PREF_WIDTH, MIN_WIDTH);
        int height = prefs.getInt(PREF_HEIGHT, MIN_HEIGHT);
        int x = prefs.getInt(PREF_X, -1);
        int y = prefs.getInt(PREF_Y, -1);
        int divider = prefs.getInt(PREF_DIVIDER, 350);

        setSize(width, height);
        if (x >= 0 && y >= 0) {
            setLocation(x, y);
        } else {
            setLocationRelativeTo(null);
        }
        SwingUtilities.invokeLater(() -> splitPane.setDividerLocation(divider));
    }

    private void savePreferences() {
        prefs.put(PREF_SOURCE, sourceField.getText().trim());
        prefs.put(PREF_DEST, destField.getText().trim());
        saveWindowState();
    }

    private void saveWindowState() {
        prefs.putInt(PREF_WIDTH, getWidth());
        prefs.putInt(PREF_HEIGHT, getHeight());
        prefs.putInt(PREF_X, getX());
        prefs.putInt(PREF_Y, getY());
        prefs.putInt(PREF_DIVIDER, splitPane.getDividerLocation());
    }

    private void chooseFolder(JTextField targetField, Runnable onSelected) {
        JFileChooser chooser = new JFileChooser();
        chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        chooser.setDialogTitle("Select Folder");

        String current = targetField.getText().trim();
        if (!current.isEmpty()) {
            Path p = Paths.get(current);
            if (Files.exists(p) && Files.isDirectory(p)) {
                chooser.setCurrentDirectory(p.toFile());
            }
        }

        int result = chooser.showOpenDialog(this);
        if (result == JFileChooser.APPROVE_OPTION) {
            targetField.setText(chooser.getSelectedFile().getAbsolutePath());
            onSelected.run();
        }
    }

    private void onSourceSelected() {
        loadSourceFolder();
    }

    private void onDestinationSelected() {
        refreshDestinationFiles();
        updateGeneratedNamePreview();
    }

    private void loadSourceFolder() {
        cancelImageLoad();
        clearLog();
        imageFiles.clear();
        currentIndex = -1;
        previewPanel.setImage(null);
        nameField.setText("");
        nameField.setEnabled(false);
        generatedNameLabel.setText(" ");
        updateNavigationButtons();

        Path source = validateFolder(sourceField, "Source");
        if (source == null) {
            fileCounterLabel.setText("No images loaded");
            return;
        }

        Path dest = validateFolder(destField, "Destination");
        if (dest != null) {
            refreshDestinationFiles();
        }

        setBusy(true);
        setStatus("Loading image list...");
        progressBar.setIndeterminate(true);
        progressBar.setVisible(true);

        currentWorker = new LoadListWorker(source);
        currentWorker.execute();
    }

    private class LoadListWorker extends SwingWorker<List<Path>, Void> {
        private final Path source;
        private String errorMessage = null;

        LoadListWorker(Path source) {
            this.source = source;
        }

        @Override
        protected List<Path> doInBackground() {
            try {
                return listImageFiles(source);
            } catch (Exception e) {
                errorMessage = e.getMessage();
                return Collections.emptyList();
            }
        }

        @Override
        protected void done() {
            try {
                imageFiles = new ArrayList<>(get());
                if (errorMessage != null) {
                    log("Error loading image list: " + errorMessage, Style.ERROR);
                    setStatus("Error");
                    return;
                }

                if (imageFiles.isEmpty()) {
                    fileCounterLabel.setText("No images loaded");
                    currentNameLabel.setText(" ");
                    log("No .jpg or .jpeg files found in source folder.", Style.WARNING);
                    setStatus("No images found");
                    return;
                }

                currentIndex = 0;
                log("Loaded " + imageFiles.size() + " image(s).", Style.SUCCESS);
                setStatus("Loaded " + imageFiles.size() + " image(s)");
                loadCurrentImage();
            } catch (Exception e) {
                log("Error: " + e.getMessage(), Style.ERROR);
                setStatus("Error");
            } finally {
                // loadCurrentImage() above may have already started an image load; leave it tracked
                if (currentWorker == this) {
                    setBusy(false);
                    progressBar.setVisible(false);
                    currentWorker = null;
                }
            }
        }
    }

    private void cancelImageLoad() {
        if (currentWorker instanceof ImageLoadWorker) {
            currentWorker.cancel(true);
            currentWorker = null;
            setBusy(false);
            progressBar.setVisible(false);
        }
    }

    private void loadCurrentImage() {
        cancelImageLoad();
        if (currentIndex < 0 || currentIndex >= imageFiles.size()) {
            previewPanel.setImage(null);
            currentNameLabel.setText(" ");
            nameField.setEnabled(false);
            updateNavigationButtons();
            return;
        }

        Path currentFile = imageFiles.get(currentIndex);
        fileCounterLabel.setText("Image " + (currentIndex + 1) + " of " + imageFiles.size());
        currentNameLabel.setText("Current: " + currentFile.getFileName().toString());
        nameField.setEnabled(true);
        nameField.setText("");
        nameField.requestFocusInWindow();
        generatedNameLabel.setText(" ");
        updateNavigationButtons();

        setBusy(true);
        setStatus("Loading image...");
        progressBar.setIndeterminate(true);
        progressBar.setVisible(true);

        currentWorker = new ImageLoadWorker(currentFile);
        currentWorker.execute();
    }

    private class ImageLoadWorker extends SwingWorker<BufferedImage, Void> {
        private final Path file;
        private String errorMessage = null;

        ImageLoadWorker(Path file) {
            this.file = file;
        }

        @Override
        protected BufferedImage doInBackground() {
            try {
                BufferedImage image = readForPreview(file, largestScreenDimension());
                return image == null ? null : applyExifOrientation(image, readExifOrientation(file));
            } catch (IOException e) {
                errorMessage = e.getMessage();
                return null;
            }
        }

        @Override
        protected void done() {
            // A newer load replaced this one: showing its result would pair the name with the wrong photo
            if (this != currentWorker) {
                return;
            }
            try {
                BufferedImage image = get();
                if (errorMessage != null || image == null) {
                    log("Failed to load image: " + (errorMessage != null ? errorMessage : "unknown error"), Style.ERROR);
                    previewPanel.setImage(null);
                    setStatus("Image load failed");
                } else {
                    previewPanel.setImage(image);
                    setStatus("Image loaded");
                }
            } catch (Exception e) {
                log("Error loading image: " + e.getMessage(), Style.ERROR);
                previewPanel.setImage(null);
                setStatus("Error");
            } finally {
                setBusy(false);
                progressBar.setVisible(false);
                currentWorker = null;
            }
        }
    }

    private void previous() {
        if (currentIndex > 0) {
            currentIndex--;
            loadCurrentImage();
        }
    }

    private void next() {
        if (currentIndex < imageFiles.size() - 1) {
            currentIndex++;
            loadCurrentImage();
        }
    }

    private void skip() {
        if (currentIndex < 0 || currentIndex >= imageFiles.size()) {
            return;
        }
        log("Skipped: " + imageFiles.get(currentIndex).getFileName(), Style.WARNING);
        if (currentIndex < imageFiles.size() - 1) {
            currentIndex++;
            loadCurrentImage();
        } else {
            showCompletion();
        }
    }

    private void renameAndNext() {
        if (currentIndex < 0 || currentIndex >= imageFiles.size()) {
            return;
        }

        Path source = imageFiles.get(currentIndex);
        Path dest = validateFolder(destField, "Destination");
        String customName = validateCustomName();
        if (dest == null || customName == null) {
            return;
        }

        if (source.getParent().equals(dest)) {
            log("Warning: source and destination folders are the same. Renaming in place.", Style.WARNING);
        }

        String newName = newNameFor(source, customName, dest);
        Path target = dest.resolve(newName);

        try {
            Files.move(source, target);
            lastOperation = new Operation(source, target);
            undoButton.setEnabled(true);
            openDestButton.setEnabled(true);
            log("Renamed: " + source.getFileName() + " -> " + newName, Style.SUCCESS);

            // Remove from list and advance
            imageFiles.remove(currentIndex);
            refreshDestinationFiles();

            if (imageFiles.isEmpty()) {
                showCompletion();
            } else if (currentIndex >= imageFiles.size()) {
                currentIndex = imageFiles.size() - 1;
                loadCurrentImage();
            } else {
                loadCurrentImage();
            }
            savePreferences();
        } catch (IOException e) {
            log("Failed to rename: " + e.getMessage(), Style.ERROR);
            setStatus("Rename failed");
        }
    }

    private void undoLast() {
        if (lastOperation == null) {
            log("Nothing to undo.", Style.WARNING);
            return;
        }

        try {
            if (Files.exists(lastOperation.source)) {
                log("Cannot undo: original location is occupied.", Style.ERROR);
                return;
            }
            Path restored = lastOperation.source;
            Files.move(lastOperation.destination, restored);
            log("Undo: restored " + restored.getFileName(), Style.SUCCESS);
            lastOperation = null;
            undoButton.setEnabled(false);

            // Reload list to include restored file, and show it so it can be renamed again
            Path source = validateFolder(sourceField, "Source");
            if (source != null) {
                try {
                    imageFiles = listImageFiles(source);
                } catch (IOException e) {
                    // The file is already back; only refreshing the list failed
                    log("Restored, but could not re-read the source folder: " + e.getMessage(), Style.WARNING);
                    return;
                }
                int restoredIndex = imageFiles.indexOf(restored);
                if (restoredIndex >= 0) {
                    currentIndex = restoredIndex;
                } else if (!imageFiles.isEmpty()) {
                    // Restored into a folder other than the one loaded now
                    currentIndex = Math.max(0, Math.min(currentIndex, imageFiles.size() - 1));
                }
                loadCurrentImage();
            }
            refreshDestinationFiles();
        } catch (IOException e) {
            log("Undo failed: " + e.getMessage(), Style.ERROR);
        }
    }

    private void showCompletion() {
        cancelImageLoad();
        previewPanel.setImage(null);
        fileCounterLabel.setText("All images processed");
        currentNameLabel.setText(" ");
        nameField.setEnabled(false);
        nameField.setText("");
        generatedNameLabel.setText(" ");
        updateNavigationButtons();
        log("All images processed.", Style.SUCCESS);
        setStatus("Done");
    }

    private void updateNavigationButtons() {
        boolean hasImages = !imageFiles.isEmpty();
        boolean hasCurrent = hasImages && currentIndex >= 0 && currentIndex < imageFiles.size();

        prevButton.setEnabled(hasCurrent && currentIndex > 0);
        nextButton.setEnabled(hasCurrent && currentIndex < imageFiles.size() - 1);
        skipButton.setEnabled(hasCurrent);
        renameNextButton.setEnabled(hasCurrent && isValidCustomName(nameField.getText()));
    }

    private void updateGeneratedNamePreview() {
        Path dest = validateFolderPath(destField);
        String customName = nameField.getText().trim();
        boolean hasCurrent = currentIndex >= 0 && currentIndex < imageFiles.size();

        if (!hasCurrent || dest == null || customName.isEmpty() || !isValidCustomName(customName)) {
            generatedNameLabel.setText(" ");
            renameNextButton.setEnabled(false);
            return;
        }

        String newName = newNameFor(imageFiles.get(currentIndex), customName, dest);
        generatedNameLabel.setText(newName);
        renameNextButton.setEnabled(true);
    }

    private void refreshDestinationFiles() {
        destinationFileNames.clear();
        Path dest = validateFolderPath(destField);
        if (dest == null) {
            return;
        }
        try (Stream<Path> stream = Files.list(dest)) {
            destinationFileNames = stream
                    .filter(Files::isRegularFile)
                    .map(p -> p.getFileName().toString())
                    .collect(Collectors.toSet());
        } catch (IOException e) {
            log("Could not read destination folder: " + e.getMessage(), Style.WARNING);
        }
    }

    private Path validateFolderPath(JTextField field) {
        String text = field.getText().trim();
        if (text.isEmpty()) return null;
        try {
            Path p = Paths.get(text);
            if (Files.exists(p) && Files.isDirectory(p)) {
                return p;
            }
        } catch (InvalidPathException ignored) {
        }
        return null;
    }

    private Path validateFolder(JTextField field, String label) {
        String text = field.getText().trim();
        if (text.isEmpty()) {
            log(label + " folder is required.", Style.ERROR);
            return null;
        }
        try {
            Path p = Paths.get(text);
            if (!Files.exists(p)) {
                log(label + " folder does not exist: " + text, Style.ERROR);
                return null;
            }
            if (!Files.isDirectory(p)) {
                log(label + " path is not a folder: " + text, Style.ERROR);
                return null;
            }
            return p;
        } catch (InvalidPathException e) {
            log(label + " path is invalid: " + text, Style.ERROR);
            return null;
        }
    }

    private String validateCustomName() {
        String text = nameField.getText().trim();
        if (text.isEmpty()) {
            log("Custom name is required.", Style.ERROR);
            return null;
        }
        if (!isValidCustomName(text)) {
            log("Custom name may only contain letters, digits, underscores, and hyphens.", Style.ERROR);
            return null;
        }
        return text;
    }

    private boolean isValidCustomName(String text) {
        return text != null && text.matches("[A-Za-z0-9_-]+");
    }

    /** The .jpg/.jpeg files directly in the folder (any case), sorted by name. */
    static List<Path> listImageFiles(Path folder) throws IOException {
        try (Stream<Path> stream = Files.list(folder)) {
            return stream
                    .filter(Files::isRegularFile)
                    .filter(p -> extensionOf(p).equals("jpg") || extensionOf(p).equals("jpeg"))
                    .sorted(Comparator.comparing(p -> p.getFileName().toString()))
                    .collect(Collectors.toList());
        }
    }

    /** Lower-case extension without the dot, or "" if there is none. */
    static String extensionOf(Path file) {
        String name = file.getFileName().toString();
        int dot = name.lastIndexOf('.');
        return dot <= 0 ? "" : name.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    private String newNameFor(Path source, String customName, Path destFolder) {
        String year = String.valueOf(yearSpinner.getValue());
        return generateUniqueName(year, customName, extensionOf(source), destinationFileNames, destFolder);
    }

    static String generateUniqueName(String year, String customName, String extension, Set<String> usedNames, Path destFolder) {
        // First try without a counter
        String baseName = String.format("%s_%s.%s", year, customName, extension);
        Path basePath = destFolder.resolve(baseName);
        if (!usedNames.contains(baseName) && !Files.exists(basePath)) {
            return baseName;
        }

        // Fall back to counter only when the base name is taken
        int counter = 1;
        while (true) {
            String candidate = String.format("%s_%s_%03d.%s", year, customName, counter, extension);
            Path candidatePath = destFolder.resolve(candidate);
            if (!usedNames.contains(candidate) && !Files.exists(candidatePath)) {
                return candidate;
            }
            counter++;
        }
    }

    private void openDestinationFolder() {
        Path dest = validateFolder(destField, "Destination");
        if (dest == null) {
            return;
        }
        try {
            Desktop.getDesktop().open(dest.toFile());
        } catch (IOException | UnsupportedOperationException e) {
            log("Could not open destination folder: " + e.getMessage(), Style.ERROR);
        }
    }

    private void setBusy(boolean busy) {
        if (busy) {
            setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        } else {
            setCursor(Cursor.getDefaultCursor());
        }
    }

    private void setStatus(String message) {
        statusLabel.setText(message);
    }

    private void restartNameTimer() {
        nameUpdateTimer.stop();
        nameUpdateTimer.start();
    }

    private void clearLog() {
        try {
            logDoc.remove(0, logDoc.getLength());
        } catch (BadLocationException ignored) {
        }
    }

    private void log(String message, Style style) {
        try {
            SimpleAttributeSet attr;
            switch (style) {
                case SUCCESS:
                    attr = successAttr;
                    break;
                case ERROR:
                    attr = errorAttr;
                    break;
                case WARNING:
                    attr = warningAttr;
                    break;
                default:
                    attr = normalAttr;
            }
            logDoc.insertString(logDoc.getLength(), message + "\n", attr);
            logPane.setCaretPosition(logDoc.getLength());
        } catch (BadLocationException ignored) {
        }
    }

    /**
     * Decodes the image skipping pixels, so its shorter side is still at least {@code target}:
     * the preview never needs more than the screen, and a 50 MP photo would otherwise take ~200 MB.
     * Returns null if no reader supports the file, like ImageIO.read.
     */
    static BufferedImage readForPreview(Path file, int target) throws IOException {
        try (ImageInputStream in = ImageIO.createImageInputStream(file.toFile())) {
            if (in == null) return null;
            Iterator<ImageReader> readers = ImageIO.getImageReaders(in);
            if (!readers.hasNext()) return null;
            ImageReader reader = readers.next();
            try {
                reader.setInput(in, true, true);
                // Shorter side vs target keeps the preview sharp whichever way EXIF rotates it
                int step = Math.max(1, Math.min(reader.getWidth(0), reader.getHeight(0)) / target);
                ImageReadParam param = reader.getDefaultReadParam();
                param.setSourceSubsampling(step, step, 0, 0);
                return reader.read(0, param);
            } finally {
                reader.dispose();
            }
        }
    }

    /** Largest side, in physical pixels, of any connected screen. */
    private static int largestScreenDimension() {
        int max = 0;
        try {
            for (GraphicsDevice device : GraphicsEnvironment.getLocalGraphicsEnvironment().getScreenDevices()) {
                DisplayMode mode = device.getDisplayMode();
                max = Math.max(max, Math.max(mode.getWidth(), mode.getHeight()));
            }
        } catch (HeadlessException ignored) {
        }
        return max > 0 ? max : 3840;
    }

    /** EXIF Orientation tag (1-8) of a JPEG; 1 (upright) if absent or unreadable. */
    static int readExifOrientation(Path file) {
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(Files.newInputStream(file)))) {
            if (in.readUnsignedShort() != 0xFFD8) return 1;
            while (true) {
                int marker = in.readUnsignedShort();
                // Stop at start of scan / end of image: EXIF always comes before the pixel data
                if ((marker & 0xFF00) != 0xFF00 || marker == 0xFFDA || marker == 0xFFD9) return 1;
                int length = in.readUnsignedShort() - 2;
                if (length < 0) return 1;
                if (marker != 0xFFE1) {
                    in.skipNBytes(length);
                    continue;
                }
                byte[] segment = in.readNBytes(length);
                // APP1 is also used for XMP; only the one starting with "Exif\0\0" holds the tag
                if (length < 6 || !new String(segment, 0, 6, java.nio.charset.StandardCharsets.ISO_8859_1).equals("Exif\0\0")) {
                    continue;
                }
                ByteBuffer tiff = ByteBuffer.wrap(segment, 6, length - 6).slice();
                tiff.order(segment[6] == 'I' ? ByteOrder.LITTLE_ENDIAN : ByteOrder.BIG_ENDIAN);
                if (tiff.getShort(2) != 42) return 1;
                int ifd = tiff.getInt(4);
                int entries = tiff.getShort(ifd) & 0xFFFF;
                for (int i = 0; i < entries; i++) {
                    int entry = ifd + 2 + i * 12;
                    if ((tiff.getShort(entry) & 0xFFFF) == 0x0112) {
                        int value = tiff.getShort(entry + 8) & 0xFFFF;
                        return value >= 1 && value <= 8 ? value : 1;
                    }
                }
                return 1;
            }
        } catch (IOException | RuntimeException e) {
            return 1; // a bad or truncated header must never stop the image from loading
        }
    }

    /** Returns the image as it should be displayed for the given EXIF orientation. */
    static BufferedImage applyExifOrientation(BufferedImage src, int orientation) {
        int w = src.getWidth();
        int h = src.getHeight();
        // AffineTransform(m00, m10, m01, m11, m02, m12): x' = m00*x + m01*y + m02, y' = m10*x + m11*y + m12
        AffineTransform t;
        switch (orientation) {
            case 2: t = new AffineTransform(-1, 0, 0, 1, w, 0); break;  // mirror horizontally
            case 3: t = new AffineTransform(-1, 0, 0, -1, w, h); break; // rotate 180
            case 4: t = new AffineTransform(1, 0, 0, -1, 0, h); break;  // mirror vertically
            case 5: t = new AffineTransform(0, 1, 1, 0, 0, 0); break;   // transpose
            case 6: t = new AffineTransform(0, 1, -1, 0, h, 0); break;  // rotate 90 clockwise
            case 7: t = new AffineTransform(0, -1, -1, 0, h, w); break; // transverse
            case 8: t = new AffineTransform(0, -1, 1, 0, 0, w); break;  // rotate 90 counter-clockwise
            default: return src;
        }
        boolean swap = orientation >= 5;
        BufferedImage out = new BufferedImage(swap ? h : w, swap ? w : h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        g.drawImage(src, t, null);
        g.dispose();
        return out;
    }

    private static class ImagePreviewPanel extends JPanel {
        private BufferedImage image;

        public void setImage(BufferedImage image) {
            this.image = image;
            repaint();
        }

        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            if (image == null) {
                Graphics2D g2d = (Graphics2D) g.create();
                g2d.setColor(getBackground());
                g2d.fillRect(0, 0, getWidth(), getHeight());
                g2d.setColor(Color.LIGHT_GRAY);
                String text = "No image";
                FontMetrics fm = g2d.getFontMetrics();
                int x = (getWidth() - fm.stringWidth(text)) / 2;
                int y = (getHeight() + fm.getAscent()) / 2;
                g2d.drawString(text, x, y);
                g2d.dispose();
                return;
            }

            Graphics2D g2d = (Graphics2D) g.create();
            g2d.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g2d.setColor(getBackground());
            g2d.fillRect(0, 0, getWidth(), getHeight());

            int panelWidth = getWidth();
            int panelHeight = getHeight();
            int imageWidth = image.getWidth();
            int imageHeight = image.getHeight();

            double scale = Math.max((double) panelWidth / imageWidth, (double) panelHeight / imageHeight);
            int scaledWidth = (int) (imageWidth * scale);
            int scaledHeight = (int) (imageHeight * scale);

            // Anchor to top-right
            int x = panelWidth - scaledWidth;
            int y = 0;

            g2d.drawImage(image, x, y, scaledWidth, scaledHeight, this);
            g2d.dispose();
        }
    }

    private static class FolderDropHandler extends TransferHandler {
        private final Consumer<File> callback;

        FolderDropHandler(Consumer<File> callback) {
            this.callback = callback;
        }

        @Override
        public boolean canImport(TransferHandler.TransferSupport support) {
            if (!support.isDataFlavorSupported(DataFlavor.javaFileListFlavor)) {
                return false;
            }
            support.setDropAction(DnDConstants.ACTION_COPY);
            return true;
        }

        @Override
        @SuppressWarnings("unchecked")
        public boolean importData(TransferHandler.TransferSupport support) {
            if (!canImport(support)) {
                return false;
            }
            try {
                List<File> files = (List<File>) support.getTransferable().getTransferData(DataFlavor.javaFileListFlavor);
                for (File file : files) {
                    if (file.isDirectory()) {
                        callback.accept(file);
                        return true;
                    }
                }
            } catch (Exception e) {
                return false;
            }
            return false;
        }
    }

    public static void main(String[] args) {
        try {
            String os = System.getProperty("os.name");
            if (os != null && os.toLowerCase().contains("win")) {
                UIManager.setLookAndFeel("com.sun.java.swing.plaf.windows.WindowsLookAndFeel");
            } else {
                UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
            }
        } catch (Exception e) {
            // Use default L&F if system L&F is unavailable
        }

        SwingUtilities.invokeLater(() -> {
            ImageRenamer app = new ImageRenamer();
            app.setVisible(true);
        });
    }
}
