# TenShell

A BlackBerry 10 style shell for the Zinwa Q25 on LineageOS 24 (Android 17): the lock screen, home with Active
Frames, the Hub, Peek, quick settings, the status bar, the keyboard, and Phone, Messages, Contacts and Email.

It is written from scratch in Kotlin, after how BlackBerry 10 looks and moves. **There are no BlackBerry files in this repository.** It comes with free
icons and type, and works without anything from BlackBerry. If you have your own copy of the BlackBerry 10
software, a script can put its icons, typeface and wallpapers on your phone; see [Original assets](#original-assets).

This is a hobby project, not connected with or endorsed by BlackBerry, Zinwa or LineageOS. BlackBerry is a
trademark of BlackBerry Limited.

## What you need

- A Zinwa Q25 with an unlocked bootloader, running the `Q25` build of LineageOS 24, **userdebug**, with USB
  debugging and rooted debugging on (Settings > System > Developer options). It has only been tried on this phone:
  sizes are fixed for its 720 x 720 screen, and the install script changes files on the system partitions.
- Linux with `adb`, JDK 21 or later and the Android SDK, platform 37 (put `sdk.dir=…` in `local.properties`).
- `python3` with `fonttools`.

The script replaces the home app, dialler, SMS app, keyboard, system typeface and screen density. Use it on a phone
you are ready to set up again.

## Build and install

The shell is compiled against the phone's own framework, which is not in the repository. With the phone plugged in,
this takes it from there; it needs [dex2jar](https://github.com/pxb1988/dex2jar/releases) 2.4, unpacked:

```sh
ADB=$(command -v adb) sh tools/stubs.sh ~/Downloads/dex-tools-v2.4
```

Then:

```sh
./gradlew assembleRelease
ADB=$(command -v adb) sh tools/install.sh
```

The phone restarts once. Afterwards `tools/install.sh quick` replaces only the app, without a restart, and
`tools/install.sh undo` brings Android's own home and typeface back. A LineageOS update removes the shell: run the
install script again. `tools/letters.py` optionally fixes Android's uneven letter spacing at this density; it patches
`libhwui.so` on the phone and keeps the old file beside it.

## Original assets

BlackBerry's icons, Slate typeface and wallpapers belong to BlackBerry. They are not here, please do not add them or
ask for them in issues, and do not share a phone image or package that has them. The importer reads files from a copy
of BlackBerry 10 that **you** have, on your computer, and puts them on your own phone.

See [originals/README.md](originals/README.md).

## Keys

| Key | What it does |
| --- | --- |
| BlackBerry key | The menu of the app in front; held, the assistant |
| End | Hangs up, or goes home |
| Alt + Enter | Next language; hold Alt to choose from the list |
| Sym | Signs; again for the second page, then four pages of emoji. The letter on each cell types it |
| A letter, held | Its capital, then its accents |

Hold an icon on home to move the icons about: carry it where it should go, to another page by its edge. The bin deletes
the app, the "i" on the one you held opens its App Info. By the trackpad: hold the click, move, click to put it down;
the BlackBerry key has the menu.

On the PIN page the letter keys type the figures printed on them.

## Known limits

- SIM, calls, texts, headsets and Google mail sign-in have had little or no testing on a real network and account.
- Signing in to Gmail with the phone's Google account may be refused by Google for a build it does not know; an app
  password works in its place.
- Android's own PIN pad still does the checking, underneath the shell's page.

## Licences of what is included

Source Sans 3 (SIL Open Font License 1.1), Phosphor Icons (MIT), Android Mail (EPL 2.0). The word lists are described
in [NOTICE](shell/src/main/assets/words/NOTICE), and the texts are in [licenses](licenses).
