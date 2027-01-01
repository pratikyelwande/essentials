/*
 * Copyright (c) 2026 sameerasw.com
 * License: MIT License
 */

package com.sameerasw.essentials.services.handlers

import android.app.KeyguardManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import android.os.SystemClock
import android.widget.RemoteViews
import com.sameerasw.essentials.R
import com.sameerasw.essentials.data.repository.SettingsRepository
import com.sameerasw.essentials.domain.HomeTapCheck
import com.sameerasw.essentials.domain.HomeWallpaperGestureHandler
import com.sameerasw.essentials.domain.ScreenOffMethod
import com.sameerasw.essentials.services.ScreenOffWidgetProvider
import com.sameerasw.essentials.utils.DeviceLockUtils
import kotlinx.coroutines.delay

/** One explicitly selected, resizable home widget. Never observes the rest of the screen. */
internal object HomeTapArea {
    const val PINNED = "com.sameerasw.essentials.TAP_AREA_PINNED"
    const val CLICK = "com.sameerasw.essentials.TAP_AREA_CLICK"
    const val TEST = "test"
    const val FIRST = "first"
    const val READY = "ready"
    const val FAILED = "failed"
    const val UNCONFIRMED = "unconfirmed"
    private val gestures = HomeWallpaperGestureHandler(SystemClock::elapsedRealtime)
    private val guard = DeviceLockUtils.homeLockGuard

    fun ids(context: Context): IntArray = AppWidgetManager.getInstance(context)
        .getAppWidgetIds(ComponentName(context, ScreenOffWidgetProvider::class.java))

    private const val PIN_PENDING = "tap_area_pending"

    fun awaitingPin(context: Context, id: Int): Boolean {
        val prefs = context.getSharedPreferences(SettingsRepository.PREFS_NAME, Context.MODE_PRIVATE)
        val previous = prefs.getString(PIN_PENDING, null) ?: return false
        return "|$id|" !in previous && !prefs.contains("screen_off_double_tap_$id")
    }

    fun onPinned(context: Context, id: Int) {
        val repository = SettingsRepository(context)
        val previous = repository.getString(PIN_PENDING, null) ?: return
        if ("|$id|" in previous || id !in ids(context)) return
        repository.remove(PIN_PENDING)
        begin(context, id)
    }

    fun pin(context: Context): Boolean = runCatching {
        val manager = AppWidgetManager.getInstance(context)
        if (!manager.isRequestPinAppWidgetSupported) return false
        // The launcher fills in EXTRA_APPWIDGET_ID. Limit the callback to our private receiver.
        val intent = Intent(context, ScreenOffWidgetProvider::class.java).setAction(PINNED)
        val result = PendingIntent.getBroadcast(
            context, 0, intent, PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_ONE_SHOT or PendingIntent.FLAG_CANCEL_CURRENT,
        )
        SettingsRepository(context).putString(PIN_PENDING, ids(context).joinToString("|", "|", "|"))
        manager.requestPinAppWidget(ComponentName(context, ScreenOffWidgetProvider::class.java), null, result)
    }.getOrDefault(false).also { if (!it) SettingsRepository(context).remove(PIN_PENDING) }

    fun begin(context: Context, id: Int) {
        val repository = SettingsRepository(context)
        val ids = ids(context)
        if (id <= 0 || id !in ids || ids.any { it == repository.tapAreaId() && it != id }) return
        repository.remove(PIN_PENDING)
        HomeTapCheck.active = null
        set(context, id, TEST)
    }

    @Synchronized
    fun set(context: Context, id: Int, state: String?) {
        gestures.reset()
        SettingsRepository(context).saveTapArea(id, state)
        if (id > 0) render(context, id, state)
    }

    fun render(context: Context, id: Int, state: String?) {
        val views = RemoteViews(context.packageName, R.layout.home_tap_area)
        val text = when (state) {
            TEST -> R.string.tap_area_marker
            FIRST -> R.string.tap_area_first
            READY -> R.string.tap_area_checked
            FAILED, UNCONFIRMED -> R.string.tap_area_paused
            else -> null
        }
        views.setTextViewText(R.id.tap_area, text?.let(context::getString).orEmpty())
        views.setInt(R.id.tap_area, "setBackgroundResource", if (text == null) android.R.color.transparent else R.drawable.tap_area_marker)
        val description = when (state) {
            TEST, FIRST -> R.string.tap_area_test
            READY -> R.string.tap_area_success
            FAILED, UNCONFIRMED -> R.string.tap_area_failed
            else -> R.string.home_lock_title
        }
        views.setContentDescription(R.id.tap_area, context.getString(description))
        val intent = Intent(context, ScreenOffWidgetProvider::class.java)
            .setAction(CLICK)
            .addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
        views.setOnClickPendingIntent(
            R.id.tap_area,
            PendingIntent.getBroadcast(context, id, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT),
        )
        AppWidgetManager.getInstance(context).updateAppWidget(id, views)
    }

    private fun awake(context: Context): Boolean {
        val keyguard = context.getSystemService(KeyguardManager::class.java) ?: return false
        return context.getSystemService(PowerManager::class.java)?.isInteractive == true &&
            !keyguard.isKeyguardLocked && !keyguard.isDeviceLocked
    }

    @Synchronized
    fun receive(context: Context, id: Int): (suspend () -> Unit)? {
        val repository = SettingsRepository(context)
        val stored = repository.tapAreaState() ?: return null
        val state = if (stored == FIRST) TEST else stored
        val method = ScreenOffMethod.entries.find { it.name == state }
        if (id <= 0 || id != repository.tapAreaId() || (state != TEST && method == null)) return null
        val orientation = context.resources.configuration.orientation
        val tap = gestures.captureWidget(id, state, orientation)
        val check = HomeTapCheck.active
        val valid = awake(context) && guard.available(tap.time) && check?.expired(tap.time) != false
        val result = gestures.accept(tap, 1f, valid)
        if (result == HomeWallpaperGestureHandler.Result.SINGLE && stored == TEST) {
            // Update the hint only. Do not reset the pending pair or save any tap time.
            repository.saveTapArea(id, FIRST)
            render(context, id, FIRST)
        }
        if (result != HomeWallpaperGestureHandler.Result.DOUBLE) return null
        if (state == TEST) {
            set(context, id, READY)
            return null
        }
        if (method == null) return null
        fun bound() = gestures.sameGeneration(tap) && repository.tapAreaId() == id &&
            repository.tapAreaState() == state && context.resources.configuration.orientation == orientation
        fun current() = awake(context) && HomeTapCheck.active === check &&
            repository.selectedScreenOffMethod() == method && bound() && gestures.current(tap)
        return {
            val sent = guard.dispatch(tap.time, { current() && id in ids(context) }) {
                DeviceLockUtils.lockFromWidget(context, method, ::current)
            }
            if (sent) delay(900)
            val keyguard = context.getSystemService(KeyguardManager::class.java)
            val failure = when {
                !sent -> FAILED
                keyguard?.isDeviceSecure != true || !keyguard.isDeviceLocked -> UNCONFIRMED
                else -> null
            }
            synchronized(this) {
                if (failure != null && bound()) set(context, id, failure)
            }
        }
    }
}
