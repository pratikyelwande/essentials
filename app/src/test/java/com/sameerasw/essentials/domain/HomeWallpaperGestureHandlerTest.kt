/*
 * Copyright (c) 2026 sameerasw.com
 * License: MIT License
 */

package com.sameerasw.essentials.domain

import com.sameerasw.essentials.domain.HomeWallpaperGestureHandler.Result
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

class HomeWallpaperGestureHandlerTest {
    private var now = 0L
    private val engine = HomeWallpaperGestureHandler { now }
    private val guard = HomeLockGuard { now }
    private var locks = 0

    private fun tap(time: Long, x: Int = 100, y: Int = 100, density: Float = 1f, eligible: Boolean = true): Result {
        now = time
        return engine.accept(engine.capture(x, y, "test"), density, eligible)
    }

    private fun lock(): Boolean {
        locks++
        return true
    }

    @Test fun nearbyTapsConsumeThePair() {
        assertEquals(Result.SINGLE, tap(0))
        assertEquals(Result.DOUBLE, tap(300, 124, 132))
        assertEquals(Result.SINGLE, tap(440))
    }

    @Test fun slowTapsCanStartANewPair() {
        tap(50)
        assertEquals(Result.SINGLE, tap(351))
        assertEquals(Result.DOUBLE, tap(501))
    }

    @Test fun distanceUsesDpAndBothAxes() {
        tap(0)
        assertEquals(Result.SINGLE, tap(140, 130, 130))
        assertEquals(Result.DOUBLE, tap(280, 100, 100, 2f))
    }

    @Test fun malformedInputOrDuplicateCancelsPair() {
        tap(100)
        assertEquals(Result.REJECTED, tap(110))
        assertEquals(Result.SINGLE, tap(220))
        assertEquals(Result.REJECTED, tap(330, x = -1))
        assertEquals(Result.REJECTED, tap(450, density = Float.NaN))
        assertEquals(Result.SINGLE, tap(510))
        assertEquals(Result.REJECTED, tap(500))
    }

    @Test fun rejectedContextClearsPendingTap() {
        tap(0)
        assertEquals(Result.REJECTED, tap(80, eligible = false))
        assertEquals(Result.SINGLE, tap(160))
    }

    @Test fun lifecycleResetInvalidatesCapturedAndPendingTaps() {
        tap(0)
        now = 90
        val old = engine.capture(100, 100, "test")
        engine.reset()
        assertFalse(engine.current(old))
        assertEquals(Result.SINGLE, tap(100))
        assertEquals(Result.REJECTED, engine.accept(old, 1f, true))
        assertEquals(Result.DOUBLE, tap(200))
    }

    @Test fun trialCannotSeedLiveGestureOrNewEngine() {
        tap(0)
        now = 120
        assertEquals(Result.SINGLE, engine.accept(engine.capture(100, 100, ScreenOffMethod.INPUT), 1f, true))
        val replacement = HomeWallpaperGestureHandler { now }
        assertEquals(Result.SINGLE, replacement.accept(replacement.capture(100, 100, "test"), 1f, true))
    }

    private fun widgetTap(time: Long, id: Int = 7, mode: String = "test", orientation: Int = 1): Result {
        now = time
        return engine.accept(engine.captureWidget(id, mode, orientation), 1f, true)
    }

    @Test fun widgetPairsCannotCrossWidgetModeOrOrientation() {
        val method = ScreenOffMethod.ACCESSIBILITY.name
        assertEquals(Result.SINGLE, widgetTap(0, id = 9))
        assertEquals(Result.SINGLE, widgetTap(100))
        assertEquals(Result.SINGLE, widgetTap(200, mode = method))
        assertEquals(Result.SINGLE, widgetTap(300, mode = method, orientation = 2))
        assertEquals(Result.DOUBLE, widgetTap(400, mode = method, orientation = 2))
    }

    @Test fun widgetOffAndReenableInvalidateQueuedDispatch() {
        val method = ScreenOffMethod.DEVICE_ADMIN.name
        widgetTap(0, mode = method)
        now = 125
        val second = engine.captureWidget(7, method, 1)
        assertEquals(Result.DOUBLE, engine.accept(second, 1f, true))
        engine.reset()
        engine.reset()
        assertFalse(guard.dispatch(now, { engine.current(second) }, ::lock))
        assertFalse(engine.sameGeneration(second))
        assertEquals(0, locks)
        assertEquals(Result.SINGLE, widgetTap(225, mode = method))
    }

    @Test fun widgetAndWallpaperCannotCombineTapsOrBypassSharedCooldown() {
        assertEquals(Result.SINGLE, tap(0))
        assertEquals(Result.SINGLE, widgetTap(100))
        assertEquals(Result.SINGLE, widgetTap(405))
        assertEquals(Result.DOUBLE, widgetTap(525))
        assertTrue(guard.dispatch(now, { true }, ::lock))
        assertEquals(Result.SINGLE, tap(650))
        assertEquals(Result.DOUBLE, tap(800))
        assertFalse(guard.dispatch(now, { true }, ::lock))
        assertEquals(1, locks)
    }

    @Test fun queueDelayRevocationAndOffStatePreventDispatch() {
        val t = engine.capture(1, 1, "test")
        now = 251
        assertEquals(Result.REJECTED, engine.accept(t, 1f, true))
        assertFalse(guard.dispatch(now, { false }, ::lock))
        assertFalse(guard.dispatch(now, { now += 251; true }, ::lock))
        assertFalse(guard.dispatch(now, { throw SecurityException() }, ::lock))
        assertEquals(0, locks)
    }

    @Test fun failedCommandNeverRetriesAndKeepsCooldown() {
        assertFalse(guard.dispatch(0, { true }) { locks++; false })
        now = 699
        assertFalse(guard.dispatch(now, { true }, ::lock))
        now = 700
        assertTrue(guard.dispatch(now, { true }, ::lock))
        assertEquals(2, locks)
    }

    @Test fun visibilityLossDuringVerificationPreventsDispatch() {
        tap(0)
        now = 160
        val second = engine.capture(101, 100, "test")
        assertEquals(Result.DOUBLE, engine.accept(second, 1f, true))
        val sent = guard.dispatch(second.time, {
            engine.reset()
            engine.current(second)
        }, ::lock)
        assertFalse(sent)
        assertEquals(0, locks)
        assertEquals(Result.SINGLE, tap(200))
    }

    @Test fun revokedPermissionAtDispatchDoesNotTriggerFallback() {
        assertFalse(guard.dispatch(now, { true }) { throw SecurityException("revoked") })
        now = 150
        assertFalse(guard.available(now))
        now = 750
        assertTrue(guard.available(now))
        assertEquals(0, locks)
    }

    @Test fun multipleEnginesCannotQueueBehindAnInFlightCommand() {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val other = thread {
            guard.dispatch(0, { true }) {
                entered.countDown()
                release.await(5, TimeUnit.SECONDS)
                lock()
            }
        }
        try {
            assertTrue(entered.await(5, TimeUnit.SECONDS))
            now = 900
            assertFalse(guard.dispatch(now, { true }, ::lock))
        } finally {
            release.countDown()
            other.join()
        }
        assertEquals(1, locks)
    }

    @Test fun launcherRequiresExactlyThreePairsAndFreshEvidence() {
        val trial = HomeTapCheck("home", false, 0)
        repeat(3) {
            assertFalse(trial.passed(now))
            trial.record(now, tap(it * 1000L))
            trial.record(now, tap(it * 1000L + 150))
        }
        assertTrue(trial.passed(now))
        assertFalse(trial.passed(120_001))
        trial.record(4000, Result.SINGLE)
        assertFalse(trial.passed(4001))
        assertEquals(0, locks)
    }

    @Test fun controlPhaseFailsWithEarlyExtraOrMissingInput() {
        val trial = HomeTapCheck("home", true, 0)
        assertFalse(trial.passed(11_000))
        trial.record(11_100, Result.SINGLE)
        trial.record(11_200, Result.DOUBLE)
        assertTrue(trial.passed(12_000))
        trial.record(12_100, Result.SINGLE)
        assertFalse(trial.passed(12_200))
        val early = HomeTapCheck("home", true, 0)
        early.record(50, Result.SINGLE)
        early.record(200, Result.DOUBLE)
        assertFalse(early.passed(15_000))
    }
}
