/*
 * Copyright (c) 2026 sameerasw.com
 * License: MIT License
 */

package com.sameerasw.essentials.services.handlers

import android.app.KeyguardManager
import android.app.WallpaperManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Rect
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import com.sameerasw.essentials.data.repository.SettingsRepository
import com.sameerasw.essentials.domain.HomeLockGuard
import com.sameerasw.essentials.domain.HomeTapCheck
import com.sameerasw.essentials.domain.HomeWallpaperGestureHandler
import com.sameerasw.essentials.services.LiveWallpaperService
import com.sameerasw.essentials.services.tiles.ScreenOffAccessibilityService
import com.sameerasw.essentials.utils.DeviceLockUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal class HomeWallpaperLock(
    private val context: Context,
    private val repository: SettingsRepository,
    private val scope: CoroutineScope,
) {
    private val gestures = HomeWallpaperGestureHandler(SystemClock::elapsedRealtime)
    private val worker = Dispatchers.IO.limitedParallelism(1)
    private val power = context.getSystemService(PowerManager::class.java)
    private val keyguard = context.getSystemService(KeyguardManager::class.java)

    fun reset() = gestures.reset()

    fun tap(x: Int, y: Int) {
        val method = repository.homeLockMethod()
        val check = HomeTapCheck.active
        val session = check ?: method ?: return
        val tap = gestures.capture(x, y, session)
        if (check?.expired(tap.time) == true || !guard.available(tap.time)) return reset()
        val density = context.resources.displayMetrics.density
        scope.launch(worker) {
            try {
                fun awake() = power?.isInteractive == true && keyguard?.isKeyguardLocked == false && !keyguard.isDeviceLocked
                fun stillActive() = gestures.current(tap) && awake() && HomeTapCheck.active === check &&
                    method == repository.homeLockMethod() && (method == null || method == repository.selectedScreenOffMethod())

                if (!gestures.current(tap)) return@launch
                val home = profile(context)
                val expected = check?.profile ?: repository.verifiedHomeProfile()
                fun workspace() = home != null && expected == home.id && stillActive() && blankWorkspace(home.launcher, x, y)
                val authorized = if (check != null) {
                    method == null
                } else {
                    method != null && DeviceLockUtils.homeLockAuthorized(context, method)
                }
                val result = gestures.accept(tap, density, authorized && workspace())
                if (check != null) {
                    if (stillActive()) check.record(tap.time, result)
                    return@launch
                }
                if (result != HomeWallpaperGestureHandler.Result.DOUBLE || method == null) return@launch
                guard.dispatch(tap.time, { workspace() && profile(context) == home && expected == repository.verifiedHomeProfile() }) {
                    unconfirmed = true
                    val sent = DeviceLockUtils.lockFromHome(context, method, ::stillActive)
                    // One observation, never another command. Sleep can leave the phone unlocked.
                    if (sent) scope.launch {
                        delay(900)
                        unconfirmed = keyguard?.isDeviceSecure != true || !keyguard.isDeviceLocked
                    }
                    sent
                }
            } catch (_: Exception) {
                // A launcher, binder or permission can disappear between calls.
                reset()
            }
        }
    }

    data class Profile(val launcher: String, val id: String)

    companion object {
        private val guard = HomeLockGuard(SystemClock::elapsedRealtime)
        @Volatile var unconfirmed = false
            private set

        // Engine flags and per-destination wallpaper info are both public from Android 14.
        fun profile(context: Context): Profile? = runCatching {
            if (Build.VERSION.SDK_INT < 34) return null
            val info = WallpaperManager.getInstance(context).getWallpaperInfo(WallpaperManager.FLAG_SYSTEM)
            if (info?.component != ComponentName(context, LiveWallpaperService::class.java)) return null
            val pm = context.packageManager
            val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
            val home = pm.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo ?: return null
            if (home.packageName == "android") return null
            val pkg = pm.getPackageInfo(home.packageName, 0)
            Profile(home.packageName, "${Build.FINGERPRINT}/${home.packageName}/${home.name}/${pkg.longVersionCode}/${pkg.lastUpdateTime}")
        }.getOrNull()

        // A visible wallpaper or a launcher package alone is insufficient. Never reuse dock
        // bounds, which are intentionally cached while other screens cover the workspace.
        private fun blankWorkspace(launcher: String, x: Int, y: Int): Boolean {
            val service = ScreenOffAccessibilityService.instance ?: return false
            val windows = service.windows ?: return false
            val window = windows.singleOrNull { it.isActive && it.isFocused } ?: return false
            if (window.type != AccessibilityWindowInfo.TYPE_APPLICATION || window.isInPictureInPictureMode) return false
            val bounds = Rect()
            window.getBoundsInScreen(bounds)
            if (!bounds.contains(x, y)) return false
            for (other in windows) {
                if (other.layer <= window.layer) continue
                other.getBoundsInScreen(bounds)
                if (bounds.contains(x, y) || bounds.height() > service.resources.displayMetrics.heightPixels / 3) return false
            }
            val root = window.root ?: return false
            if (!root.isVisibleToUser || root.packageName?.toString() != launcher) return false
            fun visible(id: String) = root.findAccessibilityNodeInfosByViewId("$launcher:id/$id").filter { it.isVisibleToUser }
            val workspace = visible("workspace").singleOrNull() ?: return false
            workspace.getBoundsInScreen(bounds)
            if (!bounds.contains(x, y) || workspace.childCount == 0) return false
            if (listOf("apps_view", "all_apps", "overview_panel", "recents_view", "folder").any { visible(it).isNotEmpty() }) return false
            // The dock can overlap the workspace while living outside its node tree.
            for (dock in visible("hotseat")) {
                dock.getBoundsInScreen(bounds)
                if (bounds.contains(x, y)) return false
            }
            return emptyAt(workspace, bounds, x, y, 0)
        }

        private fun emptyAt(node: AccessibilityNodeInfo, bounds: Rect, x: Int, y: Int, depth: Int): Boolean {
            if (depth > 6 || node.childCount > 128) return false
            for (i in 0 until node.childCount) {
                val child = node.getChild(i) ?: return false
                if (!child.isVisibleToUser) continue
                child.getBoundsInScreen(bounds)
                if (!bounds.contains(x, y)) continue
                if (child.isClickable || child.isEditable || child.childCount == 0 ||
                    child.className?.contains("Widget") == true || !emptyAt(child, bounds, x, y, depth + 1)
                ) return false
            }
            return true
        }
    }
}
