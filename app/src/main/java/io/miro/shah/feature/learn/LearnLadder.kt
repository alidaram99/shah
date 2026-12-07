package io.miro.shah.feature.learn

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.miro.shah.R
import io.miro.shah.core.designsystem.ShahLayout
import io.miro.shah.core.designsystem.ShahShape
import io.miro.shah.core.designsystem.ShahSpace
import io.miro.shah.core.designsystem.ShahTheme
import io.miro.shah.core.designsystem.components.ButtonSize
import io.miro.shah.core.designsystem.components.ButtonVariant
import io.miro.shah.core.designsystem.components.ChipRow
import io.miro.shah.core.designsystem.components.CoachLine
import io.miro.shah.core.designsystem.components.EmptyState
import io.miro.shah.core.designsystem.components.ErrorState
import io.miro.shah.core.designsystem.components.ShahButton
import io.miro.shah.core.designsystem.components.ShahCard
import io.miro.shah.core.designsystem.components.ShahFilterChip
import io.miro.shah.core.designsystem.components.SkeletonCard
import io.miro.shah.core.designsystem.formatGameCount
import io.miro.shah.core.designsystem.icons.ShahIcons
import io.miro.shah.core.designsystem.ltrIsolate
import io.miro.shah.feature.memory.patternName
import io.miro.shah.feature.today.isArabicUi
import io.miro.shah.feature.today.tr
import kotlin.math.roundToInt

/*
 * The Learn ladder (design-majlis learn-*): stage chips, the courses of a stage, one course's path with its
 * "prove it in a real game" node, and the tracks. The order is advice: every written lesson opens at any time.
 */

@Composable
fun LearnLadder(vm: LearnViewModel, openLesson: (String) -> Unit, openGame: (String, Int?) -> Unit) {
    val state by vm.state.collectAsStateWithLifecycle()
    val pad = Modifier.padding(horizontal = ShahLayout.screenPadding)
    when (val s = state) {
        LadderState.Loading -> Column(pad, verticalArrangement = Arrangement.spacedBy(ShahSpace.md)) {
            SkeletonCard(Modifier.fillMaxWidth()); SkeletonCard(Modifier.fillMaxWidth())
        }
        LadderState.Failed -> ErrorState(tr(R.string.learn_error_title), tr(R.string.learn_error_body), vm::retry, pad)
        LadderState.Empty -> EmptyState(ShahIcons.Ladder, tr(R.string.learn_empty_title), tr(R.string.learn_empty_body), pad)
        is LadderState.Ready -> Column(verticalArrangement = Arrangement.spacedBy(ShahLayout.itemGap)) {
            Ladder(s.ladder, vm, openLesson, openGame)
        }
    }
}

@Composable
private fun Ladder(ladder: LadderUi, vm: LearnViewModel, openLesson: (String) -> Unit, openGame: (String, Int?) -> Unit) {
    val c = ShahTheme.colors
    val arabic = isArabicUi()
    val pad = Modifier.padding(horizontal = ShahLayout.screenPadding)
    var locked by rememberSaveable { mutableStateOf<String?>(null) }

    Text(tr(R.string.learn_ladder_intro), style = ShahTheme.type.bodySmall, color = c.textSecondary, modifier = pad)
    if (ladder.brokenFiles > 0) Text(tr(R.string.learn_broken_files), style = ShahTheme.type.bodySmall, color = c.danger, modifier = pad)

    ChipRow {
        ladder.stages.forEach { stage ->
            StageChip(stage, stage.id == ladder.stageId, arabic) { vm.selectStage(stage.id) }
        }
    }
    ChipRow {
        ladder.courses.forEach { course ->
            ShahFilterChip(course.title.get(arabic), course.id == ladder.courseId, { vm.selectCourse(ladder.stageId, course.id) })
        }
    }

    ladder.suggestion?.takeIf { it.courseId != ladder.courseId }?.let { s ->
        Column(pad, verticalArrangement = Arrangement.spacedBy(ShahSpace.xs)) {
            CoachLine(
                AnnotatedString(tr(R.string.learn_suggest_line, patternName(s.pattern), formatGameCount(s.games), s.title.get(arabic))),
                kicker = tr(R.string.learn_suggest_kicker), maxLines = 6,
            )
            Row(Modifier.padding(start = 64.dp)) {
                ShahButton(tr(R.string.learn_suggest_open), { vm.selectCourse(s.stageId, s.courseId) }, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
            }
        }
    }

    ladder.course?.let { course -> CoursePath(course, arabic, openLesson, openGame) { locked = it } }

    if (ladder.tracks.isNotEmpty()) {
        Text(tr(R.string.learn_tracks_title), style = ShahTheme.type.title, color = c.textPrimary, modifier = pad.padding(top = ShahSpace.md).semantics { heading() })
        ShahCard(pad.fillMaxWidth().border(1.dp, c.outline, ShahShape.card)) {
            Column(verticalArrangement = Arrangement.spacedBy(ShahSpace.md)) {
                ladder.tracks.forEach { t ->
                    Column(Modifier.semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.spacedBy(ShahSpace.xs)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(t.title.get(arabic), style = ShahTheme.type.label, color = c.textPrimary, modifier = Modifier.weight(1f))
                            Text(tr(R.string.learn_course_progress, t.done, t.total), style = ShahTheme.type.bodySmall, color = c.textSecondary)
                        }
                        Bar(if (t.total == 0) 0f else t.done.toFloat() / t.total)
                    }
                }
            }
        }
    }

    locked?.let { id ->
        AlertDialog(
            onDismissRequest = { locked = null },
            title = { Text(tr(R.string.learn_locked_title)) },
            text = { Text(tr(R.string.learn_locked_body)) },
            confirmButton = { TextButton(onClick = { locked = null; openLesson(id) }) { Text(tr(R.string.learn_locked_open)) } },
            dismissButton = { TextButton(onClick = { locked = null }) { Text(tr(R.string.learn_locked_cancel)) } },
        )
    }
}

@Composable
private fun Bar(fraction: Float) {
    val c = ShahTheme.colors
    Box(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)).background(c.surfaceSunken).clearAndSetSemantics {}) {
        if (fraction > 0f) Box(Modifier.fillMaxWidth(fraction.coerceAtMost(1f)).height(4.dp).background(c.success))
    }
}

@Composable
private fun StageChip(stage: StageUi, selected: Boolean, arabic: Boolean, onClick: () -> Unit) {
    val c = ShahTheme.colors
    val shape = RoundedCornerShape(12.dp)
    val description = tr(R.string.learn_stage_cd, stage.title.get(arabic), ltrIsolate(stage.band), stage.done, stage.total)
    val content = if (selected) c.onPrimaryContainer else if (stage.written == 0) c.textSecondary else c.textPrimary
    Column(
        Modifier.widthIn(min = 88.dp).clip(shape)
            .background(if (selected) c.primaryContainer else c.surface)
            .border(1.dp, if (selected) c.primary else c.outline, shape)
            .clickable(role = Role.Tab, onClick = onClick)
            .clearAndSetSemantics { contentDescription = description; this.selected = selected }
            .padding(horizontal = ShahSpace.md, vertical = ShahSpace.sm),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(ShahSpace.xs),
    ) {
        Text(stage.title.get(arabic), style = ShahTheme.type.label.copy(fontWeight = FontWeight.Bold), color = content, maxLines = 1)
        Text(ltrIsolate(stage.band), style = ShahTheme.type.labelSmall, color = content, maxLines = 1)
        Box(Modifier.widthIn(max = 72.dp)) { Bar(if (stage.total == 0) 0f else stage.done.toFloat() / stage.total) }
    }
}

private val ZIG_ZAG = listOf(0, 32, 52, 32)

@Composable
private fun CoursePath(course: CourseUi, arabic: Boolean, openLesson: (String) -> Unit, openGame: (String, Int?) -> Unit, onLocked: (String) -> Unit) {
    val c = ShahTheme.colors
    val pad = Modifier.padding(horizontal = ShahLayout.screenPadding)
    Column(pad.padding(top = ShahSpace.sm)) {
        Text("${ltrIsolate(course.id)} · ${tr(R.string.learn_course_progress, course.done, course.total)}",
            style = ShahTheme.type.caption.copy(fontWeight = FontWeight.Bold), color = c.textSecondary)
        Text(course.title.get(arabic), style = ShahTheme.type.title, color = c.textPrimary, modifier = Modifier.semantics { heading() })
        course.after?.let { Text(tr(R.string.learn_course_after, it.get(arabic)), style = ShahTheme.type.bodySmall, color = c.textSecondary) }
        if (course.written in 1 until course.total) {
            Text(tr(R.string.learn_course_written, course.written, course.total), style = ShahTheme.type.bodySmall, color = c.textSecondary)
        }
    }
    // Later stages have no Arabic lesson titles yet: show what the course covers rather than a list in another language.
    val untranslated = arabic && course.nodes.any { it.title.ar == null }
    if (course.written == 0) Text(tr(R.string.learn_course_unwritten), style = ShahTheme.type.bodySmall, color = c.textSecondary, modifier = pad)
    if (course.written == 0 && (untranslated || course.nodes.all { it.title.ar == null })) {
        Column(pad, verticalArrangement = Arrangement.spacedBy(ShahSpace.xs)) {
            course.nodes.mapNotNull { it.chapter }.forEach { Text("• " + it.get(arabic), style = ShahTheme.type.body, color = c.textPrimary) }
        }
        return
    }
    Column(pad, verticalArrangement = Arrangement.spacedBy(ShahSpace.sm)) {
        var shown = 0
        course.nodes.forEach { node ->
            node.chapter?.let {
                Text(it.get(arabic), style = ShahTheme.type.labelSmall, color = c.textSecondary, modifier = Modifier.padding(top = ShahSpace.xs).semantics { heading() })
            }
            // A lesson without a title in his language is only a number until it is written.
            if (untranslated && node.title.ar == null) return@forEach
            LessonNode(node, arabic, ZIG_ZAG[shown++ % ZIG_ZAG.size]) {
                when (node.state) {
                    NodeState.DONE, NodeState.CURRENT -> openLesson(node.lessonId)
                    NodeState.LOCKED -> onLocked(node.lessonId)
                    NodeState.UNWRITTEN -> Unit
                }
            }
        }
        course.proof?.let { ProofNode(it, course.done, course.total, openGame) }
    }
}

@Composable
private fun LessonNode(node: NodeUi, arabic: Boolean, indent: Int, onClick: () -> Unit) {
    val c = ShahTheme.colors
    val (fill, edge, tint, icon) = when (node.state) {
        NodeState.DONE -> NodeStyle(c.successContainer, c.success, c.onSuccessContainer, ShahIcons.Check)
        NodeState.CURRENT -> NodeStyle(c.primary, c.primaryContainer, c.onPrimary, ShahIcons.Play)
        NodeState.LOCKED -> NodeStyle(c.surface, c.outlineStrong, c.textSecondary, ShahIcons.Lock)
        NodeState.UNWRITTEN -> NodeStyle(c.surfaceSunken, c.outline, c.textSecondary, ShahIcons.HourglassEmpty)
    }
    val status = when (node.state) {
        NodeState.DONE -> tr(R.string.learn_node_done)
        NodeState.CURRENT -> tr(if (node.inProgress) R.string.learn_node_resume else R.string.learn_node_current)
        NodeState.LOCKED -> tr(R.string.learn_node_locked)
        NodeState.UNWRITTEN -> tr(R.string.learn_node_unwritten)
    }
    val subtitle = listOfNotNull(
        tr(R.string.learn_lesson_n, node.number),
        if (node.isTest) tr(R.string.learn_node_test) else null,
        node.bestScore?.let { tr(R.string.learn_node_best, (it * 100).roundToInt()) },
        status,
    ).joinToString(" · ")
    PathRow(node.title.get(arabic), subtitle, indent, fill, edge, tint, icon, halo = node.state == NodeState.CURRENT,
        enabled = node.state != NodeState.UNWRITTEN, dim = node.state == NodeState.UNWRITTEN, onClick = onClick)
}

private data class NodeStyle(val fill: Color, val edge: Color, val tint: Color, val icon: ImageVector)

@Composable
private fun ProofNode(proof: ProofUi, done: Int, total: Int, openGame: (String, Int?) -> Unit) {
    val c = ShahTheme.colors
    val name = patternName(proof.pattern)
    val subtitle = when (proof.state) {
        ProofState.LOCKED -> tr(R.string.learn_proof_locked, tr(R.string.learn_course_progress, done, total))
        ProofState.WATCHING -> tr(R.string.learn_proof_watching, name)
        ProofState.PROVEN -> tr(R.string.learn_proof_proven)
        ProofState.REPEATED -> tr(R.string.learn_proof_repeated)
    }
    val proven = proof.state == ProofState.PROVEN
    val game = proof.gameKey?.takeIf { proof.state == ProofState.PROVEN || proof.state == ProofState.REPEATED }
    PathRow(
        tr(R.string.learn_proof_title), subtitle, 0,
        fill = if (proven) c.successContainer else c.warningContainer,
        edge = if (proven) c.success else c.warning,
        tint = if (proven) c.onSuccessContainer else c.onWarningContainer,
        icon = ShahIcons.Target, halo = false, enabled = game != null, dim = false,
    ) { if (game != null) openGame(game, proof.ply) }
}

@Composable
private fun PathRow(
    title: String,
    subtitle: String,
    indent: Int,
    fill: Color,
    edge: Color,
    tint: Color,
    icon: ImageVector,
    halo: Boolean,
    enabled: Boolean,
    dim: Boolean,
    onClick: () -> Unit,
) {
    val c = ShahTheme.colors
    Row(
        Modifier.fillMaxWidth().padding(start = indent.dp).clip(RoundedCornerShape(ShahSpace.md))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) {}
            .padding(vertical = ShahSpace.xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ShahSpace.md),
    ) {
        Box(
            Modifier.size(if (halo) 62.dp else 54.dp).clip(CircleShape).background(if (halo) edge else Color.Transparent),
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.size(if (halo) 50.dp else 54.dp).clip(CircleShape).background(fill).border(2.dp, if (halo) fill else edge, CircleShape),
                contentAlignment = Alignment.Center) { Icon(icon, null, tint = tint, modifier = Modifier.size(24.dp)) }
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = ShahTheme.type.titleSmall.copy(fontWeight = FontWeight.Bold), color = if (dim) c.textSecondary else c.textPrimary)
            Text(subtitle, style = ShahTheme.type.bodySmall, color = c.textSecondary)
        }
    }
}
