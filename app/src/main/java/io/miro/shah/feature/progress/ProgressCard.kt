package io.miro.shah.feature.progress

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import io.miro.shah.R
import io.miro.shah.core.data.profile.SkillKind
import io.miro.shah.core.data.profile.SkillPractice
import io.miro.shah.core.data.profile.SkillProfile
import io.miro.shah.core.data.profile.SkillStatus
import io.miro.shah.core.designsystem.ShahSpace
import io.miro.shah.core.designsystem.ShahTheme
import io.miro.shah.core.designsystem.components.ButtonVariant
import io.miro.shah.core.designsystem.components.ShahButton
import io.miro.shah.core.designsystem.components.ShahCard
import kotlinx.coroutines.flow.catch

internal enum class ProgressSection { HIGHLIGHTS, ALL, TRACKS, PUZZLES, OPENINGS }

@Composable
internal fun ProgressCard(
    source: ProgressSource,
    section: ProgressSection,
    onPractise: (SkillPractice) -> Unit,
    modifier: Modifier = Modifier,
    onDetails: (() -> Unit)? = null,
) {
    var retry by remember { mutableIntStateOf(0) }
    val state by produceState<Result<SkillProfile>?>(null, source, retry) {
        value = null
        source.profile.catch { value = Result.failure(it) }.collect { value = Result.success(it) }
    }
    val strings = SkillStrings(LocalContext.current)
    ShahCard(modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(ShahSpace.sm)) {
            Text(stringResource(R.string.progress_title), style = ShahTheme.type.title)
            val profile = state?.getOrNull()
            when {
                state == null -> Text(stringResource(R.string.progress_loading))
                profile == null -> {
                    Text(stringResource(R.string.progress_error))
                    ShahButton(stringResource(R.string.progress_retry), { retry++ }, variant = ButtonVariant.Ghost)
                }
                else -> {
                    val rows = when (section) {
                        ProgressSection.HIGHLIGHTS -> profile.highlights()
                        // Claims first (what to practise, then strengths); thin evidence last.
                        ProgressSection.ALL -> profile.skills.sortedByDescending { it.status.ordinal }
                        ProgressSection.TRACKS -> profile.skills.filter { it.key.kind == SkillKind.TRACK }
                        ProgressSection.PUZZLES -> profile.skills
                            .filter { it.key.id == "tactics" || (it.key.kind == SkillKind.THEME && it.status != SkillStatus.INSUFFICIENT) }
                            .sortedByDescending { it.status.ordinal }
                        ProgressSection.OPENINGS -> profile.skills.filter { it.key.kind == SkillKind.TRACK && it.key.id == "openings" }
                    }
                    if (rows.isEmpty()) Text(stringResource(R.string.progress_no_claim), style = ShahTheme.type.body)
                    if (section == ProgressSection.ALL) Text(stringResource(R.string.progress_measure), style = ShahTheme.type.body)
                    for (row in rows) {
                        Column {
                            Text(strings.assessment(row), style = ShahTheme.type.body)
                            strings.evidence(row).forEach { Text(it, style = ShahTheme.type.caption, color = ShahTheme.colors.textSecondary) }
                        }
                    }
                    if (section == ProgressSection.ALL && profile.transfer.isNotEmpty()) {
                        Text(stringResource(R.string.progress_transfer), style = ShahTheme.type.titleSmall)
                        profile.transfer.forEach { Text(strings.transfer(it), style = ShahTheme.type.body) }
                    }
                    ShahButton(strings.next(profile.next), { onPractise(profile.next) })
                    onDetails?.let { ShahButton(stringResource(R.string.progress_see_all), it, variant = ButtonVariant.Ghost) }
                }
            }
        }
    }
}
