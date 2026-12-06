package io.miro.shah.feature.majlis

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.miro.shah.R
import io.miro.shah.core.designsystem.ShahLayout
import io.miro.shah.core.designsystem.ShahSpace
import io.miro.shah.core.designsystem.ShahTheme
import io.miro.shah.core.designsystem.components.ShahCard
import io.miro.shah.core.designsystem.icons.ShahIcons
import io.miro.shah.feature.today.tr

/*
 * The hub roots of Navigation v2 (العب · تعلّم · افتتاحيات). In wave 9 they gather what Shah already does; the
 * BUILD-LIST P1/P2 screens (bot personas, course ladder, explorer, repertoire, prep) will replace their content.
 * Nothing here counts, limits or schedules: every entry can be opened as often as he likes.
 */

data class HubEntry(val icon: ImageVector, val title: String, val subtitle: String, val onClick: () -> Unit)

@Composable
fun HubScreen(title: String, intro: String, entries: List<HubEntry>) {
    Column(
        Modifier.fillMaxSize().background(ShahTheme.colors.bg).verticalScroll(rememberScrollState())
            .padding(horizontal = ShahLayout.screenPadding, vertical = ShahSpace.lg),
        verticalArrangement = Arrangement.spacedBy(ShahSpace.md),
    ) {
        Text(title, style = ShahTheme.type.headline, color = ShahTheme.colors.textPrimary, modifier = Modifier.semantics { heading() })
        Text(intro, style = ShahTheme.type.body, color = ShahTheme.colors.textSecondary)
        entries.forEach { e -> HubRow(e) }
    }
}

@Composable
private fun HubRow(e: HubEntry) {
    val c = ShahTheme.colors
    ShahCard(Modifier.fillMaxWidth(), onClick = e.onClick) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(ShahSpace.md)) {
            Box(Modifier.size(48.dp).background(c.primaryContainer, RoundedCornerShape(14.dp)), contentAlignment = Alignment.Center) {
                Icon(e.icon, null, tint = c.onPrimaryContainer)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(e.title, style = ShahTheme.type.titleSmall, color = c.textPrimary)
                Text(e.subtitle, style = ShahTheme.type.bodySmall, color = c.textSecondary)
            }
            Icon(ShahIcons.ChevronEnd, null, tint = c.textSecondary)
        }
    }
}

@Composable
fun PlayHub(onEngine: () -> Unit, onPuzzles: () -> Unit, onThemes: () -> Unit) = HubScreen(
    tr(R.string.tab_play), tr(R.string.hub_play_intro),
    listOf(
        HubEntry(ShahIcons.Knight, tr(R.string.hub_play_engine), tr(R.string.hub_play_engine_sub), onEngine),
        HubEntry(ShahIcons.Hint, tr(R.string.hub_play_puzzles), tr(R.string.hub_play_puzzles_sub), onPuzzles),
        HubEntry(ShahIcons.CrownDots, tr(R.string.hub_play_puzzles_idea), tr(R.string.hub_play_puzzles_idea_sub), onThemes),
    ),
)

@Composable
fun LearnHub(onMoments: () -> Unit, onReview: () -> Unit, onMemory: () -> Unit, onPuzzles: () -> Unit) = HubScreen(
    tr(R.string.tab_learn), tr(R.string.hub_learn_intro),
    listOf(
        HubEntry(ShahIcons.KeyMoment, tr(R.string.hub_learn_moments), tr(R.string.hub_learn_moments_sub), onMoments),
        HubEntry(ShahIcons.Replay, tr(R.string.practice_title), tr(R.string.hub_learn_review_sub), onReview),
        HubEntry(ShahIcons.EventRepeat, tr(R.string.hub_learn_memory), tr(R.string.hub_learn_memory_sub), onMemory),
        HubEntry(ShahIcons.Hint, tr(R.string.hub_play_puzzles), tr(R.string.hub_learn_puzzles_sub), onPuzzles),
    ),
)

@Composable
fun OpeningsHub(onBoard: () -> Unit, onRecord: () -> Unit, onImport: () -> Unit) = HubScreen(
    tr(R.string.tab_openings), tr(R.string.hub_openings_intro),
    listOf(
        HubEntry(ShahIcons.AnalysisBoard, tr(R.string.majlis_board_cd), tr(R.string.hub_openings_board_sub), onBoard),
        HubEntry(ShahIcons.Branch, tr(R.string.hub_openings_record), tr(R.string.hub_openings_record_sub), onRecord),
        HubEntry(ShahIcons.BookOpen, tr(R.string.hub_openings_import), tr(R.string.hub_openings_import_sub), onImport),
    ),
)
