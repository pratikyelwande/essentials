/*
 * Copyright (c) 2026 sameerasw.com
 * License: MIT License
 */

package com.sameerasw.essentials.domain

/** Per input source. Timestamp on receipt, before asynchronous permission checks. */
internal class HomeWallpaperGestureHandler(private val now: () -> Long) {
    data class Tap(val x: Int, val y: Int, val time: Long, val generation: Long, val session: Any)

    private data class WidgetTarget(val id: Int, val mode: String, val orientation: Int)

    // RemoteViews only exposes which widget was clicked. Treat that whole area as one target.
    fun captureWidget(id: Int, mode: String, orientation: Int) =
        capture(0, 0, WidgetTarget(id, mode, orientation))

    private var generation = 0L
    private var first: Tap? = null

    @Synchronized
    fun capture(x: Int, y: Int, session: Any) = Tap(x, y, now(), generation, session)

    @Synchronized
    fun reset() {
        generation++
        first = null
    }

    @Synchronized
    fun sameGeneration(tap: Tap) = generation == tap.generation

    @Synchronized
    fun current(tap: Tap) = sameGeneration(tap) && now() - tap.time in 0L..250L

    enum class Result { REJECTED, SINGLE, DOUBLE }

    @Synchronized
    fun accept(tap: Tap, density: Float, eligible: Boolean): Result {
        if (tap.generation != generation) return Result.REJECTED
        val previous = first
        first = null
        if (!eligible || !current(tap) || tap.x < 0 || tap.y < 0 || !density.isFinite() || density <= 0) {
            return Result.REJECTED
        }
        if (previous != null && tap.session == previous.session) {
            val interval = tap.time - previous.time
            if (interval < 40) return Result.REJECTED // Duplicate callbacks are not a second tap.
            val dx = (tap.x - previous.x) / density
            val dy = (tap.y - previous.y) / density
            if (interval <= 300 && dx * dx + dy * dy <= 40f * 40f) return Result.DOUBLE
        }
        first = tap
        return Result.SINGLE
    }
}

/** One non-queuing guard shared by all engines. Failed commands are never retried. */
internal class HomeLockGuard(private val now: () -> Long) {
    private var busy = false
    private var nextAllowed = 0L

    @Synchronized
    fun available(tapTime: Long) = !busy && tapTime >= nextAllowed

    fun dispatch(tapTime: Long, eligible: () -> Boolean, lock: () -> Boolean): Boolean {
        synchronized(this) {
            if (!available(tapTime)) return false
            busy = true
        }
        return try {
            if (!eligible() || now() - tapTime !in 0L..250L) return false
            synchronized(this) { nextAllowed = now() + 700 }
            lock()
        } catch (_: Exception) {
            false
        } finally {
            synchronized(this) { busy = false }
        }
    }
}

/** A short, explicitly started dry run. It can never issue a lock or enable a preference. */
internal class HomeTapCheck(val profile: String, val controls: Boolean, private val started: Long) {
    private var taps = 0
    private var pairs = 0
    private var invalid = false

    fun expired(time: Long) = time - started !in 0L..120_000L

    @Synchronized
    fun record(time: Long, result: HomeWallpaperGestureHandler.Result) {
        if (result == HomeWallpaperGestureHandler.Result.REJECTED) return
        if (controls && time - started < 10_000) invalid = true
        taps++
        if (result == HomeWallpaperGestureHandler.Result.DOUBLE) pairs++
    }

    @Synchronized
    fun passed(time: Long): Boolean {
        val expected = if (controls) 1 else 3
        return !invalid && !expired(time) && taps == 2 * expected && pairs == expected
    }

    companion object {
        @Volatile var active: HomeTapCheck? = null
    }
}
