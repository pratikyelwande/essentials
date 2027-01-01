/*
 * Copyright (c) 2026 sameerasw.com
 * License: MIT License
 */

package com.sameerasw.essentials.ui.composables.wallpaper

import android.content.Intent
import android.content.SharedPreferences
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import com.sameerasw.essentials.domain.ScreenOffMethod
import com.sameerasw.essentials.services.handlers.HomeTapArea
import com.sameerasw.essentials.translation.TranslatableText
import com.sameerasw.essentials.utils.DeviceLockUtils
import com.sameerasw.essentials.utils.PermissionUtils

@Composable
internal fun StaticLockSetting(repository: SettingsRepository) {
    val context = LocalContext.current
    var revision by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        revision++
        onPauseOrDispose { }
    }
    DisposableEffect(repository) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == SettingsRepository.KEY_TAP_AREA || key == SettingsRepository.KEY_SCREEN_OFF_METHOD) revision++
        }
        repository.registerOnSharedPreferenceChangeListener(listener)
        onDispose { repository.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    val ids = remember(revision) { HomeTapArea.ids(context) }
    val id = repository.tapAreaId().takeIf { it in ids }
    val existing = ids.singleOrNull { repository.getBoolean("screen_off_double_tap_$it", false) }
    val state = id?.let { repository.tapAreaState() }
    val enabled = ScreenOffMethod.entries.firstOrNull { it.name == state }
    val method = repository.selectedScreenOffMethod()
    val authorized = remember(method, revision) {
        method != null && runCatching { DeviceLockUtils.widgetLockAuthorized(context, method) }.getOrDefault(false)
    }
    val title = stringResource(R.string.home_lock_title)
    val ready = authorized && (state == HomeTapArea.READY || enabled == method)
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TranslatableText(R.string.home_lock_title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            Switch(
                checked = enabled != null,
                enabled = enabled != null || ready,
                modifier = Modifier.semantics { contentDescription = title },
                onCheckedChange = { on ->
                    if (id != null && id == repository.tapAreaId() && id in HomeTapArea.ids(context)) {
                        if (!on) {
                            HomeTapArea.set(context, id, HomeTapArea.READY)
                        } else if (
                            repository.tapAreaState() == HomeTapArea.READY &&
                            method != null && method == repository.selectedScreenOffMethod() &&
                            runCatching { DeviceLockUtils.widgetLockAuthorized(context, method) }.getOrDefault(false)
                        ) {
                            HomeTapArea.set(context, id, method.name)
                        }
                    }
                    revision++
                },
            )
        }
        val status = when {
            !authorized -> R.string.home_lock_permission
            ready -> R.string.home_lock_ready
            else -> R.string.tap_area_setup
        }
        TranslatableText(status, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
        val details = when {
            id == null -> R.string.tap_area_intro
            state == HomeTapArea.TEST -> R.string.tap_area_test
            state == HomeTapArea.FIRST -> R.string.tap_area_single
            state == HomeTapArea.FAILED -> R.string.tap_area_failed
            state == HomeTapArea.UNCONFIRMED -> R.string.home_lock_unconfirmed
            enabled != null && enabled != method -> R.string.home_lock_changed
            enabled != null -> R.string.tap_area_active
            else -> R.string.tap_area_success
        }
        TranslatableText(details, style = MaterialTheme.typography.bodyMedium)
        if (method == ScreenOffMethod.INPUT) {
            TranslatableText(R.string.home_lock_sleep, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
        }
        if (enabled == null) {
            TextButton(onClick = {
                val target = id ?: existing
                if (target != null) {
                    HomeTapArea.begin(context, target)
                    context.startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME))
                } else if (!HomeTapArea.pin(context)) {
                    Toast.makeText(context, R.string.tap_area_manual, Toast.LENGTH_LONG).show()
                }
            }) {
                TranslatableText(if (id == null && existing == null) R.string.tap_area_add else R.string.tap_area_try)
            }
        }
        TextButton(onClick = {
            when {
                !authorized && method == ScreenOffMethod.ACCESSIBILITY -> PermissionUtils.openAccessibilitySettings(context)
                !authorized && method == ScreenOffMethod.DEVICE_ADMIN -> PermissionUtils.openDeviceAdminSettings(context)
                else -> context.startActivity(Intent(context, FeatureSettingsActivity::class.java).putExtra("feature", "Screen off widget"))
            }
        }) {
            TranslatableText(if (authorized) R.string.screen_off_method_title else R.string.home_lock_setup)
        }
    }
}
