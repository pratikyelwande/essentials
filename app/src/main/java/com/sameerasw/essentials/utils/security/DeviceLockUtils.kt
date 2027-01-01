/*
 * Copyright (c) 2026 sameerasw.com
 * License: MIT License
 *
 * Feature Module: Security Utilities
 * File: DeviceLockUtils.kt
 * Description: Utility for locking the device screen programmatically.
 */

package com.sameerasw.essentials.utils

import android.accessibilityservice.AccessibilityService
import android.app.admin.DevicePolicyManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import android.view.KeyEvent
import android.widget.Toast
import com.sameerasw.essentials.R
import com.sameerasw.essentials.data.repository.SettingsRepository
import com.sameerasw.essentials.domain.HomeLockGuard
import com.sameerasw.essentials.domain.ScreenOffMethod
import com.sameerasw.essentials.services.tiles.ScreenOffAccessibilityService

object DeviceLockUtils {
    internal val homeLockGuard = HomeLockGuard(SystemClock::elapsedRealtime)

    private fun accessibilityReady(context: Context) =
        PermissionUtils.isAccessibilityServiceEnabled(context) && ScreenOffAccessibilityService.instance != null

    // A launcher widget has an explicit click target. Only the wallpaper engine
    // needs Accessibility to verify the workspace for non-accessibility methods.
    internal fun widgetLockAuthorized(context: Context, method: ScreenOffMethod): Boolean =
        when (method) {
            ScreenOffMethod.ACCESSIBILITY ->
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && accessibilityReady(context)
            ScreenOffMethod.DEVICE_ADMIN -> PermissionUtils.isDeviceAdminActive(context)
            ScreenOffMethod.INPUT ->
                ShellUtils.resolveMode(context) == PrivilegedMode.SHIZUKU &&
                    ShizukuUtils.isShizukuAvailable() && ShizukuUtils.hasPermission()
        }

    internal fun homeLockAuthorized(context: Context, method: ScreenOffMethod): Boolean =
        (method == ScreenOffMethod.ACCESSIBILITY || accessibilityReady(context)) && widgetLockAuthorized(context, method)

    internal fun lockFromHome(context: Context, method: ScreenOffMethod, stillActive: () -> Boolean): Boolean {
        if (method != ScreenOffMethod.ACCESSIBILITY && !accessibilityReady(context)) return false
        return lockFromWidget(context, method, stillActive)
    }

    /** No service startup, privilege requests, fallback or POWER toggle. */
    internal fun lockFromWidget(context: Context, method: ScreenOffMethod, stillActive: () -> Boolean): Boolean {
        if (!widgetLockAuthorized(context, method)) return false
        return when (method) {
            ScreenOffMethod.INPUT -> ShellUtils.sleepWithShizuku(context, stillActive)
            ScreenOffMethod.ACCESSIBILITY -> {
                val service = ScreenOffAccessibilityService.instance ?: return false
                stillActive() && performAccessibilityLock(service)
            }
            ScreenOffMethod.DEVICE_ADMIN -> {
                val policy = context.getSystemService(DevicePolicyManager::class.java) ?: return false
                if (!stillActive()) return false
                policy.lockNow()
                true
            }
        }
    }

    fun performLockdownTileAction(
        context: Context,
        isLongPress: Boolean,
    ): Boolean {
        val isLockdownEnabled =
            SettingsRepository(context).getBoolean(SettingsRepository.KEY_LOCKDOWN_MODE, false)
        val prefs = context.getSharedPreferences("essentials_prefs", Context.MODE_PRIVATE)

        val selectedScreenOffMethod =
            try {
                ScreenOffMethod.valueOf(
                    prefs.getString("screen_off_method", ScreenOffMethod.ACCESSIBILITY.name)
                        ?: ScreenOffMethod.ACCESSIBILITY.name,
                )
            } catch (e: Exception) {
                ScreenOffMethod.ACCESSIBILITY
            }

        val methodToExecute =
            if (!isLongPress) {
                if (isLockdownEnabled) ScreenOffMethod.DEVICE_ADMIN else selectedScreenOffMethod
            } else {
                if (isLockdownEnabled) selectedScreenOffMethod else ScreenOffMethod.DEVICE_ADMIN
            }

        return lockDevice(context, methodToExecute)
    }

    fun lockDevice(
        context: Context,
        method: ScreenOffMethod,
    ): Boolean {
        return when (method) {
            ScreenOffMethod.ACCESSIBILITY -> {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
                    Toast
                        .makeText(
                            context,
                            context.getString(R.string.msg_feature_not_supported),
                            Toast.LENGTH_SHORT,
                        ).show()
                    return false
                }
                if (!PermissionUtils.isAccessibilityServiceEnabled(context)) {
                    Toast
                        .makeText(
                            context,
                            context.getString(R.string.msg_missing_accessibility_permission),
                            Toast.LENGTH_SHORT,
                        ).show()
                    return false
                }
                if (ScreenOffAccessibilityService.instance != null) {
                    performAccessibilityLock(ScreenOffAccessibilityService.instance!!)
                } else {
                    val serviceIntent =
                        Intent(context, ScreenOffAccessibilityService::class.java).apply {
                            action = "LOCK_SCREEN"
                        }
                    context.startService(serviceIntent)
                }
                true
            }

            ScreenOffMethod.DEVICE_ADMIN -> {
                if (!PermissionUtils.isDeviceAdminActive(context)) {
                    Toast
                        .makeText(
                            context,
                            context.getString(R.string.msg_device_admin_required_lockdown),
                            Toast.LENGTH_SHORT,
                        ).show()
                    return false
                }
                val dpm =
                    context.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
                dpm.lockNow()
                true
            }

            ScreenOffMethod.INPUT -> {
                if (!ShellUtils.hasPermission(context)) {
                    Toast
                        .makeText(
                            context,
                            context.getString(R.string.msg_shizuku_root_required_lock),
                            Toast.LENGTH_SHORT,
                        ).show()
                    return false
                }
                ShellUtils.runCommand(
                    context,
                    "input keyevent ${KeyEvent.KEYCODE_POWER}",
                    featureName = context.getString(R.string.diy_action_screen_off),
                )
                true
            }
        }
    }

    fun performAccessibilityLock(service: AccessibilityService): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN)
        } else {
            false
        }
}
