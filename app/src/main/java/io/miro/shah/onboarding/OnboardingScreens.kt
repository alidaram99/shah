package io.miro.shah.onboarding

import android.app.Activity
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.miro.shah.R
import io.miro.shah.core.data.db.ImportIssueEntity
import io.miro.shah.core.designsystem.ShahLayout
import io.miro.shah.core.designsystem.ShahShape
import io.miro.shah.core.designsystem.ShahSpace
import io.miro.shah.core.designsystem.ShahTheme
import io.miro.shah.core.designsystem.components.BannerKind
import io.miro.shah.core.designsystem.components.ButtonSize
import io.miro.shah.core.designsystem.components.ButtonVariant
import io.miro.shah.core.designsystem.components.InlineBanner
import io.miro.shah.core.designsystem.components.NadeemAvatar
import io.miro.shah.core.designsystem.components.NadeemState
import io.miro.shah.core.designsystem.components.ProgressRing
import io.miro.shah.core.designsystem.components.RingSize
import io.miro.shah.core.designsystem.components.ShahButton
import io.miro.shah.core.designsystem.components.ShahCard
import io.miro.shah.core.designsystem.components.ShahIconButton
import io.miro.shah.core.designsystem.components.ShahModalBottomSheet
import io.miro.shah.core.designsystem.components.ShahSheetContent
import io.miro.shah.core.designsystem.components.ShahSwitchRow
import io.miro.shah.core.designsystem.components.ShahTextField
import io.miro.shah.core.designsystem.components.StepDots
import io.miro.shah.core.designsystem.icons.ShahIcons
import io.miro.shah.core.designsystem.ltrIsolate
import io.miro.shah.settings.AppLanguage
import io.miro.shah.ui.common.BrandMark
import io.miro.shah.ui.common.InitialAvatar
import io.miro.shah.ui.common.OptionCard
import io.miro.shah.ui.common.PageColumn
import io.miro.shah.ui.common.ResultLine
import io.miro.shah.ui.common.Wordmark
import io.miro.shah.core.designsystem.R as DsR

/**
 * O1–O3. [onDone] is called when the user leaves (finished, skipped, or "Continue to Today" while an import runs).
 * In Settings mode (pushed O2/O3) back from the first step also calls [onDone].
 */
@Composable
fun OnboardingHost(vm: OnboardingViewModel, onDone: () -> Unit) {
    val machine = vm.machine
    val state by machine.state.collectAsStateWithLifecycle()
    val activity = LocalContext.current as? Activity
    LaunchedEffect(state.completed) { if (state.completed) onDone() }
    // Settings › Chess.com username: once linked, go back (sync lives in Settings).
    LaunchedEffect(state.step) {
        if (vm.mode == OnboardingMode.LINK_ACCOUNT && state.step == OnboardingStep.IMPORT) onDone()
    }
    val pushed = vm.mode != OnboardingMode.FIRST_RUN
    val atPushedStart = (vm.mode == OnboardingMode.LINK_ACCOUNT && state.step == OnboardingStep.USERNAME) ||
        (vm.mode == OnboardingMode.IMPORT && state.step == OnboardingStep.IMPORT && state.phase == ImportPhase.Choose)
    val goBack: () -> Unit = {
        when {
            state.running -> machine.finish() // "You can leave this screen; it keeps going."
            pushed && atPushedStart -> onDone()
            !machine.back() -> activity?.finish()
        }
    }
    BackHandler(onBack = goBack)

    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Box(Modifier.fillMaxSize().background(ShahTheme.colors.bg)) {
        AnimatedContent(
            targetState = state.step,
            transitionSpec = {
                val forward = targetState.ordinal > initialState.ordinal
                val sign = (if (forward) 1 else -1) * (if (rtl) -1 else 1)
                (slideInHorizontally(tween(260)) { w -> sign * w / 4 } + fadeIn(tween(220))) togetherWith
                    (slideOutHorizontally(tween(220)) { w -> -sign * w / 4 } + fadeOut(tween(150)))
            },
            label = "onboardingStep",
        ) { step ->
            when (step) {
                OnboardingStep.WELCOME -> WelcomeStep(state, { language ->
                    if (language != state.language) {
                        machine.selectLanguage(language)
                        if (android.os.Build.VERSION.SDK_INT < 33) activity?.recreate()
                    }
                }, machine::startFromWelcome)
                OnboardingStep.USERNAME -> UsernameStep(
                    state, machine,
                    onBack = goBack,
                    showSkip = vm.mode == OnboardingMode.FIRST_RUN,
                )
                OnboardingStep.IMPORT -> ImportStep(state, machine, vm, onBack = goBack, showStepDots = vm.mode == OnboardingMode.FIRST_RUN)
            }
        }
    }
}

// ------------------------------------------------------------------------------------------------------------
// O1 Welcome and language
// ------------------------------------------------------------------------------------------------------------

@Composable
private fun WelcomeStep(state: OnboardingState, onLanguage: (AppLanguage) -> Unit, onStart: () -> Unit) {
    val c = ShahTheme.colors
    val current = if (state.language == AppLanguage.SYSTEM) {
        if (LocalConfiguration.current.locales[0].language == "ar") AppLanguage.ARABIC else AppLanguage.ENGLISH
    } else state.language
    Column(
        Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState())
            .padding(horizontal = ShahSpace.xxl),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(ShahSpace.lg))
        LabelledSteps(0)
        Spacer(Modifier.height(ShahSpace.x4))
        BrandMark(96.dp, description = stringResource(R.string.app_name))
        Spacer(Modifier.height(ShahSpace.lg))
        Wordmark(stringResource(R.string.app_name))
        Spacer(Modifier.height(ShahSpace.md))
        Text(stringResource(R.string.onb_welcome_headline), style = ShahTheme.type.headline, color = c.textPrimary, textAlign = TextAlign.Center,
            modifier = Modifier.semantics { heading() })
        Spacer(Modifier.height(ShahSpace.xs))
        Text(stringResource(R.string.onb_welcome_headline_other), style = ShahTheme.type.bodySmall, color = c.textSecondary, textAlign = TextAlign.Center)
        Spacer(Modifier.height(ShahSpace.x4))
        Text(stringResource(R.string.onb_choose_language), style = ShahTheme.type.labelSmall, color = c.textSecondary)
        Spacer(Modifier.height(ShahSpace.sm))
        Row(Modifier.widthIn(max = 420.dp).fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(ShahSpace.md)) {
            LanguageCard(stringResource(R.string.onb_name_ar), current == AppLanguage.ARABIC, Modifier.weight(1f)) { onLanguage(AppLanguage.ARABIC) }
            LanguageCard(stringResource(R.string.onb_name_en), current == AppLanguage.ENGLISH, Modifier.weight(1f)) { onLanguage(AppLanguage.ENGLISH) }
        }
        Spacer(Modifier.weight(1f).heightIn(min = ShahSpace.x4))
        ShahButton(stringResource(R.string.onb_start), onStart, size = ButtonSize.Large, fullWidth = true, modifier = Modifier.widthIn(max = 420.dp))
        Spacer(Modifier.height(ShahSpace.md))
        Text(stringResource(R.string.onb_welcome_footnote), style = ShahTheme.type.caption, color = c.textSecondary, textAlign = TextAlign.Center)
        Spacer(Modifier.height(ShahSpace.lg))
    }
}

@Composable
private fun LanguageCard(label: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val c = ShahTheme.colors
    Column(
        modifier
            .height(96.dp)
            .background(if (selected) c.primaryContainer else c.surface, ShahShape.card)
            .border(if (selected) 2.dp else 1.dp, if (selected) c.primary else c.outline, ShahShape.card)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(ShahSpace.md),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(label, style = ShahTheme.type.title, color = if (selected) c.onPrimaryContainer else c.textPrimary)
        Spacer(Modifier.height(ShahSpace.sm))
        Box(
            Modifier.size(20.dp).border(2.dp, if (selected) c.primary else c.outlineStrong, androidx.compose.foundation.shape.CircleShape),
            contentAlignment = Alignment.Center,
        ) { if (selected) Box(Modifier.size(10.dp).background(c.primary, androidx.compose.foundation.shape.CircleShape)) }
    }
}

// ------------------------------------------------------------------------------------------------------------
// Shared top bar: back · step dots · Skip
// ------------------------------------------------------------------------------------------------------------

@Composable
private fun OnboardingTopBar(stepIndex: Int?, onBack: (() -> Unit)?, skipLabel: String?, onSkip: (() -> Unit)?) {
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().statusBarsPadding().height(ShahLayout.topBarHeight).padding(horizontal = ShahSpace.xs),
            verticalAlignment = Alignment.CenterVertically) {
            if (onBack != null) ShahIconButton(ShahIcons.Back, stringResource(DsR.string.action_back), onBack)
            else Spacer(Modifier.width(ShahSpace.md))
            Spacer(Modifier.weight(1f))
            if (skipLabel != null && onSkip != null) ShahButton(skipLabel, onSkip, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
        }
        if (stepIndex != null) LabelledSteps(stepIndex, Modifier.padding(horizontal = ShahLayout.screenPadding))
    }
}

/** First open (design `onboard`): Language · Your account · First game, as three bars (done = success, current = primary). */
@Composable
private fun LabelledSteps(current: Int, modifier: Modifier = Modifier) {
    val c = ShahTheme.colors
    val labels = listOf(R.string.onb_step_language, R.string.onb_step_account, R.string.onb_step_game)
    Row(modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, horizontalArrangement = Arrangement.spacedBy(ShahSpace.sm)) {
        labels.forEachIndexed { i, label ->
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.fillMaxWidth().height(4.dp).background(
                    when { i < current -> c.success; i == current -> c.primary; else -> c.outline }, ShahShape.chip))
                Spacer(Modifier.height(ShahSpace.xs))
                Text(stringResource(label), style = ShahTheme.type.caption,
                    color = if (i == current) c.textPrimary else c.textSecondary, maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            }
        }
    }
}

// ------------------------------------------------------------------------------------------------------------
// O2 Chess.com username
// ------------------------------------------------------------------------------------------------------------

@Composable
private fun UsernameStep(state: OnboardingState, machine: OnboardingMachine, onBack: () -> Unit, showSkip: Boolean) {
    val c = ShahTheme.colors
    val status = state.usernameStatus
    val firstRun = showSkip
    val found = status as? UsernameStatus.Found
    Column(Modifier.fillMaxSize().imePadding()) {
        OnboardingTopBar(if (firstRun) 1 else null, onBack, null, null)
        PageColumn(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            Spacer(Modifier.height(ShahSpace.lg))
            if (firstRun) {
                // Nadeem introduces himself (design `onboard`).
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    NadeemAvatar(size = 88.dp, contentDescription = null)
                    Spacer(Modifier.height(ShahSpace.md))
                    Text(stringResource(R.string.onb_nadeem_title), style = ShahTheme.type.headline, color = c.textPrimary,
                        textAlign = TextAlign.Center, modifier = Modifier.semantics { heading() })
                    Spacer(Modifier.height(ShahSpace.sm))
                    Text(stringResource(R.string.onb_nadeem_body), style = ShahTheme.type.body, color = c.textSecondary, textAlign = TextAlign.Center)
                }
            } else {
                Text(stringResource(R.string.onb_username_title), style = ShahTheme.type.headline, color = c.textPrimary, modifier = Modifier.semantics { heading() })
                Spacer(Modifier.height(ShahSpace.sm))
                Text(stringResource(R.string.onb_username_body), style = ShahTheme.type.body, color = c.textSecondary)
            }
            Spacer(Modifier.height(ShahSpace.xxl))
            val error = when (status) {
                UsernameStatus.NotFound -> stringResource(R.string.onb_username_not_found)
                UsernameStatus.Invalid -> stringResource(R.string.onb_username_invalid)
                else -> null
            }
            ShahTextField(
                value = state.usernameInput,
                onValueChange = machine::onUsernameChange,
                label = stringResource(R.string.onb_username_label),
                placeholder = stringResource(R.string.onb_username_placeholder),
                error = error,
                ltr = true,
                enabled = !(firstRun && found != null),
                onImeAction = { if (state.canContinueUsername || status is UsernameStatus.Unreachable) machine.submitUsername() },
            )
            Spacer(Modifier.height(ShahSpace.md))
            when (status) {
                is UsernameStatus.Checking -> if (status.slow) {
                    Text(stringResource(R.string.onb_username_checking), style = ShahTheme.type.bodySmall, color = c.textSecondary)
                }
                is UsernameStatus.Found -> FoundCard(status, ask = firstRun)
                is UsernameStatus.Unreachable -> InlineBanner(stringResource(R.string.onb_username_unreachable), kind = BannerKind.Warning)
                else -> Unit
            }
            Spacer(Modifier.height(ShahSpace.lg))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(ShahIcons.Info, null, tint = c.textSecondary, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(ShahSpace.xs))
                Text(stringResource(R.string.onb_username_privacy), style = ShahTheme.type.caption, color = c.textSecondary)
            }
        }
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(ShahLayout.screenPadding), verticalArrangement = Arrangement.spacedBy(ShahSpace.xs)) {
            if (firstRun && found != null) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(ShahSpace.md)) {
                    ShahButton(stringResource(R.string.onb_found_no), machine::rejectIdentity, variant = ButtonVariant.Secondary, size = ButtonSize.Large, fullWidth = true, modifier = Modifier.weight(0.8f))
                    ShahButton(stringResource(R.string.onb_found_yes), machine::confirmIdentity, size = ButtonSize.Large, fullWidth = true, modifier = Modifier.weight(1.2f))
                }
            } else {
                ShahButton(
                    stringResource(R.string.onb_continue), machine::submitUsername,
                    size = ButtonSize.Large, fullWidth = true,
                    enabled = state.canContinueUsername || status is UsernameStatus.Unreachable,
                    loading = status is UsernameStatus.Checking,
                )
                if (firstRun) ShahButton(stringResource(R.string.onb_browse), machine::skipUsername, variant = ButtonVariant.Ghost, fullWidth = true)
            }
        }
    }
}

/** The account found by name. At first open it asks «Is this you?» (rating, games, country); the answer is the two buttons below. */
@Composable
private fun FoundCard(found: UsernameStatus.Found, ask: Boolean) {
    val c = ShahTheme.colors
    ShahCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            InitialAvatar(found.username, size = if (ask) 52.dp else 40.dp)
            Spacer(Modifier.width(ShahSpace.md))
            Column(Modifier.weight(1f)) {
                if (ask) Text(stringResource(R.string.onb_found_question), style = ShahTheme.type.titleSmall, color = c.textPrimary,
                    modifier = Modifier.semantics { heading() })
                Text(ltrIsolate(found.username), style = if (ask) ShahTheme.type.body else ShahTheme.type.titleSmall, color = c.textPrimary)
                val kind = found.kind
                val parts = listOfNotNull(
                    if (found.rating != null && kind != null) stringResource(R.string.onb_found_rating, stringResource(kind.label()), found.rating) else null,
                    if (ask) found.games?.let { stringResource(R.string.onb_found_games, it) } else null,
                    if (ask) found.country?.let { ltrIsolate(it) } else null,
                )
                Text(if (parts.isEmpty()) stringResource(R.string.onb_found_no_rating) else parts.joinToString(" · "),
                    style = ShahTheme.type.bodySmall, color = c.textSecondary)
            }
            if (!ask) Icon(ShahIcons.CheckCircle, stringResource(R.string.onb_found_a11y), tint = c.success, modifier = Modifier.size(24.dp))
        }
    }
}

private fun RatingKind.label(): Int = when (this) {
    RatingKind.RAPID -> R.string.onb_rapid
    RatingKind.BLITZ -> R.string.onb_blitz
    RatingKind.BULLET -> R.string.onb_bullet
    RatingKind.DAILY -> R.string.onb_daily
}

// ------------------------------------------------------------------------------------------------------------
// O3 Import
// ------------------------------------------------------------------------------------------------------------

@Composable
private fun ImportStep(state: OnboardingState, machine: OnboardingMachine, vm: OnboardingViewModel, onBack: () -> Unit, showStepDots: Boolean) {
    val phase = state.phase
    Column(Modifier.fillMaxSize()) {
        OnboardingTopBar(
            if (showStepDots) 2 else null,
            onBack.takeIf { !state.running && phase !is ImportPhase.Finished },
            if (showStepDots && phase == ImportPhase.Choose) stringResource(R.string.onb_skip) else null,
            machine::finish,
        )
        when (phase) {
            ImportPhase.Choose -> ImportChoose(state, machine)
            is ImportPhase.ReadingFile, is ImportPhase.Syncing -> ImportProgress(phase, machine::finish, showStepDots)
            is ImportPhase.Finished -> ImportResult(phase, vm, machine::finish, firstRun = showStepDots)
        }
    }
}

@Composable
private fun ColumnScope.ImportChoose(state: OnboardingState, machine: OnboardingMachine) {
    val c = ShahTheme.colors
    val context = LocalContext.current
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) machine.fileChosen(uri.toString(), displayName(context, uri))
    }
    PageColumn(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
        Spacer(Modifier.height(ShahSpace.lg))
        Text(stringResource(R.string.onb_import_title), style = ShahTheme.type.headline, color = c.textPrimary, modifier = Modifier.semantics { heading() })
        Spacer(Modifier.height(ShahSpace.sm))
        Text(stringResource(R.string.onb_import_body), style = ShahTheme.type.body, color = c.textSecondary)
        Spacer(Modifier.height(ShahSpace.xl))
        state.fileError?.let { err ->
            InlineBanner(fileErrorText(err), kind = BannerKind.Error)
            Spacer(Modifier.height(ShahSpace.md))
        }
        // Source 1: the chesskey export (FORMAT v1 bundle) through the system file picker.
        val file = state.file
        OptionCard(
            title = stringResource(R.string.onb_source_file_title),
            subtitle = file?.let { ltrIsolate(it.name ?: stringResource(R.string.onb_source_file_picked)) } ?: stringResource(R.string.onb_source_file_sub),
            selected = file != null,
            onClick = { picker.launch(arrayOf("*/*")) },
            icon = ShahIcons.BookOpen,
            showRadio = false,
            trailing = {
                if (file != null) ShahButton(stringResource(R.string.onb_change), { picker.launch(arrayOf("*/*")) }, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
                else Icon(ShahIcons.ChevronEnd, null, tint = c.textSecondary)
            },
        )
        Spacer(Modifier.height(ShahSpace.md))
        // Source 2: the first Chess.com sync (needs a username from O2).
        val user = state.linkedUsername
        OptionCard(
            title = stringResource(R.string.onb_source_chesscom_title),
            subtitle = if (user != null) stringResource(R.string.onb_source_chesscom_sub, ltrIsolate(user)) else stringResource(R.string.onb_source_chesscom_none),
            selected = user != null && state.syncSelected,
            onClick = { machine.setSync(!state.syncSelected) },
            icon = ShahIcons.Refresh,
            enabled = user != null,
            showRadio = false,
            trailing = { if (user != null) androidx.compose.material3.Checkbox(checked = state.syncSelected, onCheckedChange = null,
                colors = androidx.compose.material3.CheckboxDefaults.colors(checkedColor = c.primary, uncheckedColor = c.outlineStrong, checkmarkColor = c.onPrimary)) },
        )
        Spacer(Modifier.height(ShahSpace.lg))
        ShahCard(Modifier.fillMaxWidth(), contentPadding = ShahSpace.none) {
            ShahSwitchRow(
                stringResource(R.string.onb_background_title),
                state.backgroundAnalysis,
                machine::setBackgroundAnalysis,
                summary = stringResource(R.string.onb_background_sub),
                leadingIcon = ShahIcons.Engine,
            )
        }
        Spacer(Modifier.height(ShahSpace.md))
        Text(stringResource(R.string.onb_import_reassure), style = ShahTheme.type.caption, color = c.textSecondary)
        Spacer(Modifier.height(ShahSpace.lg))
    }
    Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = ShahLayout.screenPadding, vertical = ShahSpace.md),
        verticalArrangement = Arrangement.spacedBy(ShahSpace.xs)) {
        ShahButton(stringResource(R.string.onb_import_action), machine::startImport, size = ButtonSize.Large, fullWidth = true, enabled = state.canImport)
        ShahButton(stringResource(R.string.onb_skip_analyse_here), machine::finish, variant = ButtonVariant.Ghost, fullWidth = true)
    }
}

@Composable
private fun fileErrorText(err: FileOutcome): String = when (err.status) {
    FileOutcome.Status.NOT_A_BUNDLE -> stringResource(R.string.onb_import_error_not_bundle)
    FileOutcome.Status.UNSUPPORTED_VERSION -> stringResource(R.string.onb_import_error_version, err.formatVersion?.toString() ?: "?")
    FileOutcome.Status.INCONSISTENT -> stringResource(R.string.onb_import_error_inconsistent)
    else -> stringResource(R.string.onb_import_error_generic)
}

@Composable
private fun ColumnScope.ImportProgress(phase: ImportPhase, onLeave: () -> Unit, firstRun: Boolean) {
    val c = ShahTheme.colors
    Column(Modifier.weight(1f).fillMaxWidth().padding(horizontal = ShahSpace.xxl), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center) {
        when (phase) {
            is ImportPhase.ReadingFile -> {
                val total = phase.total
                if (total != null && total > 0) ProgressRing(phase.done, total, size = RingSize.Header)
                else Box(Modifier.size(120.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(Modifier.size(96.dp), color = c.primary, trackColor = c.surfaceSunken, strokeWidth = 8.dp)
                }
                Spacer(Modifier.height(ShahSpace.xxl))
                Text(stringResource(R.string.onb_importing), style = ShahTheme.type.title, color = c.textPrimary, textAlign = TextAlign.Center)
                if (total == null && phase.done > 0) {
                    Spacer(Modifier.height(ShahSpace.xs))
                    Text(pluralStringResource(R.plurals.onb_games_read, phase.done, phase.done), style = ShahTheme.type.bodySmall, color = c.textSecondary)
                }
            }
            is ImportPhase.Syncing -> {
                Box(Modifier.size(120.dp), contentAlignment = Alignment.Center) {
                    if (firstRun) NadeemAvatar(size = 88.dp, state = NadeemState.Talking, contentDescription = null) else BrandMark(56.dp)
                }
                Spacer(Modifier.height(ShahSpace.lg))
                Text(stringResource(R.string.onb_syncing), style = ShahTheme.type.title, color = c.textPrimary, textAlign = TextAlign.Center)
                Spacer(Modifier.height(ShahSpace.md))
                if (phase.monthsTotal > 0) {
                    LinearProgressIndicator(
                        progress = { phase.monthsDone.toFloat() / phase.monthsTotal },
                        modifier = Modifier.fillMaxWidth().height(6.dp),
                        color = c.primary, trackColor = c.surfaceSunken, drawStopIndicator = {},
                    )
                    Spacer(Modifier.height(ShahSpace.sm))
                    Text(stringResource(R.string.onb_sync_progress, phase.monthsDone, phase.monthsTotal), style = ShahTheme.type.bodySmall, color = c.textSecondary)
                } else {
                    LinearProgressIndicator(Modifier.fillMaxWidth().height(6.dp), color = c.primary, trackColor = c.surfaceSunken)
                }
                if (phase.newGames > 0) {
                    Spacer(Modifier.height(ShahSpace.xs))
                    Text(pluralStringResource(R.plurals.onb_new_games, phase.newGames, phase.newGames), style = ShahTheme.type.bodySmall, color = c.textSecondary)
                }
            }
            else -> Unit
        }
        Spacer(Modifier.height(ShahSpace.md))
        Text(stringResource(R.string.onb_keeps_going), style = ShahTheme.type.bodySmall, color = c.textSecondary, textAlign = TextAlign.Center)
    }
    Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = ShahLayout.screenPadding, vertical = ShahSpace.md)) {
        ShahButton(stringResource(if (firstRun) R.string.onb_continue_today else R.string.onb_continue_back), onLeave,
            variant = ButtonVariant.Secondary, size = ButtonSize.Large, fullWidth = true)
    }
}

@Composable
private fun ColumnScope.ImportResult(phase: ImportPhase.Finished, vm: OnboardingViewModel, onDone: () -> Unit, firstRun: Boolean) {
    val c = ShahTheme.colors
    var detailsFor by remember { mutableStateOf<Long?>(null) }
    val file = phase.file
    val sync = phase.sync
    val nothing = (file?.gamesInShah ?: 0) == 0 && (sync?.newGames ?: 0) + (sync?.updatedGames ?: 0) == 0
    PageColumn(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
        Spacer(Modifier.height(ShahSpace.lg))
        Text(stringResource(if (nothing) R.string.onb_result_title_empty else R.string.onb_result_title), style = ShahTheme.type.headline,
            color = c.textPrimary, modifier = Modifier.semantics { heading() })
        Spacer(Modifier.height(ShahSpace.lg))
        if (file != null) {
            ShahCard(Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.onb_result_from_chesskey), style = ShahTheme.type.labelSmall, color = c.textSecondary)
                Spacer(Modifier.height(ShahSpace.sm))
                ResultLine(ShahIcons.CheckCircle, pluralStringResource(R.plurals.onb_result_imported, file.imported, file.imported), c.success, strong = true)
                if (file.updated > 0) ResultLine(ShahIcons.Refresh, pluralStringResource(R.plurals.onb_result_updated, file.updated, file.updated), c.textSecondary)
                if (file.skipped > 0) ResultLine(ShahIcons.Check, pluralStringResource(R.plurals.onb_result_skipped, file.skipped, file.skipped), c.textSecondary)
                ResultLine(ShahIcons.KeyMoment, pluralStringResource(R.plurals.onb_result_with_analysis, file.withAnalysis, file.withAnalysis), c.primary)
                if (file.pendingPgn > 0) ResultLine(ShahIcons.Info, pluralStringResource(R.plurals.onb_result_pending_pgn, file.pendingPgn, file.pendingPgn), c.textSecondary)
                if (file.rejectedAnalyses > 0) ResultLine(ShahIcons.Warning, pluralStringResource(R.plurals.onb_result_rejected, file.rejectedAnalyses, file.rejectedAnalyses), c.warning)
                if (file.failed > 0) {
                    ResultLine(ShahIcons.Warning, pluralStringResource(R.plurals.onb_result_failed, file.failed, file.failed), c.warning, action = {
                        if (file.batchId != null) ShahButton(stringResource(DsR.string.action_details), { detailsFor = file.batchId }, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
                    })
                }
            }
            Spacer(Modifier.height(ShahSpace.md))
        }
        if (sync != null) {
            ShahCard(Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.onb_result_from_chesscom), style = ShahTheme.type.labelSmall, color = c.textSecondary)
                Spacer(Modifier.height(ShahSpace.sm))
                when (sync.status) {
                    SyncOutcome.Status.OK -> {
                        ResultLine(ShahIcons.CheckCircle, pluralStringResource(R.plurals.onb_result_new_games, sync.newGames, sync.newGames), c.success, strong = true)
                        if (sync.joinedImports > 0) ResultLine(ShahIcons.KeyMoment, pluralStringResource(R.plurals.onb_result_joined, sync.joinedImports, sync.joinedImports), c.primary)
                        if (sync.failedMonths > 0) ResultLine(ShahIcons.Warning, pluralStringResource(R.plurals.onb_result_failed_months, sync.failedMonths, sync.failedMonths), c.warning)
                    }
                    SyncOutcome.Status.RATE_LIMITED -> ResultLine(ShahIcons.Warning, stringResource(R.string.onb_rate_limited), c.warning)
                    SyncOutcome.Status.NOT_FOUND -> ResultLine(ShahIcons.Warning, stringResource(R.string.onb_sync_not_found), c.warning)
                    SyncOutcome.Status.PAUSED -> ResultLine(ShahIcons.Info, stringResource(R.string.hold_chesscom_paused), c.textSecondary)
                    else -> ResultLine(ShahIcons.Warning, stringResource(R.string.onb_sync_failed), c.warning)
                }
            }
            Spacer(Modifier.height(ShahSpace.md))
        }
        val analyse = (file?.let { it.imported + it.updated - it.withAnalysis }?.coerceAtLeast(0) ?: 0) + (sync?.newGames ?: 0)
        if (analyse > 0) {
            InlineBanner(
                if (phase.backgroundAnalysis) pluralStringResource(R.plurals.onb_result_will_analyse, analyse, analyse)
                else stringResource(R.string.onb_result_analysis_off),
                kind = BannerKind.Info,
            )
        }
        Spacer(Modifier.height(ShahSpace.lg))
    }
    Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = ShahLayout.screenPadding, vertical = ShahSpace.md)) {
        ShahButton(stringResource(if (firstRun) R.string.onb_go_today else R.string.onb_done), onDone, size = ButtonSize.Large, fullWidth = true)
    }
    detailsFor?.let { batch ->
        ImportIssuesSheet(batch, vm) { detailsFor = null }
    }
}

@Composable
private fun ImportIssuesSheet(batchId: Long, vm: OnboardingViewModel, onDismiss: () -> Unit) {
    val c = ShahTheme.colors
    val issues by produceState<List<ImportIssueEntity>?>(null, batchId) { value = runCatching { vm.issues(batchId) }.getOrDefault(emptyList()) }
    ShahModalBottomSheet(onDismissRequest = onDismiss) {
        ShahSheetContent(title = stringResource(R.string.onb_issues_title), supporting = stringResource(R.string.onb_issues_sub)) {
            val list = issues
            if (list == null) CircularProgressIndicator(color = c.primary)
            else Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                list.filter { it.kind != "skipped" }.forEach { i ->
                    Column(Modifier.fillMaxWidth().padding(vertical = ShahSpace.sm)) {
                        Text(ltrIsolate(i.gameKey ?: "—"), style = ShahTheme.type.notation, color = c.textPrimary)
                        Text(ltrIsolate(i.reason), style = ShahTheme.type.bodySmall, color = c.textSecondary)
                    }
                }
            }
        }
    }
}

private fun displayName(context: android.content.Context, uri: Uri): String? = runCatching {
    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
        if (c.moveToFirst()) c.getString(0) else null
    }
}.getOrNull()
