# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## What this is

A single-file Java Swing desktop app (`src/ImageRenamer.java`) for renaming JPGs one at a time: it shows each `.jpg` from a source folder, the user types a custom name, and the file is **moved** into a destination folder as `<year>_<name>.<ext>` (or `<year>_<name>_NNN.<ext>` if that name is taken). The year comes from `yearSpinner` (starts at the current year, not saved; it is for organizing, not the photo's date). `.jpg` and `.jpeg` are accepted and the lower-cased original extension is kept. No external dependencies, no build tool, no test framework.

## Commands

- Build and launch: `./build.sh` (Windows: `build.bat`). It wipes `out/`, compiles with `javac --release 17`, packs `dist/ImageRenamer.jar`, then **runs the app**: it blocks until the window is closed.
- Compile only (quick check, no launch): `javac --release 17 -d out src/ImageRenamer.java`
- Tests: `./test.sh`; one test or group: `./test.sh undo` (runs tests whose name contains the word)
- Run the existing jar: `./run.sh` (Windows: `run.bat`, which uses `javaw`)

`out/` and `dist/` are build output. Keep the code Java 17-compatible.

### Tests

`test/ImageRenamerTest.java` is plain Java (a `main` with `test(...)`/`check(...)`), not JUnit, to keep the project dependency-free. Add a test by writing a method and registering it in `main`.

- `gui:` tests open real windows and drive the app through reflection on its private fields and methods, so renaming one of those fields breaks them. They are skipped without a display.
- Always run them through `test.sh`: renaming saves preferences, and the script points `java.util.prefs.userRoot` and `java.io.tmpdir` at a throwaway folder. Run directly, the GUI tests skip themselves rather than overwrite the user's saved folders.
- The pure helpers they test (`readExifOrientation`, `applyExifOrientation`, `readForPreview`) are package-private static on purpose.

## Architecture

Everything lives in the one `ImageRenamer extends JFrame` class plus nested classes:

- **State**: `imageFiles` (from `listImageFiles()`: sorted `.jpg`/`.jpeg`, case-insensitive, non-recursive) and `currentIndex` drive everything. A renamed file is removed from `imageFiles`; skip/prev/next just move the index.
- **Background work**: `LoadListWorker` (folder listing) and `ImageLoadWorker` (image decoding) are `SwingWorker`s tracked in `currentWorker`; `setBusy()` and the progress bar wrap them. Keep file I/O for large operations off the EDT the same way. Only the worker that is still `currentWorker` may touch the UI in `done()`: a load that finishes late would otherwise show a different photo from the one being renamed. Starting a new image load cancels the old one (`cancelImageLoad()`).
- **Preview loading**: `readForPreview()` subsamples while decoding so the shorter side just covers the largest screen; `applyExifOrientation()` then rotates it upright. Both affect only the preview: the file itself is moved untouched.
- **Name generation**: `generateUniqueName()` checks both the cached `destinationFileNames` set and `Files.exists`. Call `refreshDestinationFiles()` after anything that changes the destination folder. The live preview (`updateGeneratedNamePreview`) is debounced by `nameUpdateTimer` (300 ms) and also gates the Rename button.
- **Undo**: one level only (`lastOperation`); it moves the file back, refusing if the original path is now occupied, then re-lists the source folder.
- **Validation**: `validateFolder()` logs errors to the log pane; `validateFolderPath()` is the silent variant used for previews. Custom names must match `[A-Za-z0-9_-]+`.
- **Feedback**: user-facing messages go through `log(message, Style)` into the colored `JTextPane`, and `setStatus()` for the status bar, not dialogs.
- **Persistence**: `java.util.prefs.Preferences` stores the last source/destination folders, window bounds and split divider (`PREF_*` keys).
- **Keyboard**: ←/→ are bound with `WHEN_ANCESTOR_OF_FOCUSED_COMPONENT` so text fields keep cursor movement; Enter (rename and next) and Esc (skip) are `WHEN_IN_FOCUSED_WINDOW`.
- Folders can be dropped onto the path fields (`FolderDropHandler`); `ImagePreviewPanel` scales the image to *fill* the panel (`Math.max`, so it crops) and anchors it top-right, as its code comment says.
