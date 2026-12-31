# Original BlackBerry assets

This script copies the original BlackBerry 10 icons, font and wallpapers from your own BlackBerry 10 software to your
phone. TenShell uses its own free assets when an original is missing.

This repository contains only file names. It does not contain BlackBerry files. The files belong to BlackBerry Limited,
so check that you are allowed to use your copy. Do not share the extracted files or a phone image that contains them.

## Requirements

- A BlackBerry Classic autoloader (`.exe`) with BlackBerry 10.3.3. The script is tested with version 10.3.3.3216. It
  reads the file and does not run it. This project does not provide autoloaders.
- A phone with TenShell installed, USB debugging and rooted debugging.
- Python 3 with `numpy`, `pillow` and `fonttools`:

  ```sh
  python3 -m venv ~/.venvs/tenshell
  ```

  ```sh
  ~/.venvs/tenshell/bin/pip install numpy pillow fonttools
  ```

## Import

1. Connect the phone with USB.

2. Run the script from the main folder of this repository.

   ```sh
   PYTHON=~/.venvs/tenshell/bin/python sh originals/originals.sh ~/Downloads/YourAutoloader.exe
   ```

3. Run the installer to use the BlackBerry font in all apps. The phone restarts.

   ```sh
   sh tools/install.sh
   ```

Run steps 2 and 3 again after a LineageOS update.

## Other commands

| Command | Result |
| --- | --- |
| `originals.sh` | Copies the extracted files to the phone again |
| `originals.sh wallpaper Vivid` | Changes the wallpaper to `Dark`, `Vivid` or `Work` |
| `originals.sh undo` | Removes the original assets from the phone |

The extracted files are stored in `~/.cache/tenshell-originals` on your computer. You can delete this folder at any time.

## Files

| File | Purpose |
| --- | --- |
| `originals.sh` | Runs the import and copies files to the phone |
| `image.py` | Reads files from the autoloader |
| `build.py` | Resizes icons and adjusts the font for TenShell |
| `list.txt` | Lists the BlackBerry file for each icon |
