# Image Renamer

A small Java desktop app for renaming JPG photos one at a time. It shows each `.jpg` or `.jpeg` from a source folder, you type a name, and the file is moved to a destination folder as:

```
<year>_<name>.jpg        e.g. 2026_beach-sunset.jpg
<year>_<name>_001.jpg    if that name is already taken
```

## Requirements

JDK 17 or newer (`javac`, `jar` and `java` on your PATH). No other dependencies.

## Build and run

```bash
./build.sh   # compiles, builds dist/ImageRenamer.jar, then launches it
./run.sh     # launches an existing build
```

On Windows, use `build.bat` and `run.bat`.

## Tests

```bash
./test.sh        # all tests
./test.sh exif   # only tests whose name contains "exif"
```

Some tests open the app's window for a moment; they are skipped when there is no display.

## Usage

1. Choose a **Source Folder** and a **Destination Folder** with **Browse...**, or drag a folder onto either field.
2. Click **Load Images**. Every `.jpg` and `.jpeg` file directly inside the source folder is listed, sorted by name. Subfolders are not included.
3. Pick the **Year** if it should not be the current one; it starts at the current year each time the app opens and stays as you set it until you change it.
4. Type a **Custom Name** (letters, digits, `_` and `-` only). **New Name** shows the file name it will get.
5. Press **Rename & Next**. The file keeps its extension: `.jpeg` stays `.jpeg`.

| Key | Action |
|-----|--------|
| Enter | Rename and go to the next image |
| Esc | Skip this image |
| ← / → | Previous / next image |

**Undo Last** moves the most recently renamed file back to where it was. Only one step can be undone. **Open Destination** opens the destination folder in your file manager.

Files are **moved**, not copied: once renamed, a file is no longer in the source folder. If source and destination are the same folder, files are renamed in place.

The app remembers the last folders you used, the window size and position, and the divider position.

## License

Copyright (C) 2026 minguinrd

Licensed under the GNU General Public License, version 3 or (at your option) any later version (GPL-3.0-or-later). See [LICENSE](LICENSE).
