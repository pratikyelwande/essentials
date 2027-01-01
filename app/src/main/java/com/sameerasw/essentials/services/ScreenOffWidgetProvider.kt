/*
 * Copyright (c) 2026 sameerasw.com
 * License: MIT License
 *
 * Feature Module: Background Services & Receivers
 * File: ScreenOffWidgetProvider.kt
 * Description: Background service component for ScreenOffWidgetProvider.kt.
 */

package com.sameerasw.essentials.services

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import android.os.Vibrator
import android.os.VibratorManager
import android.widget.RemoteViews
import com.sameerasw.essentials.R
import com.sameerasw.essentials.data.repository.SettingsRepository
import com.sameerasw.essentials.domain.HapticFeedbackType
import com.sameerasw.essentials.domain.ScreenOffMethod
import com.sameerasw.essentials.services.handlers.HomeTapArea
import com.sameerasw.essentials.utils.DeviceLockUtils
import com.sameerasw.essentials.utils.performHapticFeedback
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class ScreenOffWidgetProvider : AppWidgetProvider() {
    companion object {
        private const val DOUBLE_TAP_TIMEOUT = 500L // 500ms

        fun updateAppWidget(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetId: Int,
        ) {
            val repository = SettingsRepository(context)
            if (appWidgetId > 0 && appWidgetId == repository.tapAreaId()) {
                HomeTapArea.render(context, appWidgetId, repository.tapAreaState())
                return
            }
            val views = RemoteViews(context.packageName, R.layout.screen_off_widget)
            // A pin request can receive its first update before the success callback.
            // Never give such a widget the legacy single-tap action.
            if (HomeTapArea.awaitingPin(context, appWidgetId)) {
                appWidgetManager.updateAppWidget(appWidgetId, views)
                return
            }

            val intent =
                Intent(context, ScreenOffWidgetProvider::class.java).apply {
                    action = "WIDGET_CLICK"
                    putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
                    data = android.net.Uri.parse("custom://widget/$appWidgetId")
                }
            val pendingIntent =
                PendingIntent.getBroadcast(
                    context,
                    appWidgetId,
                    intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
            views.setOnClickPendingIntent(R.id.widget_container, pendingIntent)

            appWidgetManager.updateAppWidget(appWidgetId, views)
        }
    }

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        for (appWidgetId in appWidgetIds) {
            updateAppWidget(context, appWidgetManager, appWidgetId)
        }
    }

    override fun onDeleted(
        context: Context,
        appWidgetIds: IntArray,
    ) {
        val prefs = context.getSharedPreferences("essentials_prefs", Context.MODE_PRIVATE)
        if (SettingsRepository(context).tapAreaId() in appWidgetIds) HomeTapArea.set(context, 0, null)
        prefs
            .edit()
            .apply {
                for (appWidgetId in appWidgetIds) {
                    remove("screen_off_double_tap_$appWidgetId")
                    remove("screen_off_last_tap_time_$appWidgetId")
                }
            }.apply()
    }

    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        super.onReceive(context, intent)
        val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        if (intent.action == HomeTapArea.PINNED) {
            HomeTapArea.onPinned(context, id)
            return
        }
        if (intent.action == HomeTapArea.CLICK) {
            val work = HomeTapArea.receive(context.applicationContext, id) ?: return
            val pending = goAsync()
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    work()
                } finally {
                    pending?.finish()
                }
            }
            return
        }
        if (intent.action == "WIDGET_CLICK") {
            if (id > 0 && id == SettingsRepository(context).tapAreaId()) return
            val appWidgetId = id
            val prefs = context.getSharedPreferences("essentials_prefs", Context.MODE_PRIVATE)

            val isDoubleTapRequired =
                if (appWidgetId != AppWidgetManager.INVALID_APPWIDGET_ID) {
                    prefs.getBoolean(
                        "screen_off_double_tap_$appWidgetId",
                        prefs.getBoolean("screen_off_double_tap", false),
                    )
                } else {
                    prefs.getBoolean("screen_off_double_tap", false)
                }

            if (isDoubleTapRequired) {
                val lastTapTimeKey =
                    if (appWidgetId != AppWidgetManager.INVALID_APPWIDGET_ID) {
                        "screen_off_last_tap_time_$appWidgetId"
                    } else {
                        "screen_off_last_tap_time"
                    }
                val lastTapTime = prefs.getLong(lastTapTimeKey, 0)
                val currentTime = SystemClock.elapsedRealtime()

                if (currentTime - lastTapTime < DOUBLE_TAP_TIMEOUT) {
                    // Double tap detected
                    prefs.edit().putLong(lastTapTimeKey, 0).apply()
                    triggerScreenOff(context)
                } else {
                    // First tap
                    prefs.edit().putLong(lastTapTimeKey, currentTime).apply()

                    val vibrator =
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            context.getSystemService(VibratorManager::class.java)?.defaultVibrator
                        } else {
                            @Suppress("DEPRECATION")
                            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
                        }
                    if (vibrator != null) {
                        performHapticFeedback(vibrator, HapticFeedbackType.TICK)
                    }
                }
            } else {
                // Double tap not required, trigger immediately
                triggerScreenOff(context)
            }
        }
    }

    private fun triggerScreenOff(context: Context) {
        val prefs = context.getSharedPreferences("essentials_prefs", Context.MODE_PRIVATE)
        val selectedScreenOffMethod =
            try {
                ScreenOffMethod.valueOf(
                    prefs.getString(
                        "screen_off_method",
                        ScreenOffMethod.ACCESSIBILITY.name,
                    ) ?: ScreenOffMethod.ACCESSIBILITY.name,
                )
            } catch (e: IllegalArgumentException) {
                ScreenOffMethod.ACCESSIBILITY
            }

        val hapticFeedbackType =
            try {
                HapticFeedbackType.valueOf(
                    prefs.getString(
                        "haptic_feedback_type",
                        HapticFeedbackType.NONE.name,
                    ) ?: HapticFeedbackType.NONE.name,
                )
            } catch (e: IllegalArgumentException) {
                HapticFeedbackType.NONE
            }

        val vibrator =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                context.getSystemService(VibratorManager::class.java)?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }

        if (vibrator != null) {
            performHapticFeedback(vibrator, hapticFeedbackType)
        }

        DeviceLockUtils.lockDevice(context, selectedScreenOffMethod)
    }
}
