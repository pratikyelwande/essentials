# Double tap to lock

## Changelog

- **Regular wallpaper** now has a resizable tap area using the existing Empty screen off widget. A visible test confirms when each tap arrives. The lock switch starts off and requires explicit consent after a successful test. This leaves the wallpaper and daily updates alone.
- **Live wallpaper** has a separate, opt-in blank-space gesture, off by default. Its launcher check never locks the device. [Wallpaper rotation #2083](https://github.com/sameerasw/essentials/issues/2083) remains separate. A future live double-tap action must replace the current action in the same preference slot.

## Try the side-by-side build

Pick **Lite** for Essentials alone or **Full** for the built-in Island. Both test APKs use `com.sameerasw.essentials.debug` and share test data. Install only one. Update an existing test installation in place. Keep the official app installed. Permissions and widgets belong to the copy that created them.

### Keep your current wallpaper

<img src="home-static-tap-area.png" width="400" alt="Double tap to lock switch off, with Add tap area and Set up permissions buttons">

1. Open **Wallpaper** and choose the first tab (picture icon). Tap the gear beside **Apply wallpaper**. Scroll down past Auto-update and the screen selector. You do not need to apply a wallpaper.
2. Choose **Test widget** to use an existing double-tap widget. If there isn't exactly one eligible widget, choose **Add tap area** and accept the launcher prompt. If prompted to configure it, select **Require double tap**. If pinning is unavailable, manually add **Empty screen off widget** from the test app with **Require double tap**, then return to **Test widget**.
3. Locate the purple **2×** widget on Home. Long-press to move or resize it. Tap inside it twice within 300 ms. **1×** means a click reached Essentials. If it stays there, try another quick pair. **✓** means the pair registered. The test only checks delivery and cannot lock the phone.
4. Return via Recents. Use **Set up permissions** if needed for your chosen screen-off method in the test app. At **Ready**, turn on **Double tap to lock**. The widget becomes transparent. A quick pair inside it should now request a lock. Turn the switch off to show the area again and stop detection. Remove the widget to free the space.
5. **!** means locking paused. Return to the setting to check whether dispatch failed or Android did not confirm a secure lock. Review permissions and the method, then test again.

### Why the tap area ends at the widget edge

With a regular wallpaper, Pixel Launcher owns the home screen. Essentials attaches a [click action](https://developer.android.com/reference/android/widget/RemoteViews#setOnClickPendingIntent(int,%20android.app.PendingIntent)) to its own widget. Making the widget transparent leaves its boundaries in place. A clock, weather widget or app icon handles its own taps, even on a transparent part of its layout. Long-press and resize the tap area to fit the free cells. A pair must land inside the same widget. Other screen-off widgets keep their own behavior.

A live wallpaper only gets [tap commands](https://developer.android.com/reference/android/app/WallpaperManager#COMMAND_TAP) when the launcher reports an empty-space tap. Switching to live wallpaper therefore cannot extend the gesture over other widgets. Routing the touchscreen through [AccessibilityService.onMotionEvent](https://developer.android.com/reference/android/accessibilityservice/AccessibilityService#onMotionEvent(android.view.MotionEvent)) would interrupt normal touch delivery. Essentials does not use this approach.

### Use the Essentials live wallpaper

<img src="home-double-tap-lock.png" width="400" alt="Double tap to lock switch off and unavailable while the Essentials home wallpaper is inactive">

Both screenshots show the Compose settings rendered in isolation on Robolectric API 34.

1. Check that the device runs Android 14 or later for the live gesture.
2. Record both original wallpapers and make sure you can restore them. Android changes the system wallpaper even when a separate test app sets it.
3. In the test app, open **Wallpaper → Live**. Apply its live wallpaper to Home. Open the gear next to Apply and scroll to **Double tap to lock**. Grant Essentials Accessibility through **Set up permissions** only if you agree to the workspace checks and screen-off action. Use the existing **Screen off widget** settings to select the method.
4. Press **Test launcher**. Double-tap empty home space three times, about a second between pairs. Return to Essentials through Recents. No lock should occur.
5. Press **Check other screens**. For at least ten seconds, interact with icons, widgets, the app drawer, Recents and notification shade. End with one double tap on empty home space. Return via Recents. Each check expires after two minutes. Confirm only if you performed every step and only that last pair registered.
6. If the status is **Ready**, turn on the switch yourself. Double-tap a blank spot on the workspace. Turn the switch off to stop. Restore your original home and lock wallpapers after the test. Remove test-only privileges if you granted them.

## Scope and safety

The app still supports API 26. The live gesture requires Android 14 or later to verify the engine destination. It needs the active Essentials home wallpaper on the default display and a launcher that sends `WallpaperManager.COMMAND_TAP` and exposes a visible workspace to Accessibility. Static wallpaper, preview and lock-only engines cannot qualify. No launcher package or manufacturer is assumed to work.

The check is local to the Android build and default launcher component, version and update time. It cannot certify a whole launcher family. A launcher can omit commands or hide its workspace. The current check requires a visible `workspace` view ID and readable children in the focused launcher window. It rejects ambiguous windows and observable occupied locations. Commands alone carry no raw motion history, so swipes, long presses and multi-touch cannot be classified independently if a launcher misreports them. Stop using the feature if ordinary interactions trigger it.

The widget uses the same authorized screen-off methods without inspecting the workspace. The existing Accessibility service for the live gesture checks the focused workspace only on a tap during testing or while enabled. No screen content or tap coordinates are saved. The configured Accessibility or Device Admin method must already be authorized. Input requires Shizuku and sends sleep key 223 only. **Sleep may leave a phone unlocked** under lock delay or Extend Unlock. A failed operation never triggers a fallback or a retry. Choose an authorized lock method for immediate locking. No security settings change.

## Verification

The feature branches from the upstream develop tree at `18aad464512019c49270cebc7e94ae2633e9146c` with the existing fork history preserved. The baseline and feature builds use Island `83a20a7b8d29e5ea6b2844370fdf789bddb9eee7`. Run the Gradle wrapper with Corretto 21, SDK 37.0 and 37.1 and the sibling Island checkout.

```sh
./gradlew assembleDebug testDebugUnitTest :app:assembleLiteSideBySide :app:assembleFullSideBySide
python3 scripts/validate_strings.py
./gradlew lintDebug :app:lintLiteDebug :app:lintFullDebug --continue --no-configuration-cache
```

Both debug builds and both side-by-side builds passed. The two test APKs passed signature and package checks. The standard unit suites passed 286 tests in Lite, 289 in Full, 154 in Island Core and 4 in Island SDK. Lite skipped three tests that require the built-in Island. The 17 gesture, launcher-check and dispatch tests ran in each app variant.

An additional seven tests passed in an isolated Robolectric API 34 run using a temporary Gradle init script. These covered pinning a new widget, reusing an existing widget, the visible test markers, stale or revoked access, a mocked accessibility lock, legacy clicks and the settings render. The simulation checked that regular wallpaper setup preserved the live preferences. No test dependencies were added to the project.

All 74 translation files passed the repository validator. Lint remains red. The baseline has 462 library errors and conflicting Android test dependencies on `androidx.concurrent` versions 1.1.0 and 1.2.0. Translation coverage remains incomplete. The feature has 29 translatable strings, including 11 for the regular wallpaper update. English and Hindi are included. Other locales fall back to English.

## Physical test matrix

| Physical device | Launcher | Android / launcher version | Intentional / ordinary interactions | Median / p95 | Support |
|---|---|---|---|---|---|
| Pixel 10 Pro XL, regular wallpaper | Pixel Launcher | Versions unknown | User confirmed double tap works inside the updated tap area. No controlled counts | Unmeasured | Limited to the widget. No response over other widgets. Secure lock unverified |
| Pixel 10 Pro XL, live wallpaper | Pixel Launcher | Versions unknown | User tried three pairs on empty space | Unmeasured | Live launcher check failed |
| Samsung | One UI Home | Unverified | Unrun | Unmeasured | Unverified |
| Motorola | Stock home | Unverified | Unrun | Unmeasured | Unverified |
| Additional OEM | Third-party launcher | Unverified | Unrun | Unmeasured | Unverified |

No physical configuration has completed the test protocol. For each configuration record the exact model, OS, launcher version and screen-off method. Run 50 intentional pairs and 50 ordinary interactions. Check single, rapid, slow and distant taps, swipe, long press, multi-touch, icons, widgets, drawer, Recents, shade, other apps, preview, keyguard, screen off, rotation, engine replacement, permission revocation and the off state. Count unintended locks and wakes separately. Measure from the second command or widget click to keyguard lock, excluding and reporting sleep-only outcomes separately. Target a median and p95 under 250 ms with zero unintended locks or wakes. Repeat after process restart and reboot.

Verify unchanged daily scheduling and cached images, custom images and video, blur, parallax, album art, clock, AOD, dock, preview, separate home and lock wallpapers and existing widget actions. Toggling the setting must trigger no new downloads, mode changes or worker rescheduling. Do not submit upstream until the feature has its own approved, assigned issue and physical validation.
