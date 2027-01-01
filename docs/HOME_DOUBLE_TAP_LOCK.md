# Double tap to lock

## Changelog

Adds an opt-in gesture to the existing live wallpaper, off by default. The launcher check never locks the device. The switch uses one action slot, separate from playback, downloads, daily updates and widget actions. [Wallpaper rotation #2083](https://github.com/sameerasw/essentials/issues/2083) remains a separate feature. A future double-tap action must use the same slot and replace the current choice.

<img src="home-double-tap-lock.png" width="400" alt="Double tap to lock switch off and unavailable while the Essentials home wallpaper is inactive">

The screenshot shows the Compose setting rendered in isolation on Robolectric API 34. No physical launcher has been verified yet.

## Try the side-by-side build

1. Pick **Lite** for Essentials alone or **Full** for the built-in Island. Both test APKs use `com.sameerasw.essentials.debug` and share test data. Install only one. Keep the official app installed.
2. Record both original wallpapers and make sure you can restore them. Android changes the system wallpaper even when a separate test app sets it.
3. In the test app, open **Wallpaper → Live**. Apply its live wallpaper to Home. Open the gear next to Apply and scroll to **Double tap to lock**. Grant Essentials Accessibility through **Set up permissions** only if you agree to the workspace checks and screen-off action. Use the existing **Screen off widget** settings to select the method.
4. Press **Test launcher**. Double-tap empty home space three times, about a second between pairs. Return to Essentials through Recents. No lock should occur.
5. Press **Check other screens**. For at least ten seconds, interact with icons, widgets, the app drawer, Recents and notification shade. End with one double tap on empty home space. Return via Recents. Each check expires after two minutes. Confirm only if you performed every step and only that last pair registered.
6. If the status is **Ready**, turn on the switch yourself. Double-tap a blank spot on the workspace. Turn the switch off to stop. Restore your original home and lock wallpapers after the test. Remove test-only privileges if you granted them.

## Scope and safety

The app still supports API 26. This gesture requires Android 14 or later to verify the engine destination. It needs the active Essentials home wallpaper on the default display and a launcher that sends `WallpaperManager.COMMAND_TAP` and exposes a visible workspace to Accessibility. Static wallpaper, preview and lock-only engines cannot qualify. No launcher package or manufacturer is assumed to work.

The check is local to the Android build and default launcher component, version and update time. It cannot certify a whole launcher family. A launcher can omit commands or hide its workspace. The current check requires a visible `workspace` view ID and readable children in the focused launcher window. It rejects ambiguous windows and observable occupied locations. Commands alone carry no raw motion history, so swipes, long presses and multi-touch cannot be classified independently if a launcher misreports them. Stop using the feature if ordinary interactions trigger it.

The existing Accessibility service checks the focused workspace only on a tap during testing or while enabled. No screen content or tap coordinates are saved. The configured Accessibility or Device Admin method must already be authorized. Input requires Shizuku and sends sleep key 223 only. **Sleep may leave a phone unlocked** under lock delay or Extend Unlock. A failed operation never triggers a fallback or a retry. Choose an authorized lock method for immediate locking. No security settings change.

## Verification

The feature branches from the upstream develop tree at `18aad464512019c49270cebc7e94ae2633e9146c` with the existing fork history preserved. The baseline and feature builds use Island `83a20a7b8d29e5ea6b2844370fdf789bddb9eee7`. Run the Gradle wrapper with Corretto 21, SDK 37.0 and 37.1 and the sibling Island checkout.

```sh
./gradlew assembleDebug testDebugUnitTest :app:assembleLiteSideBySide :app:assembleFullSideBySide
python3 scripts/validate_strings.py
./gradlew lintDebug :app:lintLiteDebug :app:lintFullDebug --continue --no-configuration-cache
```

Both debug builds and both side-by-side builds passed. The two test APKs passed signature and package checks. The standard unit suites passed 283 tests in Lite, 286 in Full, 154 in Island Core and 4 in Island SDK. Lite skipped three tests that require the built-in Island. The 14 gesture, launcher-check and dispatch tests ran in each app variant.

All 74 translation files passed the repository validator. Lint remains red. The baseline has 462 library errors and conflicting Android test dependencies on `androidx.concurrent` versions 1.1.0 and 1.2.0. App lint also flags 18 new strings as missing translations. English and Hindi are included. Other locales fall back to English.

## Physical test matrix

| Physical device | Launcher | Android / launcher version | Intentional / ordinary interactions | Median / p95 | Support |
|---|---|---|---|---|---|
| Pixel | Pixel Launcher | Unverified | Unrun | Unmeasured | Unverified |
| Samsung | One UI Home | Unverified | Unrun | Unmeasured | Unverified |
| Motorola | Stock home | Unverified | Unrun | Unmeasured | Unverified |
| Additional OEM | Third-party launcher | Unverified | Unrun | Unmeasured | Unverified |

For each configuration record the exact model, OS, launcher version and screen-off method. Run 50 intentional pairs and 50 ordinary interactions. Check single, rapid, slow and distant taps, swipe, long press, multi-touch, icons, widgets, drawer, Recents, shade, other apps, preview, keyguard, screen off, rotation, engine replacement, permission revocation and the off state. Count unintended locks and wakes separately. Measure from the second command to keyguard lock, excluding and reporting sleep-only outcomes separately. Target a median and p95 under 250 ms with zero unintended locks or wakes. Repeat after process restart and reboot.

Verify unchanged daily scheduling and cached images, custom images and video, blur, parallax, album art, clock, AOD, dock, preview, separate home and lock wallpapers and existing widget actions. Toggling the setting must trigger no new downloads, mode changes or worker rescheduling. Do not submit upstream until the feature has its own approved, assigned issue and physical validation.
