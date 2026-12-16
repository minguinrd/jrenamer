import javax.imageio.ImageIO;
import javax.swing.*;
import java.awt.GraphicsEnvironment;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.Callable;

/**
 * Plain-Java tests, no framework. Run with ./test.sh, optionally with words to run only
 * the tests whose name contains one of them (e.g. ./test.sh undo).
 * GUI tests open real windows; they are skipped when there is no display.
 */
public class ImageRenamerTest {

    interface Body { void run() throws Exception; }

    private static String[] filters;
    private static int passed, failed, skipped;

    public static void main(String[] args) {
        filters = args;

        test("exif: all 8 orientations transform pixel-exact", ImageRenamerTest::exifTransforms);
        test("exif: parser reads the orientation tag", ImageRenamerTest::exifParser);
        test("exif: parser survives broken files", ImageRenamerTest::exifParserBrokenFiles);
        test("preview: large photos decode at screen size", ImageRenamerTest::readForPreviewSubsamples);
        test("files: lists .jpg and .jpeg only", ImageRenamerTest::listsJpgAndJpeg);
        test("names: counter only when taken, extension kept", ImageRenamerTest::uniqueNames);

        guiTest("gui: stale image load never replaces the current preview", ImageRenamerTest::staleLoadIgnored);
        guiTest("gui: preview of a rotated phone photo is upright", ImageRenamerTest::rotatedPreview);
        guiTest("gui: Enter right after typing renames", ImageRenamerTest::enterWithoutDebounce);
        guiTest("gui: undo shows the restored photo", ImageRenamerTest::undoSelectsRestored);
        guiTest("gui: year selector starts at this year and sets the name", ImageRenamerTest::yearSelector);

        System.out.printf("%n%d passed, %d failed, %d skipped%n", passed, failed, skipped);
        System.exit(failed == 0 ? 0 : 1);
    }

    // ---------------------------------------------------------------- pure tests

    /** Which source pixel must land at display (x, y), straight from the EXIF definition. */
    private static int[] exifSource(int orientation, int x, int y, int w, int h) {
        switch (orientation) {
            case 1: return new int[]{x, y};
            case 2: return new int[]{w - 1 - x, y};
            case 3: return new int[]{w - 1 - x, h - 1 - y};
            case 4: return new int[]{x, h - 1 - y};
            case 5: return new int[]{y, x};
            case 6: return new int[]{y, h - 1 - x};
            case 7: return new int[]{w - 1 - y, h - 1 - x};
            default: return new int[]{w - 1 - y, x};
        }
    }

    private static void exifTransforms() {
        int w = 4, h = 3;
        BufferedImage src = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                src.setRGB(x, y, (x * 40 + 10) << 16 | (y * 60 + 10) << 8); // unique colour per pixel
            }
        }
        for (int o = 1; o <= 8; o++) {
            BufferedImage out = ImageRenamer.applyExifOrientation(src, o);
            check(out.getWidth() == (o >= 5 ? h : w) && out.getHeight() == (o >= 5 ? w : h),
                    "orientation " + o + ": size " + out.getWidth() + "x" + out.getHeight());
            for (int y = 0; y < out.getHeight(); y++) {
                for (int x = 0; x < out.getWidth(); x++) {
                    int[] s = exifSource(o, x, y, w, h);
                    check(out.getRGB(x, y) == src.getRGB(s[0], s[1]), "orientation " + o + ": pixel " + x + "," + y);
                }
            }
        }
    }

    private static void exifParser() throws Exception {
        Path dir = Files.createTempDirectory("exif");
        BufferedImage img = new BufferedImage(40, 30, BufferedImage.TYPE_INT_RGB);
        byte[] xmp = segment(0xFFE1, "http://ns.adobe.com/xap/1.0/\0<x/>".getBytes(StandardCharsets.ISO_8859_1));

        check(ImageRenamer.readExifOrientation(jpeg(dir, "none.jpg", img)) == 1, "no EXIF -> 1");
        check(ImageRenamer.readExifOrientation(jpeg(dir, "mm.jpg", img, exifApp1(6, false))) == 6, "big-endian 6");
        check(ImageRenamer.readExifOrientation(jpeg(dir, "ii.jpg", img, exifApp1(8, true))) == 8, "little-endian 8");
        check(ImageRenamer.readExifOrientation(jpeg(dir, "xmp.jpg", img, xmp, exifApp1(3, false))) == 3,
                "XMP segment before EXIF -> 3");
    }

    private static void exifParserBrokenFiles() throws Exception {
        Path dir = Files.createTempDirectory("exif-broken");
        BufferedImage img = new BufferedImage(40, 30, BufferedImage.TYPE_INT_RGB);

        byte[] corrupt = exifApp1(6, false);
        corrupt[corrupt.length - 20] = 0x7F; // IFD offset now points far outside the segment
        check(ImageRenamer.readExifOrientation(jpeg(dir, "corrupt.jpg", img, corrupt)) == 1, "corrupt IFD -> 1");

        Path truncated = Files.write(dir.resolve("truncated.jpg"),
                new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE1, 0x00});
        check(ImageRenamer.readExifOrientation(truncated) == 1, "truncated file -> 1");
        check(ImageRenamer.readExifOrientation(dir.resolve("missing.jpg")) == 1, "missing file -> 1");
    }

    private static void readForPreviewSubsamples() throws Exception {
        Path dir = Files.createTempDirectory("preview");
        Path big = dir.resolve("big.jpg");
        ImageIO.write(new BufferedImage(9000, 6000, BufferedImage.TYPE_INT_RGB), "jpg", big.toFile());

        BufferedImage img = ImageRenamer.readForPreview(big, 1920);
        check(img.getWidth() == 3000 && img.getHeight() == 2000,
                "9000x6000 for a 1920 screen should decode at 3000x2000, got " + img.getWidth() + "x" + img.getHeight());
        check(ImageRenamer.readForPreview(big, 10000).getWidth() == 9000, "screen larger than photo -> full size");

        Path small = dir.resolve("small.jpg");
        ImageIO.write(new BufferedImage(40, 30, BufferedImage.TYPE_INT_RGB), "jpg", small.toFile());
        img = ImageRenamer.readForPreview(small, 1920);
        check(img.getWidth() == 40 && img.getHeight() == 30, "small photo unchanged");

        Path fake = Files.writeString(dir.resolve("fake.jpg"), "not an image");
        check(ImageRenamer.readForPreview(fake, 1920) == null, "non-image -> null, like ImageIO.read");
    }

    private static void listsJpgAndJpeg() throws Exception {
        Path dir = Files.createTempDirectory("list");
        for (String name : List.of("b.JPG", "a.jpeg", "c.Jpeg", "d.png", "e.jpgx", "jpg", ".jpg", "f.")) {
            Files.createFile(dir.resolve(name));
        }
        Files.createDirectory(dir.resolve("folder.jpg"));
        List<String> names = ImageRenamer.listImageFiles(dir).stream().map(p -> p.getFileName().toString()).toList();
        check(names.equals(List.of("a.jpeg", "b.JPG", "c.Jpeg")), "expected [a.jpeg, b.JPG, c.Jpeg], got " + names);

        check(ImageRenamer.extensionOf(Path.of("x.JPEG")).equals("jpeg"), "extension is lower-cased");
        check(ImageRenamer.extensionOf(Path.of(".jpg")).equals(""), "hidden file without extension -> \"\"");
    }

    private static void uniqueNames() throws Exception {
        Path dir = Files.createTempDirectory("names");
        check(ImageRenamer.generateUniqueName("2019", "beach", "jpeg", Set.of(), dir).equals("2019_beach.jpeg"),
                "free name has no counter and keeps .jpeg");
        Files.createFile(dir.resolve("2019_beach.jpg"));
        check(ImageRenamer.generateUniqueName("2019", "beach", "jpg", Set.of(), dir).equals("2019_beach_001.jpg"),
                "file already on disk -> _001");
        check(ImageRenamer.generateUniqueName("2019", "beach", "jpg", Set.of("2019_beach_001.jpg"), dir)
                .equals("2019_beach_002.jpg"), "known name -> next counter");
        check(ImageRenamer.generateUniqueName("2019", "beach", "jpeg", Set.of(), dir).equals("2019_beach.jpeg"),
                ".jpg and .jpeg names do not collide");
    }

    // ---------------------------------------------------------------- GUI tests

    private static void staleLoadIgnored() throws Exception {
        Path src = Files.createTempDirectory("race-src");
        Path dst = Files.createTempDirectory("race-dst");
        // a.jpg is random noise so it decodes slowly; b.jpg is tiny and finishes first
        BufferedImage noise = new BufferedImage(5000, 5000, BufferedImage.TYPE_INT_RGB);
        Random random = new Random(1);
        for (int y = 0; y < noise.getHeight(); y++) {
            for (int x = 0; x < noise.getWidth(); x++) {
                noise.setRGB(x, y, random.nextInt());
            }
        }
        ImageIO.write(noise, "jpg", src.resolve("a.jpg").toFile());
        noise = null;
        ImageIO.write(new BufferedImage(40, 30, BufferedImage.TYPE_INT_RGB), "jpg", src.resolve("b.jpg").toFile());

        // Long enough for the stale load of a.jpg to finish however fast this machine is
        Method screen = ImageRenamer.class.getDeclaredMethod("largestScreenDimension");
        screen.setAccessible(true);
        long start = System.nanoTime();
        ImageRenamer.readForPreview(src.resolve("a.jpg"), (int) screen.invoke(null));
        long staleWaitMs = 2 * (System.nanoTime() - start) / 1_000_000 + 500;

        ImageRenamer app = edt(() -> newApp(src, dst));
        try {
            edt(() -> { call(app, "loadSourceFolder"); return null; });
            // As soon as a.jpg (index 0) starts loading, jump to b.jpg
            waitFor(() -> (int) field(app, "currentIndex") == 0, "a.jpg to start loading");
            edt(() -> { call(app, "next"); return null; });
            waitIdle(app);
            Thread.sleep(staleWaitMs);

            BufferedImage shown = edt(() -> (BufferedImage) field(field(app, "previewPanel"), "image"));
            check(currentFile(app).getFileName().toString().equals("b.jpg"), "current file should be b.jpg");
            check(shown != null && shown.getWidth() == 40,
                    "preview should be b.jpg (40 wide), got " + (shown == null ? "none" : shown.getWidth() + " wide"));
        } finally {
            close(app);
        }
    }

    private static void rotatedPreview() throws Exception {
        Path src = Files.createTempDirectory("rot-src");
        Path dst = Files.createTempDirectory("rot-dst");
        jpeg(src, "a.jpg", new BufferedImage(40, 30, BufferedImage.TYPE_INT_RGB), exifApp1(6, false));

        ImageRenamer app = openLoaded(src, dst);
        try {
            BufferedImage shown = edt(() -> (BufferedImage) field(field(app, "previewPanel"), "image"));
            check(shown != null && shown.getWidth() == 30 && shown.getHeight() == 40,
                    "orientation-6 40x30 photo should show as 30x40, got "
                            + (shown == null ? "none" : shown.getWidth() + "x" + shown.getHeight()));
        } finally {
            close(app);
        }
    }

    private static void enterWithoutDebounce() throws Exception {
        Path src = Files.createTempDirectory("enter-src");
        Path dst = Files.createTempDirectory("enter-dst");
        ImageIO.write(new BufferedImage(40, 30, BufferedImage.TYPE_INT_RGB), "jpg", src.resolve("a.jpg").toFile());

        ImageRenamer app = openLoaded(src, dst);
        try {
            // Same EDT tick as the typing, so well before the 300 ms name debounce fires
            edt(() -> {
                ((JTextField) field(app, "nameField")).setText("quick");
                app.getRootPane().getActionMap().get("renameNext").actionPerformed(null);
                return null;
            });
            check(Files.exists(dst.resolve(LocalDate.now().getYear() + "_quick.jpg")), "file should be renamed");
        } finally {
            close(app);
        }
    }

    private static void undoSelectsRestored() throws Exception {
        Path src = Files.createTempDirectory("undo-src");
        Path dst = Files.createTempDirectory("undo-dst");
        for (String name : List.of("a.jpg", "b.jpg", "c.jpg")) {
            ImageIO.write(new BufferedImage(40, 30, BufferedImage.TYPE_INT_RGB), "jpg", src.resolve(name).toFile());
        }

        ImageRenamer app = openLoaded(src, dst);
        try {
            // Rename a.jpg, move on to c.jpg, then undo: the restored a.jpg must be the one shown
            edt(() -> { ((JTextField) field(app, "nameField")).setText("first"); call(app, "renameAndNext"); return null; });
            waitIdle(app);
            edt(() -> { call(app, "next"); return null; });
            waitIdle(app);
            edt(() -> { call(app, "undoLast"); return null; });
            waitIdle(app);

            check(Files.exists(src.resolve("a.jpg")), "a.jpg should be back in the source folder");
            check(currentFile(app).equals(src.resolve("a.jpg")), "current file should be a.jpg, got " + currentFile(app));
            String counter = edt(() -> ((JLabel) field(app, "fileCounterLabel")).getText());
            check(counter.equals("Image 1 of 3"), "counter should be 'Image 1 of 3', got '" + counter + "'");
        } finally {
            close(app);
        }
    }

    private static void yearSelector() throws Exception {
        Path src = Files.createTempDirectory("year-src");
        Path dst = Files.createTempDirectory("year-dst");
        ImageIO.write(new BufferedImage(40, 30, BufferedImage.TYPE_INT_RGB), "jpg", src.resolve("a.jpeg").toFile());
        ImageIO.write(new BufferedImage(40, 30, BufferedImage.TYPE_INT_RGB), "jpg", src.resolve("b.jpg").toFile());

        ImageRenamer app = openLoaded(src, dst);
        try {
            JSpinner year = edt(() -> (JSpinner) field(app, "yearSpinner"));
            check(edt(() -> year.getValue()).equals(LocalDate.now().getYear()), "spinner should start at this year");

            // Typing a year updates the preview without leaving the field
            JFormattedTextField yearText = ((JSpinner.DefaultEditor) year.getEditor()).getTextField();
            edt(() -> {
                ((JTextField) field(app, "nameField")).setText("beach");
                yearText.setText("2019");
                return null;
            });
            waitFor(() -> ((JLabel) field(app, "generatedNameLabel")).getText().equals("2019_beach.jpeg"),
                    "preview '2019_beach.jpeg'");
            edt(() -> { call(app, "renameAndNext"); return null; });
            waitIdle(app);
            check(Files.exists(dst.resolve("2019_beach.jpeg")), "a.jpeg should become 2019_beach.jpeg");

            // The year stays for the next photo
            edt(() -> { ((JTextField) field(app, "nameField")).setText("hill"); call(app, "renameAndNext"); return null; });
            check(Files.exists(dst.resolve("2019_hill.jpg")), "b.jpg should become 2019_hill.jpg");
        } finally {
            close(app);
        }
    }

    // ---------------------------------------------------------------- runner and helpers

    private static void test(String name, Body body) {
        if (filters.length > 0 && Arrays.stream(filters).noneMatch(name::contains)) return;
        try {
            body.run();
            passed++;
            System.out.println("ok   " + name);
        } catch (Throwable t) {
            failed++;
            System.out.println("FAIL " + name + "\n       " + (t.getMessage() != null ? t.getMessage() : t));
        }
    }

    private static void guiTest(String name, Body body) {
        String reason = GraphicsEnvironment.isHeadless() ? "no display"
                // The app saves its preferences while renaming; never let tests overwrite the real ones
                : System.getProperty("java.util.prefs.userRoot") == null ? "run through ./test.sh" : null;
        if (reason == null) {
            test(name, body);
        } else if (filters.length == 0 || Arrays.stream(filters).anyMatch(name::contains)) {
            skipped++;
            System.out.println("skip " + name + " (" + reason + ")");
        }
    }

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    private static ImageRenamer newApp(Path src, Path dst) throws Exception {
        ImageRenamer app = new ImageRenamer();
        app.setVisible(true);
        ((JTextField) field(app, "sourceField")).setText(src.toString());
        ((JTextField) field(app, "destField")).setText(dst.toString());
        return app;
    }

    private static ImageRenamer openLoaded(Path src, Path dst) throws Exception {
        ImageRenamer app = edt(() -> newApp(src, dst));
        edt(() -> { call(app, "loadSourceFolder"); return null; });
        waitIdle(app);
        return app;
    }

    private static void close(ImageRenamer app) throws Exception {
        edt(() -> { app.dispose(); return null; });
    }

    private static Path currentFile(ImageRenamer app) throws Exception {
        return edt(() -> (Path) ((List<?>) field(app, "imageFiles")).get((int) field(app, "currentIndex")));
    }

    /** Waits until no folder listing or image load is running. */
    private static void waitIdle(ImageRenamer app) throws Exception {
        waitFor(() -> field(app, "currentWorker") == null, "the app to finish loading");
    }

    private static void waitFor(Callable<Boolean> condition, String what) throws Exception {
        long deadline = System.currentTimeMillis() + 30_000;
        while (!edt(condition)) {
            if (System.currentTimeMillis() > deadline) throw new AssertionError("timed out waiting for " + what);
            Thread.sleep(10);
        }
    }

    private static <T> T edt(Callable<T> body) throws Exception {
        Object[] result = new Object[1];
        Exception[] error = new Exception[1];
        SwingUtilities.invokeAndWait(() -> {
            try {
                result[0] = body.call();
            } catch (Exception e) {
                error[0] = e;
            }
        });
        if (error[0] != null) throw error[0];
        @SuppressWarnings("unchecked") T value = (T) result[0];
        return value;
    }

    private static Object field(Object target, String name) throws Exception {
        Field f = target.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return f.get(target);
    }

    private static void call(Object target, String method) throws Exception {
        Method m = target.getClass().getDeclaredMethod(method);
        m.setAccessible(true);
        m.invoke(target);
    }

    // ---------------------------------------------------------------- JPEG building

    /** An APP1 segment holding a minimal EXIF block with just the Orientation tag. */
    private static byte[] exifApp1(int orientation, boolean littleEndian) {
        ByteBuffer tiff = ByteBuffer.allocate(26).order(littleEndian ? ByteOrder.LITTLE_ENDIAN : ByteOrder.BIG_ENDIAN);
        byte order = (byte) (littleEndian ? 'I' : 'M');
        tiff.put(order).put(order).putShort((short) 42).putInt(8)    // header, IFD0 at offset 8
            .putShort((short) 1)                                     // one entry
            .putShort((short) 0x0112).putShort((short) 3).putInt(1)  // Orientation, SHORT, count 1
            .putShort((short) orientation).putShort((short) 0)
            .putInt(0);                                              // no next IFD
        return segment(0xFFE1, concat("Exif\0\0".getBytes(StandardCharsets.ISO_8859_1), tiff.array()));
    }

    private static byte[] segment(int marker, byte[] body) {
        int length = body.length + 2;
        return concat(new byte[]{(byte) (marker >> 8), (byte) marker, (byte) (length >> 8), (byte) length}, body);
    }

    /** Writes the image as a JPEG with the given segments inserted right after the start-of-image marker. */
    private static Path jpeg(Path dir, String name, BufferedImage image, byte[]... segments) throws Exception {
        ByteArrayOutputStream encoded = new ByteArrayOutputStream();
        ImageIO.write(image, "jpg", encoded);
        byte[] jpeg = encoded.toByteArray();
        byte[] out = {(byte) 0xFF, (byte) 0xD8};
        for (byte[] s : segments) out = concat(out, s);
        return Files.write(dir.resolve(name), concat(out, Arrays.copyOfRange(jpeg, 2, jpeg.length)));
    }

    private static byte[] concat(byte[] a, byte[] b) {
        byte[] result = Arrays.copyOf(a, a.length + b.length);
        System.arraycopy(b, 0, result, a.length, b.length);
        return result;
    }
}
