# BlackBerry 10's own icons, typeface and wallpapers

The shell looks for BlackBerry's drawings in `/system_ext/media/tenshell` on the phone and uses its own, free ones
where there are none. `originals.sh` fills that folder from a copy of BlackBerry 10 that you have.

There is nothing of BlackBerry's in this repository: only the names of the files and where they lie in the system.
The files belong to BlackBerry Limited. Whether you may use your copy this way depends on where you live and on the
licence it came with. Keep what the script makes to yourself: do not upload it, and do not put it in a phone image.

## You need

- A BlackBerry 10 **autoloader** (the `.exe` that installs the system over USB) for the BlackBerry Classic, version
  10.3.3. It is only read, never run. This is tried with 10.3.3.3216; other versions and phones may lack some files,
  and those keep our own icons. We do not provide or link to one.
- The shell installed on the phone, with USB debugging and rooted debugging on.
- Python 3 with three packages:

  ```sh
  python3 -m venv ~/.venvs/tenshell
  ```

  ```sh
  ~/.venvs/tenshell/bin/pip install numpy pillow fonttools
  ```

## Put them on

With the phone plugged in, from the top of the repository:

```sh
PYTHON=~/.venvs/tenshell/bin/python sh originals/originals.sh ~/Downloads/YourAutoloader.exe
```

It takes a few seconds and ends with a line that counts what went over. Home restarts by itself. The keyboard and
other apps pick the typeface up after `tools/install.sh`, which also gives it to the rest of Android.

| | |
| --- | --- |
| `originals.sh` | Puts them on again, from what was taken before |
| `originals.sh wallpaper Vivid` | Another wallpaper: `Dark`, `Vivid` or `Work` |
| `originals.sh undo` | Takes them off the phone |

A LineageOS update removes them: run `tools/install.sh`, then `originals.sh`, once more.

What was taken stays on your computer in `~/.cache/tenshell-originals`. Delete that folder and it is gone.

## How it works

`image.py` finds the two partitions inside the autoloader and reads files out of them. `list.txt` says which file
stands for which of our icons. `build.py` puts each at the size and place of the icon it replaces, and gives Slate
the names and line heights of Source Sans, so no page moves.
