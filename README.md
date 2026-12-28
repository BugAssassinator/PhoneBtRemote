# PhoneBtRemote — Bluetooth HID Mouse, Keyboard & TV Remote

A native Kotlin Android app that turns an Android phone into a wireless **Bluetooth HID (Human Interface Device)** mouse, keyboard, and navigation remote for Google TV / Android TV (tested on Haier Google TV)—requiring **zero companion apps** on the TV.

## Features
- **Touch Trackpad:** Smooth relative cursor movement, single-tap left click, two-finger vertical scroll, and two-finger tap right-click.
- **Full Keyboard Input:** Real-time text input mapped to USB HID scan codes (`Report ID 2`) with Shift modifier support, Enter, and Backspace.
- **TV Remote Controls:** Tactile 5-way D-pad (Up, Down, Left, Right, OK) plus Consumer Control (`Report ID 3`) **Back** (`0x0224`) and **Home** (`0x0223`) buttons with haptic feedback.
- **Foreground Service:** Keeps the Bluetooth HID connection stable while in use.

## How to Use
1. Build and install the APK on an Android 9+ (API 28+) phone.
2. Open the app, grant Bluetooth permissions, and tap **Make Discoverable**.
3. On your Google/Android TV, go to **Settings → Remotes & Accessories → Pair accessory** and select your phone.
