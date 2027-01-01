# Essentials Lite 23.3 test build

[Download the Android test APK](https://github.com/pratikyelwande/essentials/raw/refs/heads/test-downloads/Essentials-Lite-23.3.apk) · [SHA-256 checksum](SHA256SUMS) · [Source and testing guide](https://github.com/pratikyelwande/essentials/blob/7a01a5357190037f7e8fc713bc7120e49991826f/docs/HOME_DOUBLE_TAP_LOCK.md)

This unofficial, debug-signed test APK uses the separate package `com.sameerasw.essentials.debug`. It can coexist with the official app. Choose **Update** over the previous side-by-side test build to keep your test data.

## Test with a regular wallpaper

Open **Wallpaper → picture tab → gear → Double tap to lock**. Choose **Test widget** if you have one double-tap widget in this app, or **Add tap area**. Tap inside the purple **2×** widget twice quickly. **1×** means it received a tap. **✓** confirms a pair. The test cannot lock your device.

Return to the test app via Recents, review the screen-off method and its permissions, then turn on the switch. The widget becomes transparent and only its area can trigger the lock. Turn off the switch to see its location. **!** means locking paused. Check the status in the app.

The separate live wallpaper gesture requires Android 14 or newer, the Essentials home live wallpaper, Essentials Accessibility and a successful launcher check. Both switches start off. No physical launcher has passed verification yet. Shizuku sleep can leave the device unlocked under the system lock policy.
