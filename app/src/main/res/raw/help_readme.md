# ADB Touchpad Setup Guide

Use this phone as a touchpad for its own mouse cursor.

What you need:
- Developer options enabled
- USB debugging enabled
- Wireless debugging enabled
- Accessibility service enabled for this app

First-time setup (Setup tab):
1. Check that Device compatibility is green (Android 13+, ARM64).
2. Open Developer options and turn on USB debugging and Wireless debugging.
3. Open Wireless debugging and tap Pair device with pairing code. Keep that popup open.
4. In the Setup tab, enter the pairing port and the 6-digit code, then tap Pair.
5. Tap Open Accessibility settings and enable ADB Touchpad Service.
6. Tap Connect backend.
7. When all steps are green, tap Continue to Home.

Healthy state (Home tab):
- Status: Ready (or Active while capturing)
- ADB connection: Connected
- Accessibility service: Enabled

Daily use:
1. Open the app (Home tab).
2. Choose Fullscreen Mouse or Touchpad.
3. Tap Start. Use the screen like a touchpad.
4. Tap Stop Touch Capture when finished.

If Android forgets pairing after a reboot or after Wireless debugging changes, pair again with a fresh code.

Useful settings:
- Mouse sensitivity controls cursor speed.
- Vertical and horizontal scroll pixels per event control two-finger scroll speed.
- Edge scroll activation distance in px controls how far you must push past an edge.
- Invert horizontal scroll direction and Invert vertical scroll direction change scroll feel.
- Enable edge-push scroll on left and right edges lets you disable side-entry scrolling.
- Restore cursor to pre-scroll position after edge scroll returns the cursor after one-finger edge scrolling ends.

One-finger edge scroll:
1. Move the cursor to a screen edge.
2. Keep pushing your finger farther in that same direction.
3. After the activation distance is reached, edge scroll starts.

Floating touchpad window (default):
- Only the small pad window captures touch; the rest of the screen works normally.
- Drag the bar on top of the pad to move it. The arrow button collapses it.
- Bottom bar categories: Mouse, Touchpad (size, opacity, wheel), Gestures, Fullscreen (edge zones), Nav, Settings (service).
- Left / Right buttons click at the cursor. Hold a button while moving the pad to drag.
- The wheel strip next to the pad scrolls up and down like a mouse wheel.
- Tap = click, double / triple tap = double / triple click, tap then tap again and drag = select, two-finger tap = right click, two-finger drag = scroll, three-finger tap = middle click, three-finger swipe = home / back / recents / notifications.

Fullscreen mode and side strips:
- Turn off the floating window to use the whole screen as a touchpad.
- Fullscreen category -> "Keep side touch enabled": percentage strips per edge, separate portrait and landscape values, Apply / Cancel / Reset. The amber strips appear only in the settings preview.

Power button:
- Stops on screen off, and (best effort) when the power menu opens. Android does not allow normal apps to intercept the power button itself. Other stop options: notification Stop action, Quick Settings tile, Emergency stop in Settings -> Service.

Notes:
- Edge activation uses push distance, not a timer.
- Once edge scroll starts, you can scroll in any direction.
- Edge highlights only show when the debug diagnostics overlay is enabled.

Cursor calibration:
- Use Calibrate Cursor Center Mapping if center snap or restore feels off.
- The app stores separate calibration for portrait and landscape.
- During calibration, do not touch the screen until it finishes.

Troubleshooting:
- If pairing fails, reopen Pair device with pairing code and enter the fresh port and code quickly.
- If connect fails, make sure Wireless debugging is still enabled and re-pair if needed.
- If touch capture does not start, confirm the accessibility service is still enabled.
- If the app is killed in the background, set battery usage to Unrestricted if your phone offers that option.

Technical notes:
- The app uses a bundled on-device adb binary.
- Cursor movement and scroll output are sent through an ADB/HID path.
- No root is required.
