package com.streamvault.app.update

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.streamvault.app.BuildConfig
import com.streamvault.app.R
import com.streamvault.core.ui.interaction.TvButton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first

private enum class Step { Offer, Download, Verify, Permission, Ready, Failed, Dismissed }

@Composable
internal fun UpdateReminder(openingVisible: Boolean) {
    if (BuildConfig.APPLICATION_ID != "com.katito.app" || BuildConfig.APP_UPDATE_CHANNEL != "stable") return
    val model: UpdateReminderViewModel = hiltViewModel()
    val release by model.offer.collectAsStateWithLifecycle(initialValue = null)
    val target = release ?: return
    key(target.versionName, target.downloadSha256) {
        UpdatePrompt(target, model, openingVisible)
    }
}

@Composable
private fun UpdatePrompt(
    release: GitHubReleaseInfo,
    model: UpdateReminderViewModel,
    openingVisible: Boolean,
) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val installer = model.installer
    var step by rememberSaveable {
        mutableStateOf(if (model.shouldContinue(release)) Step.Verify else Step.Offer)
    }
    if (step == Step.Dismissed) return

    fun dismiss() {
        step = Step.Dismissed
        model.snooze(release.versionName)
    }

    // Settings is outside our Activity. Continue only for a click that requested permission.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        if (step == Step.Permission && model.shouldContinue(release)) step = Step.Verify
    }

    // Scoped to this prompt. Back, Later, a new version or leaving the browse screen
    // cancels the handoff without cancelling Android's download.
    LaunchedEffect(step, openingVisible) {
        if (openingVisible) return@LaunchedEffect
        try {
            when (step) {
                Step.Download -> {
                    step = if (prepareReminderUpdate(release, installer)) Step.Verify else Step.Failed
                }
                Step.Verify -> {
                    lifecycle.currentStateFlow.first { it == Lifecycle.State.RESUMED }
                    val result = installer.launchVerifiedUpdate(
                        release.versionName, requireNotNull(release.downloadSha256)
                    ) { lifecycle.currentState == Lifecycle.State.RESUMED && step == Step.Verify }
                    if (step != Step.Verify) return@LaunchedEffect
                    when (result) {
                        UpdateLaunch.Installer -> dismiss()
                        UpdateLaunch.Permission -> {
                            model.waitingForPermission(release)
                            step = Step.Permission
                        }
                        UpdateLaunch.Deferred -> step = Step.Ready
                        UpdateLaunch.Failed -> step = Step.Failed
                    }
                }
                else -> Unit
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            step = Step.Failed
        }
    }

    if (openingVisible) return
    val busy = step == Step.Download || step == Step.Verify
    val body = when (step) {
        Step.Download -> R.string.update_reminder_downloading
        Step.Verify -> R.string.update_reminder_checking
        Step.Permission -> R.string.update_reminder_permission
        Step.Failed -> R.string.update_reminder_error
        Step.Ready -> R.string.update_reminder_ready
        else -> R.string.update_reminder_body
    }
    val action = when (step) {
        Step.Failed -> R.string.update_reminder_retry
        Step.Permission, Step.Ready -> R.string.update_reminder_install
        else -> R.string.update_reminder_now
    }
    Dialog(onDismissRequest = ::dismiss) {
        val focus = remember { FocusRequester() }
        val mint = Color(0xFF90F1D5)
        Column(
            Modifier.widthIn(max = 440.dp).fillMaxWidth()
                .background(Color(0xFF121C29), RoundedCornerShape(22.dp))
                .verticalScroll(rememberScrollState()).padding(26.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                stringResource(R.string.update_reminder_title, release.versionName),
                color = Color.White, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold
            )
            Text(stringResource(body), color = Color(0xFFD1DCE8), style = MaterialTheme.typography.bodyLarge)
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth(), color = mint)
            Spacer(Modifier.height(2.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (!busy) {
                    TvButton(
                        onClick = { step = Step.Download },
                        modifier = Modifier.focusRequester(focus),
                        colors = ButtonDefaults.colors(
                            containerColor = Color(0xFF23423F), contentColor = mint,
                            focusedContainerColor = mint, focusedContentColor = Color(0xFF0A2221)
                        )
                    ) { Text(stringResource(action)) }
                }
                TvButton(
                    onClick = ::dismiss,
                    modifier = if (busy) Modifier.focusRequester(focus) else Modifier
                ) { Text(stringResource(R.string.update_reminder_later)) }
            }
        }
        LaunchedEffect(busy) { focus.requestFocus() }
    }
}
