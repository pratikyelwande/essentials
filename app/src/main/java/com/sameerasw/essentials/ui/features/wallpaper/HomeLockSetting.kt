/*
 * Copyright (c) 2026 sameerasw.com
 * License: MIT License
 */

package com.sameerasw.essentials.ui.composables.wallpaper

import android.content.Intent
import android.os.Build
import android.os.SystemClock
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.sameerasw.essentials.FeatureSettingsActivity
import com.sameerasw.essentials.R
import com.sameerasw.essentials.data.repository.SettingsRepository
import com.sameerasw.essentials.domain.HomeTapCheck
import com.sameerasw.essentials.domain.ScreenOffMethod
import com.sameerasw.essentials.services.handlers.HomeWallpaperLock
import com.sameerasw.essentials.translation.TranslatableText
import com.sameerasw.essentials.ui.modifiers.highlight
import com.sameerasw.essentials.utils.DeviceLockUtils
import com.sameerasw.essentials.utils.LiveWallpaperUtil
import com.sameerasw.essentials.utils.PermissionUtils

@Composable
internal fun HomeLockSetting(repository: SettingsRepository) {
    val context = LocalContext.current
    var revision by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        revision++
        onPauseOrDispose { }
    }
    val profile = remember(revision) { HomeWallpaperLock.profile(context) }
    val method = remember(revision) { repository.selectedScreenOffMethod() }
    val enabled = remember(revision) { repository.homeLockMethod() }
    val authorized = remember(revision) {
        method != null && runCatching { DeviceLockUtils.homeLockAuthorized(context, method) }.getOrDefault(false)
    }
    val check = remember(revision) { HomeTapCheck.active }
    val passed = check != null && check.profile == profile?.id && check.passed(SystemClock.elapsedRealtime())
    val verified = profile != null && repository.verifiedHomeProfile() == profile.id
    val ready = verified && authorized && (enabled == null || enabled == method)
    val title = stringResource(R.string.home_lock_title)

    fun test(controls: Boolean) {
        if (profile == null || enabled != null) return
        repository.verifyHomeProfile(null)
        HomeTapCheck.active = HomeTapCheck(profile.id, controls, SystemClock.elapsedRealtime())
        context.startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME))
    }

    Column(Modifier.highlight("live_wallpaper_double_tap_lock"), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            TranslatableText(R.string.home_lock_title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            Switch(
                checked = enabled != null,
                enabled = enabled != null || ready,
                modifier = Modifier.semantics { contentDescription = title },
                onCheckedChange = { on ->
                    HomeTapCheck.active = null
                    repository.setHomeLockMethod(if (on && ready) method else null)
                    revision++
                },
            )
        }
        val status = when {
            profile == null -> R.string.label_unsupported
            !authorized -> R.string.home_lock_permission
            ready -> R.string.home_lock_ready
            else -> R.string.label_unsupported
        }
        TranslatableText(status, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
        val details = when {
            Build.VERSION.SDK_INT < 34 -> R.string.home_lock_version
            profile == null -> R.string.home_lock_apply
            !authorized -> R.string.home_lock_permissions
            enabled != null && !ready -> R.string.home_lock_changed
            ready -> R.string.home_lock_description
            passed && check.controls -> R.string.home_lock_confirm
            passed -> R.string.home_lock_controls
            check != null -> R.string.home_lock_retry
            else -> R.string.home_lock_check
        }
        TranslatableText(details, style = MaterialTheme.typography.bodyMedium)
        if (profile == null || (check != null && !passed)) {
            TranslatableText(R.string.tap_area_hint, style = MaterialTheme.typography.bodyMedium)
        }
        if (enabled != null && HomeWallpaperLock.unconfirmed) {
            TranslatableText(R.string.home_lock_unconfirmed, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
        }
        if (method == ScreenOffMethod.INPUT) {
            TranslatableText(R.string.home_lock_sleep, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
        }
        if (Build.VERSION.SDK_INT < 34) return@Column
        when {
            profile == null -> TextButton(onClick = { LiveWallpaperUtil.openLiveWallpaperPicker(context) }) {
                Text(stringResource(R.string.btn_apply))
            }
            !authorized || ready -> TextButton(onClick = {
                when {
                    !PermissionUtils.isAccessibilityServiceEnabled(context) -> PermissionUtils.openAccessibilitySettings(context)
                    method == ScreenOffMethod.DEVICE_ADMIN && !authorized -> PermissionUtils.openDeviceAdminSettings(context)
                    else -> context.startActivity(Intent(context, FeatureSettingsActivity::class.java).putExtra("feature", "Screen off widget"))
                }
            }) {
                TranslatableText(if (authorized) R.string.screen_off_method_title else R.string.home_lock_setup)
            }
            enabled == null -> Row {
                TextButton(onClick = {
                    when {
                        passed && (check !== HomeTapCheck.active || !check.passed(SystemClock.elapsedRealtime())) -> revision++
                        passed && check.controls -> {
                            repository.verifyHomeProfile(profile.id)
                            HomeTapCheck.active = null
                            revision++
                        }
                        else -> test(controls = passed)
                    }
                }) {
                    TranslatableText(when {
                        passed && check.controls -> R.string.home_lock_confirm_action
                        passed -> R.string.home_lock_controls_action
                        else -> R.string.home_lock_start
                    })
                }
                if (check != null) TextButton(onClick = {
                    HomeTapCheck.active = null
                    revision++
                }) { TranslatableText(R.string.action_cancel) }
            }
        }
    }
}
