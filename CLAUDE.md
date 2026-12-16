# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## What this is

A single-file Java Swing desktop app (`src/ImageRenamer.java`) for renaming JPGs one at a time: it shows each `.jpg` from a source folder, the user types a custom name, and the file is **moved** into a destination folder as `<currentYear>_<name>.jpg` (or `<currentYear>_<name>_NNN.jpg` if that name is taken). No external dependencies, no build tool, no tests.

## Commands

- Build and launch: `./build.sh` (Windows: `build.bat`). It wipes `out/`, compiles with `javac --release 17`, packs `dist/ImageRenamer.jar`, then **runs the app**: it blocks until the window is closed.
- Compile only (quick check, no launch): `javac --release 17 -d out src/ImageRenamer.java`
- Run the existing jar: `./run.sh` (Windows: `run.bat`, which uses `javaw`)

`out/` and `dist/` are build output. Keep the code Java 17-compatible.

## Architecture

Everything lives in the one `ImageRenamer extends JFrame` class plus nested classes:

- **State**: `imageFiles` (sorted `.jpg` list, case-insensitive extension, non-recursive) and `currentIndex` drive everything. A renamed file is removed from `imageFiles`; skip/prev/next just move the index.
- **Background work**: `LoadListWorker` (folder listing) and `ImageLoadWorker` (image decoding) are `SwingWorker`s tracked in `currentWorker`; `setBusy()` and the progress bar wrap them. Keep file I/O for large operations off the EDT the same way.
- **Name generation**: `generateUniqueName()` checks both the cached `destinationFileNames` set and `Files.exists`. Call `refreshDestinationFiles()` after anything that changes the destination folder. The live preview (`updateGeneratedNamePreview`) is debounced by `nameUpdateTimer` (300 ms) and also gates the Rename button.
- **Undo**: one level only (`lastOperation`); it moves the file back, refusing if the original path is now occupied, then re-lists the source folder.
- **Validation**: `validateFolder()` logs errors to the log pane; `validateFolderPath()` is the silent variant used for previews. Custom names must match `[A-Za-z0-9_-]+`.
- **Feedback**: user-facing messages go through `log(message, Style)` into the colored `JTextPane`, and `setStatus()` for the status bar, not dialogs.
- **Persistence**: `java.util.prefs.Preferences` stores the last source/destination folders, window bounds and split divider (`PREF_*` keys).
- **Keyboard**: ←/→ are bound with `WHEN_ANCESTOR_OF_FOCUSED_COMPONENT` so text fields keep cursor movement; Enter (rename and next) and Esc (skip) are `WHEN_IN_FOCUSED_WINDOW`.
- Folders can be dropped onto the path fields (`FolderDropHandler`); `ImagePreviewPanel` scales the image to *fill* the panel (`Math.max`, so it crops) and anchors it top-right, as its code comment says.
