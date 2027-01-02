# TenShell

TenShell is an Android shell in the style of BlackBerry 10. It runs on the Zinwa Q25 with LineageOS 24 (Android 17).

It replaces these parts of Android:

- Lock screen, status bar, quick settings, volume and power menus
- Home screen, with Active Frames, app pages and folders
- Hub, with Peek and message previews
- Keyboard, with word prediction in five languages
- Phone, Messages, Contacts and Email
- Calendar, Camera, Pictures, Clock and Calculator

TenShell is written in Kotlin and contains no BlackBerry files. It uses free icons and fonts. You can add the original
BlackBerry icons, font and wallpapers from your own copy of BlackBerry 10. See [Original BlackBerry assets](#original-blackberry-assets).

This is a hobby project. It is not affiliated with BlackBerry, Zinwa or LineageOS. BlackBerry is a trademark of
BlackBerry Limited.

## Requirements

Phone:

- Zinwa Q25 with an unlocked bootloader. Other phones are not supported.
- LineageOS 24, `Q25` userdebug build.
- USB debugging and rooted debugging turned on in Developer options.

Computer:

- Linux with `adb`
- JDK 21 or later
- Android SDK Platform 37, with `sdk.dir` set in `local.properties`
- Python 3 with `fonttools`
- [dex2jar 2.4](https://github.com/pxb1988/dex2jar/releases)

The installer changes system files. It also replaces the default home, phone, SMS and keyboard apps. Back up your phone
first.

## Install

1. Connect the phone with USB.

2. Create the framework library for the build. This step copies the Android framework from your phone.

   ```sh
   sh tools/stubs.sh ~/Downloads/dex-tools-v2.4
   ```

3. Build the apps.

   ```sh
   ./gradlew assembleRelease
   ```

4. Install them. The phone restarts once.

   ```sh
   sh tools/install.sh
   ```

A LineageOS update removes TenShell. Run `tools/install.sh` again after each update.

| Command | Result |
| --- | --- |
| `tools/install.sh quick` | Updates the main app without a restart |
| `tools/install.sh undo` | Removes TenShell and restores the Android apps |
| `tools/letters.py` | Optional. Improves letter spacing in all apps |

## Original BlackBerry assets

BlackBerry icons, fonts and wallpapers are copyrighted. This repository does not include them. Please do not upload them
here or ask for them in issues.

The import script reads them from a BlackBerry 10 autoloader on your computer and copies them to your phone. See
[originals/README.md](originals/README.md) for instructions.

## Keyboard shortcuts

| Key | Action |
| --- | --- |
| BlackBerry key | Opens the menu |
| BlackBerry key, held | Opens the assistant |
| End | Ends a call or goes to the home screen |
| Alt + Enter | Switches the input language |
| Sym | Opens symbols. Press again for more symbols and emoji |
| Letter key, held | Types a capital letter or an accent |

To type an emoji, press Sym three times. Then press the letter shown next to the emoji.

You can type a numeric PIN with the letter keys that have numbers on them.

## Home screen

Hold an icon for one second to edit the home screen.

| Action | Result |
| --- | --- |
| Drag an icon | Moves it. Hold it at the screen edge to change pages |
| Hold an icon over another icon | Creates a folder |
| Tap the bin | Uninstalls the app |
| Tap the "i" | Opens App Info |
| Tap an empty area | Stops editing |

With the trackpad, hold the click on an icon to pick it up. Click again to place it. Press the BlackBerry key for more
options.

## Volume and brightness

The volume keys change the volume in use. Tap the arrow on the volume panel, or pull the panel down, to set media,
ringtone, notification and alarm volume separately. The BlackBerry key moves the trackpad to the panel.

The brightness slider is in Quick Settings, below the switches. Tap the sun icon for automatic brightness.

## Calculator

The calculator, tip and converter pages follow BlackBerry 10. Swipe the keys sideways for functions and trigonometry. Pull the display down for earlier sums.

Type with the digits and signs printed on the letter keys. Enter works out the sum, and Backspace deletes. The trackpad moves between the keys.

## Calendar

The calendar has day, week, month and agenda views. It shows every calendar that Android syncs, including Google and work accounts, and calendars that are only on the phone. Choose the ones to show with Calendars in the menu.

Swipe sideways to change the day or week, and up or down to change the month. Tap a free hour, then tap it again to add an event. Hold an event for its menu. Calendar files (.ics) open as an event to save.

| Key | Action |
| --- | --- |
| M, W, D, A | Month, week, day, agenda |
| T | Today |
| N, P | Next, previous |
| C | Add an event |
| G | Go to a date |
| S | Search |
| E, Backspace | Edit or delete the highlighted event |

## Clock

The clock has four tabs in its side panel: alarm clock, world clock, stopwatch and timer.

Each alarm is a dot on the ring of the clock, red for the morning and blue for the afternoon. Drag a dot to change the time. Drag the handle of the timer to set it; a full turn is an hour.

Alarms ring while the phone is locked and after a restart, before the PIN is entered. An alarm that nobody stops ends after ten minutes and shows up in the Hub. The clock also takes alarms and timers from the assistant and other apps.

| Key | Action |
| --- | --- |
| C | Add an alarm or a city |
| L | Alarm list, or a lap on the stopwatch |
| Space | Starts or stops the stopwatch or the timer |
| R | Resets the stopwatch or the timer |
| E | Sets the time of the timer |
| Backspace | Deletes the highlighted alarm or city |

## Camera

The camera follows the BlackBerry Classic. The picture fills the screen, and the keys do the work.

| Key | Action |
| --- | --- |
| Space or a volume key | Takes a picture. Hold to focus, and release to take it |
| Trackpad click | Presses the highlighted button |
| Trackpad left and right | Moves the highlight |
| Trackpad up and down | Zooms |
| BlackBerry key | Opens the settings |
| S | Switches the camera |
| V | Records a video |
| P | Opens the last picture |
| F, T, R, N, H, G | Flash, timer, aspect ratio, scene, HDR, grid lines |

Tap the picture to focus there. Hold to lock the focus. Drag the small picture in the corner up to see it, share it or
delete it. Codes are read automatically, and a bar at the top offers to open them.

## Pictures

Pictures shows everything on the phone by month. The side panel has albums, favorites, videos and recently deleted items. Deleted items are kept for 30 days.

Swipe to go to the next picture, and pinch or double-tap to enlarge it. Hold a picture for its menu. Set as Wallpaper uses the part of the picture on the screen. Wallpapers set in other apps work too. Original Wallpaper in the menu brings back the first one.

| Key | Action |
| --- | --- |
| Trackpad | Moves between pictures. A click opens one, or plays a video |
| Space | Next picture. Plays or pauses a video |
| I, O | Enlarge, reduce |
| T, B | First, last |
| L | Slideshow |
| S, E | Share, edit |
| F | Favorite |
| W | Set as wallpaper |
| R | Rotate |
| M | Move to another album |
| P | Properties, and rename |
| C | Camera |
| Backspace | Delete |

## Limitations

- Google may block email sign-in with the phone's Google account. Use an app password instead.
- The screen layout only supports 720 x 720 pixels.

## Third-party licences

- [Source Sans 3](licenses/Source-Sans-3.md): SIL Open Font License 1.1
- [Phosphor Icons](licenses/Phosphor.txt): MIT License
- [ZXing](licenses/ZXing.txt): Apache License 2.0
- Android Mail (Eclipse Angus): Eclipse Public License 2.0
- World map: [Natural Earth](https://www.naturalearthdata.com), public domain
- Word lists: see [NOTICE](shell/src/main/assets/words/NOTICE)
