package io.miro.shah.core.designsystem.gallery

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import io.miro.shah.core.chess.Move
import io.miro.shah.core.chess.Piece
import io.miro.shah.core.chess.PieceKind
import io.miro.shah.core.chess.Position
import io.miro.shah.core.chess.Side
import io.miro.shah.core.designsystem.ArrowKind
import io.miro.shah.core.designsystem.MoveQuality
import io.miro.shah.core.designsystem.ShahBoardThemes
import io.miro.shah.core.designsystem.ShahLayout
import io.miro.shah.core.designsystem.ShahSpace
import io.miro.shah.core.designsystem.ShahTheme
import io.miro.shah.core.designsystem.components.PasteTrailingButton
import io.miro.shah.core.designsystem.components.coachText
import io.miro.shah.core.designsystem.formatEval
import io.miro.shah.core.designsystem.board.BoardArrow
import io.miro.shah.core.designsystem.board.BoardDecorations
import io.miro.shah.core.designsystem.board.BoardInteraction
import io.miro.shah.core.designsystem.board.BoardPosition
import io.miro.shah.core.designsystem.board.ChessBoard
import io.miro.shah.core.designsystem.board.ChessBoardState
import io.miro.shah.core.designsystem.board.MoveInputSheet
import io.miro.shah.core.designsystem.board.MoveQualityBadge
import io.miro.shah.core.designsystem.board.PieceSet
import io.miro.shah.core.designsystem.board.legalMovesOf
import io.miro.shah.core.designsystem.components.BannerKind
import io.miro.shah.core.designsystem.components.BoardWithEvalBar
import io.miro.shah.core.designsystem.components.ButtonSize
import io.miro.shah.core.designsystem.components.ButtonVariant
import io.miro.shah.core.designsystem.components.CardStyle
import io.miro.shah.core.designsystem.components.ChipRow
import io.miro.shah.core.designsystem.components.ClockState
import io.miro.shah.core.designsystem.components.CoachMessage
import io.miro.shah.core.designsystem.components.CoachMessageState
import io.miro.shah.core.designsystem.components.CoachMiniBoard
import io.miro.shah.core.designsystem.components.EmptyState
import io.miro.shah.core.designsystem.components.ErrorState
import io.miro.shah.core.designsystem.components.EvalBar
import io.miro.shah.core.designsystem.components.EvalGraph
import io.miro.shah.core.designsystem.components.Evaluation
import io.miro.shah.core.designsystem.components.InlineBanner
import io.miro.shah.core.designsystem.components.MoveChip
import io.miro.shah.core.designsystem.components.MoveStrip
import io.miro.shah.core.designsystem.components.MoveTable
import io.miro.shah.core.designsystem.components.MoveVariation
import io.miro.shah.core.designsystem.components.OfflineBanner
import io.miro.shah.core.designsystem.components.PlayerStrip
import io.miro.shah.core.designsystem.components.ProgressRing
import io.miro.shah.core.designsystem.components.RingSize
import io.miro.shah.core.designsystem.components.SectionHeader
import io.miro.shah.core.designsystem.components.ShahButton
import io.miro.shah.core.designsystem.components.ShahCard
import io.miro.shah.core.designsystem.components.ShahDialogContent
import io.miro.shah.core.designsystem.components.ShahExtendedFab
import io.miro.shah.core.designsystem.components.ShahFilterChip
import io.miro.shah.core.designsystem.components.ShahIconButton
import io.miro.shah.core.designsystem.components.ShahLargeTopBar
import io.miro.shah.core.designsystem.components.ShahListCard
import io.miro.shah.core.designsystem.components.ShahListRow
import io.miro.shah.core.designsystem.components.ShahSegmentedControl
import io.miro.shah.core.designsystem.components.ShahSheetContent
import io.miro.shah.core.designsystem.components.ShahSheetSurface
import io.miro.shah.core.designsystem.components.ShahSlider
import io.miro.shah.core.designsystem.components.ShahSnackbar
import io.miro.shah.core.designsystem.components.ShahSuggestionChip
import io.miro.shah.core.designsystem.components.ShahSwitchRow
import io.miro.shah.core.designsystem.components.ShahTabBar
import io.miro.shah.core.designsystem.components.ShahTabs
import io.miro.shah.core.designsystem.components.ShahTextField
import io.miro.shah.core.designsystem.components.ShahTopBar
import io.miro.shah.core.designsystem.components.SkeletonCard
import io.miro.shah.core.designsystem.components.StepDots
import io.miro.shah.core.designsystem.components.UserMessage
import io.miro.shah.core.designsystem.components.VariationBar
import io.miro.shah.core.designsystem.components.BottomNavItem
import io.miro.shah.core.designsystem.components.CoachLine
import io.miro.shah.core.designsystem.components.GameResultKind
import io.miro.shah.core.designsystem.components.GameRow
import io.miro.shah.core.designsystem.components.NadeemAvatar
import io.miro.shah.core.designsystem.components.NadeemState
import io.miro.shah.core.designsystem.components.RailTile
import io.miro.shah.core.designsystem.components.ShahBottomNav
import io.miro.shah.core.designsystem.components.StatusChip
import io.miro.shah.core.designsystem.mqText
import io.miro.shah.core.designsystem.icons.ShahIcons
import io.miro.shah.core.designsystem.label
import io.miro.shah.core.designsystem.ltrIsolate
import io.miro.shah.core.designsystem.components.session.AddedToMemoryChip
import io.miro.shah.core.designsystem.components.session.PatternTrend
import io.miro.shah.core.designsystem.components.session.RecallGrade
import io.miro.shah.core.designsystem.components.session.RecallRatingBar
import io.miro.shah.core.designsystem.components.session.RecallRatingOption
import io.miro.shah.core.designsystem.components.session.RepeatMarker
import io.miro.shah.core.designsystem.components.session.RepeatMarkerSize
import io.miro.shah.core.designsystem.components.session.RepeatOutcome
import io.miro.shah.core.designsystem.components.session.RepeatTimeline
import io.miro.shah.core.designsystem.components.session.RepeatTimelineRow
import io.miro.shah.core.designsystem.components.session.SessionProgress
import io.miro.shah.core.designsystem.components.session.SessionProgressBar
import io.miro.shah.core.designsystem.components.session.SessionSegment
import io.miro.shah.core.designsystem.components.session.SessionSegmentState
import io.miro.shah.core.designsystem.components.session.StepHeader
import io.miro.shah.core.designsystem.components.session.TrendChip
import io.miro.shah.core.designsystem.components.session.TrendChipSize
import io.miro.shah.core.designsystem.components.session.formatRecallInterval
import io.miro.shah.core.designsystem.components.session.repeatOutcomeLabel

/**
 * Debug-only component gallery for design review (لمسة). Every section is also a stand-alone
 * composable with four previews (EN/AR × light/dark). Launch on a device with
 * `adb shell am start -n io.miro.shah.debug/io.miro.shah.core.designsystem.gallery.GalleryActivity`.
 */
@Composable
fun ComponentGallery(modifier: Modifier = Modifier) {
    LazyColumn(modifier) {
        item { ShahLargeTopBar(t("Shah components", "مكوّنات شاه"), supporting = t("Design review gallery (debug only)", "معرض المراجعة (للتطوير فقط)")) }
        GallerySections.forEach { (title, section) ->
            item(key = title) {
                Column {
                    SectionHeader(title)
                    section()
                    Spacer(Modifier.height(ShahSpace.lg))
                }
            }
        }
    }
}

/** Ordered list of (title, section). Titles are English (gallery chrome only). */
val GallerySections: List<Pair<String, @Composable () -> Unit>> = listOf(
    "Board · review state" to { BoardReviewSection() },
    "Board · themes" to { BoardThemesSection() },
    "Board · states" to { BoardStatesSection() },
    "Move-quality badges" to { BadgesSection() },
    "Buttons" to { ButtonsSection() },
    "Cards" to { CardsSection() },
    "Chips" to { ChipsSection() },
    "Segmented control" to { SegmentedSection() },
    "Top bars" to { TopBarsSection() },
    "Tab bar" to { TabBarSection() },
    "Move list" to { MoveListSection() },
    "Eval bar and graph" to { EvalSection() },
    "Coach" to { CoachSection() },
    "Bottom sheet" to { SheetSection() },
    "Dialog" to { DialogSection() },
    "Inputs" to { InputsSection() },
    "Rows, switch, slider" to { RowsSection() },
    "Banners and snackbar" to { BannersSection() },
    "Empty, loading, error" to { StatesSection() },
    "Progress and player strip" to { ProgressSection() },
    "v1.1 المجلس" to { MajlisSection() },
    "v0.2 · Step header & progress" to { StepHeaderProgressSection() },
    "v0.2 · Memory chip" to { MemoryChipSection() },
    "v0.2 · Recall rating bar" to { RecallRatingSection() },
    "v0.2 · Trend chips" to { TrendChipSection() },
    "v0.2 · Repeat markers & timeline" to { RepeatMarkerSection() },
)

@Composable
private fun Pad(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = ShahLayout.screenPadding), verticalArrangement = Arrangement.spacedBy(ShahSpace.md), content = content)
}

@Composable
private fun Caption(text: String) {
    Text(text, style = ShahTheme.type.caption, color = ShahTheme.colors.textSecondary)
}

// ------------------------------------------------------------------------------------------------- board

@Composable
fun BoardReviewSection() {
    val state = remember { Samples.reviewState() }
    var ply by remember { mutableIntStateOf(7) }
    Column {
        PlayerStrip(t("Ahmed", "أحمد"), rating = 712, captured = emptyList(), clock = null)
        BoardWithEvalBar(Evaluation.Cp(-150), whiteAtBottom = true, decorations = Samples.reviewDecorations, lastMove = state.lastMove) { m ->
            ChessBoard(state, m, decorations = Samples.reviewDecorations, interaction = BoardInteraction.Review, legalMoves = legalMovesOf(Samples.positionAfter(7)))
        }
        PlayerStrip(t("You", "أنت"), rating = 655, captured = listOf(Piece(Side.BLACK, PieceKind.PAWN)), materialAdvantage = 1)
        MoveStrip(Samples.moves, currentPly = ply, onSelectPly = { ply = it })
        Pad {
            Spacer(Modifier.height(ShahSpace.xs))
            Text(
                buildAnnotatedString {
                    withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(t("Mistake", "خطأ")) }
                    append(t(" — the knight on e5 can be hit by …Qg5, which attacks it and g2.", " — الحصان في e5 يتعرّض لـ Qg5 التي تهاجمه وتهاجم g2."))
                },
                style = ShahTheme.type.body, color = ShahTheme.colors.textPrimary,
            )
            ShahButton(t("Try the best move", "جرّب أفضل نقلة"), {}, fullWidth = true)
        }
    }
}

@Composable
fun BoardThemesSection() {
    Pad {
        ShahBoardThemes.all.chunked(2).forEach { pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(ShahSpace.md)) {
                pair.forEach { theme ->
                    Column(Modifier.weight(1f)) {
                        val state = remember { ChessBoardState(BoardPosition.fromPosition(Samples.positionAfter(6)), lastMove = Move.parse("c6d4")) }
                        ChessBoard(state, Modifier.fillMaxWidth(), theme = theme, inset = true, pieceSet = if (theme == ShahBoardThemes.Walnut) PieceSet.Merida else PieceSet.Cburnett)
                        Caption(theme.id + if (theme == ShahBoardThemes.Walnut) " · merida" else " · cburnett")
                    }
                }
            }
        }
    }
}

@Composable
fun BoardStatesSection() {
    Pad {
        Row(horizontalArrangement = Arrangement.spacedBy(ShahSpace.md)) {
            Column(Modifier.weight(1f)) {
                val s = remember { Samples.selectedState() }
                ChessBoard(s, Modifier.fillMaxWidth(), inset = true, interaction = BoardInteraction(), legalMoves = legalMovesOf(Samples.positionAfter(6)))
                Caption(t("Selected + legal moves", "قطعة محدّدة ونقلات ممكنة"))
            }
            Column(Modifier.weight(1f)) {
                val s = remember { Samples.checkState() }
                ChessBoard(s, Modifier.fillMaxWidth(), inset = true, decorations = BoardDecorations(hint = io.miro.shah.core.chess.Squares.sq("e7")))
                Caption(t("Check + hint ring", "كش وتلميح"))
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(ShahSpace.md)) {
            Column(Modifier.weight(1f)) {
                val s = remember { Samples.promotionState() }
                ChessBoard(s, Modifier.fillMaxWidth(), inset = true, interaction = BoardInteraction())
                Caption(t("Promotion picker", "اختيار الترقية"))
            }
            Column(Modifier.weight(1f)) {
                val s = remember { Samples.flippedState() }
                ChessBoard(
                    s, Modifier.fillMaxWidth(), inset = true,
                    decorations = BoardDecorations(
                        arrows = listOf(BoardArrow(io.miro.shah.core.chess.Squares.sq("d4"), io.miro.shah.core.chess.Squares.sq("f3"), ArrowKind.Idea)),
                        badge = io.miro.shah.core.designsystem.board.BoardBadge(io.miro.shah.core.chess.Squares.sq("d4"), MoveQuality.Brilliant),
                    ),
                )
                Caption(t("Flipped (Black at bottom)", "مقلوبة (الأسود في الأسفل)"))
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BadgesSection() {
    Pad {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(ShahSpace.lg), verticalArrangement = Arrangement.spacedBy(ShahSpace.sm)) {
            MoveQuality.entries.forEach { q ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    MoveQualityBadge(q, withRing = true)
                    Spacer(Modifier.width(ShahSpace.xs))
                    Text(q.label(), style = ShahTheme.type.bodySmall, color = ShahTheme.colors.textPrimary)
                }
            }
        }
    }
}

// ------------------------------------------------------------------------------------------------- basics

@Composable
fun ButtonsSection() {
    Pad {
        ShahButton(t("Try it", "جرّب"), {}, size = ButtonSize.Large, fullWidth = true)
        Row(horizontalArrangement = Arrangement.spacedBy(ShahSpace.sm)) {
            ShahButton(t("Review", "راجع"), {}, variant = ButtonVariant.Secondary)
            ShahButton(t("Cancel", "إلغاء"), {}, variant = ButtonVariant.Outline)
            ShahButton(t("Skip", "تخطَّ"), {}, variant = ButtonVariant.Ghost)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(ShahSpace.sm)) {
            ShahButton(t("Resign", "استسلم"), {}, variant = ButtonVariant.Destructive)
            ShahButton(t("Saving", "حفظ"), {}, variant = ButtonVariant.Secondary, loading = true)
            ShahButton(t("Next", "التالي"), {}, enabled = false)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(ShahSpace.sm), verticalAlignment = Alignment.CenterVertically) {
            ShahButton(t("See all", "عرض الكل"), {}, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
            ShahIconButton(ShahIcons.BoardFlip, t("Flip board", "اقلب الرقعة"), {})
            ShahIconButton(ShahIcons.MoreVert, t("More options", "خيارات أخرى"), {})
            ShahIconButton(ShahIcons.Back, t("Back", "رجوع"), {})
        }
        ShahExtendedFab(t("New game", "مباراة جديدة"), ShahIcons.Plus, {})
    }
}

@Composable
fun CardsSection() {
    Pad {
        ShahCard(style = CardStyle.Hero) {
            Row(verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(ShahSpace.xs)) {
                    Caption(t("Your moment 1 of 3", "لحظتك 1 من 3"))
                    Text(t("Your game vs Ahmed, move 18", "مباراتك ضد أحمد، النقلة 18"), style = ShahTheme.type.title, color = ShahTheme.colors.textPrimary)
                    Text(t("Find the move that wins a piece.", "جد النقلة التي تكسب قطعة."), style = ShahTheme.type.bodySmall, color = ShahTheme.colors.textSecondary)
                }
                Spacer(Modifier.width(ShahSpace.md))
                val s = remember { Samples.reviewState() }
                ChessBoard(s, Modifier.width(ShahLayout.todayThumbnail), inset = true)
            }
            Spacer(Modifier.height(ShahSpace.lg))
            ShahButton(t("Try it", "جرّب"), {}, fullWidth = true)
        }
        ShahListCard(t("Puzzle on the same idea", "لغز على نفس الفكرة"), {}, body = t("Fork · 2 moves", "شوكة · نقلتان"))
        ShahListCard(t("Disabled card", "بطاقة معطّلة"), {}, enabled = false)
        SkeletonCard()
    }
}

@Composable
fun ChipsSection() {
    var a by remember { mutableStateOf(true) }
    var b by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(ShahSpace.sm)) {
        ChipRow {
            ShahFilterChip(t("Wins", "الفوز"), a, { a = !a })
            ShahFilterChip(t("Losses", "الخسارة"), b, { b = !b })
            ShahFilterChip(t("Rapid", "سريع"), false, {})
            ShahFilterChip(t("Blitz", "خاطف"), false, {}, enabled = false)
        }
        ChipRow {
            ShahSuggestionChip(t("Why was it a mistake?", "لماذا كانت خطأ؟"), {})
            ShahSuggestionChip(t("Show me a plan", "أرني خطة"), {})
            MoveChip("Nxe5", {})
            MoveChip("O-O", {}, current = true)
        }
    }
}

@Composable
fun SegmentedSection() {
    var i by remember { mutableIntStateOf(0) }
    var j by remember { mutableIntStateOf(1) }
    Pad {
        ShahSegmentedControl(listOf(t("Summary", "ملخّص"), t("Moves", "النقلات")), i, { i = it })
        ShahSegmentedControl(listOf(t("White", "الأبيض"), t("Random", "عشوائي"), t("Black", "الأسود")), j, { j = it })
    }
}

@Composable
fun TopBarsSection() {
    Column {
        ShahTopBar(t("Practice · Level 4", "تدريب · المستوى 4"), onBack = {}) {
            ShahIconButton(ShahIcons.BoardFlip, t("Flip board", "اقلب الرقعة"), {})
            ShahIconButton(ShahIcons.MoreVert, t("More options", "خيارات أخرى"), {})
        }
        ShahTopBar(t("Review", "مراجعة"), onBack = {}, subtitle = t("vs Ahmed · Rapid", "ضد أحمد · سريع"), elevated = true)
        ShahLargeTopBar(t("Today", "اليوم"), supporting = t("Saturday, 6 December", "السبت، 6 ديسمبر")) {
            ShahIconButton(ShahIcons.Settings, t("Settings", "الإعدادات"), {})
        }
        StepDots(1, 3, Modifier.padding(ShahLayout.screenPadding))
    }
}

@Composable
fun TabBarSection() {
    var sel by remember { mutableIntStateOf(0) }
    // Labels come from :app (tab strings live in one module); the gallery uses sample copy.
    val tabs = ShahTabs.default(t("Today", "اليوم"), t("My games", "مبارياتي"), t("Coach", "المدرّب"), t("Me", "أنا"), todayDot = true)
    Column(verticalArrangement = Arrangement.spacedBy(ShahSpace.sm)) {
        ShahTabBar(tabs, sel, { sel = it })
        ShahTabBar(tabs, 2, {}, elevated = true)
    }
}

// ------------------------------------------------------------------------------------------------- chess

@Composable
fun MoveListSection() {
    var ply by remember { mutableIntStateOf(9) }
    Column(verticalArrangement = Arrangement.spacedBy(ShahSpace.sm)) {
        VariationBar({})
        MoveStrip(Samples.moves, ply, { ply = it })
        MoveStrip(emptyList(), 0, {})
        MoveStrip(emptyList(), 0, {}, loading = true)
        MoveTable(Samples.moves.take(8), currentPly = 7, onSelectPly = {}, variation = MoveVariation(7, "7… Qg5 8. Nxf7 Qxg2"), onCloseVariation = {})
    }
}

@Composable
fun EvalSection() {
    Pad {
        Row(Modifier.height(160.dp), horizontalArrangement = Arrangement.spacedBy(ShahSpace.lg)) {
            EvalBar(Evaluation.Cp(140), whiteAtBottom = true)
            EvalBar(Evaluation.Cp(-80), whiteAtBottom = true, showNumber = true)
            EvalBar(Evaluation.Mate(3), whiteAtBottom = false, showNumber = true)
            EvalBar(null, whiteAtBottom = true)
            val e1 = formatEval(140, null)
            val e2 = formatEval(-80, null)
            val e3 = formatEval(null, 3)
            Caption(t("$e1 · $e2 (number on) · $e3 flipped · loading", "$e1 · $e2 · $e3 مقلوبة · تحميل"))
        }
        EvalGraph(Samples.evals, keyMoments = mapOf(7 to MoveQuality.Mistake, 9 to MoveQuality.Blunder, 12 to MoveQuality.Brilliant), currentPly = 7)
    }
}

@Composable
fun CoachSection() {
    Pad {
        UserMessage(t("Why was Nxe5 bad?", "لماذا كانت Nxe5 سيئة؟"))
        CoachMessage(
            coachText(
                t("After Nxe5 Black plays Qg5: the queen attacks your knight and g2 at the same time.", "بعد Nxe5 يلعب الأسود Qg5: الوزير يهاجم حصانك وg2 في الوقت نفسه."),
                onSan = {},
            ),
            checkedByEngine = true,
        ) {
            val s = remember { Samples.reviewState() }
            CoachMiniBoard(s, t("Position after ", "الموقف بعد ") + ltrIsolate("4. Nxe5"), {}, decorations = BoardDecorations(arrows = listOf(BoardArrow(io.miro.shah.core.chess.Squares.sq("d8"), io.miro.shah.core.chess.Squares.sq("g5"), ArrowKind.Threat))))
        }
        CoachMessage("", state = CoachMessageState.Thinking)
        CoachMessage("", state = CoachMessageState.ToolWorking, toolLine = t("Checking your game vs Ahmed…", "أراجع مباراتك ضد أحمد…"), showAvatar = false)
        CoachMessage(t("The knight on e5 has no", "الحصان في e5 ليس له"), state = CoachMessageState.Streaming, showAvatar = false)
        CoachMessage(t("I couldn't reach the AI service.", "تعذّر الوصول إلى خدمة الذكاء الاصطناعي."), state = CoachMessageState.Error, onRetry = {}, showAvatar = false)
    }
}

@Composable
fun SheetSection() {
    Column(verticalArrangement = Arrangement.spacedBy(ShahSpace.lg)) {
        ShahSheetSurface {
            ShahSheetContent(
                title = t("Practice game", "مباراة تدريبية"),
                supporting = t("Play the engine at your level.", "العب ضد المحرّك بمستواك."),
                actions = {
                    ShahButton(t("Start game", "ابدأ المباراة"), {}, fullWidth = true)
                    ShahButton(t("Not now", "ليس الآن"), {}, variant = ButtonVariant.Ghost, fullWidth = true)
                },
            ) {
                ShahSegmentedControl(listOf(t("White", "الأبيض"), t("Random", "عشوائي"), t("Black", "الأسود")), 1, {})
            }
        }
        ShahSheetSurface {
            val p = remember { Samples.positionAfter(6) }
            MoveInputSheet(p, {}, {})
        }
    }
}

@Composable
fun DialogSection() {
    Box(Modifier.fillMaxWidth().padding(ShahSpace.lg), contentAlignment = Alignment.Center) {
        ShahDialogContent(
            t("Resign this game?", "هل تستسلم في هذه المباراة؟"),
            t("The game is saved and you can review it.", "المباراة محفوظة ويمكنك مراجعتها."),
            t("Resign", "استسلم"), {}, {}, destructive = true,
        )
    }
}

@Composable
fun InputsSection() {
    var name by remember { mutableStateOf("") }
    Pad {
        ShahTextField(name, { name = it }, t("Chess.com username", "اسم المستخدم في Chess.com"), placeholder = "hikaru", ltr = true)
        ShahTextField("ali_9", {}, t("Chess.com username", "اسم المستخدم في Chess.com"), error = t("We couldn't find that player.", "لم نجد هذا اللاعب."), ltr = true)
        ShahTextField("sk-ant-0000000000003f9A", {}, t("AI key (saved)", "مفتاح الذكاء الاصطناعي (محفوظ)"), secret = true, readOnly = true)
        ShahTextField("", {}, t("AI key", "مفتاح الذكاء الاصطناعي"), placeholder = "sk-ant-...", secret = true, trailing = { PasteTrailingButton(onClick = {}) })
        ShahTextField("", {}, t("Disabled", "معطّل"), enabled = false)
    }
}

@Composable
fun RowsSection() {
    var on by remember { mutableStateOf(true) }
    var v by remember { mutableStateOf(0.4f) }
    Column {
        ShahListRow(t("Board & pieces", "الرقعة والقطع"), summary = t("Lapis · cburnett", "لازوردي · cburnett"), leadingIcon = ShahIcons.Games, onClick = {})
        ShahSwitchRow(t("Show legal moves", "إظهار النقلات الممكنة"), on, { on = it }, leadingIcon = ShahIcons.Check)
        ShahListRow(t("Language", "اللغة"), leadingIcon = ShahIcons.Info, onClick = {}, trailing = { Text(t("English", "العربية"), style = ShahTheme.type.bodySmall, color = ShahTheme.colors.textSecondary) })
        ShahListRow(t("Updates", "التحديثات"), summary = t("Disabled while offline", "معطّل بلا اتصال"), leadingIcon = ShahIcons.Refresh, onClick = {}, enabled = false)
        Pad { ShahSlider(v, { v = it }, steps = 9) }
    }
}

@Composable
fun BannersSection() {
    Pad {
        OfflineBanner()
        InlineBanner(t("Analysing your game… 34%", "نحلّل مباراتك… 34%"), progress = 0.34f)
        InlineBanner(t("You found the defence.", "وجدت الدفاع."), kind = BannerKind.Success)
        InlineBanner(t("This game has no clock data.", "لا توجد بيانات ساعة لهذه المباراة."), kind = BannerKind.Warning, onDismiss = {})
        InlineBanner(t("Import failed.", "فشل الاستيراد."), kind = BannerKind.Error, actionLabel = t("Try again", "حاول مرة أخرى"), onAction = {})
        ShahSnackbar(t("Game saved", "حُفظت المباراة"), actionLabel = t("Undo", "تراجع"), onAction = {})
    }
}

@Composable
fun StatesSection() {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        EmptyState(ShahIcons.Games, t("No games yet", "لا توجد مباريات بعد"), t("Add your Chess.com username to bring your games here.", "أضف اسمك في Chess.com لنجلب مبارياتك إلى هنا."), actionLabel = t("Add username", "أضف الاسم"), onAction = {})
        ErrorState(t("We couldn't load your games", "تعذّر تحميل مبارياتك"), t("Check your connection and try again.", "تحقّق من الاتصال ثم حاول مرة أخرى."), onRetry = {}, onDetails = {})
    }
}

@Composable
fun ProgressSection() {
    Column {
        Pad {
            Row(horizontalArrangement = Arrangement.spacedBy(ShahSpace.lg), verticalAlignment = Alignment.CenterVertically) {
                ProgressRing(1, 3, size = RingSize.Inline)
                ProgressRing(2, 3)
                ProgressRing(3, 3)
            }
        }
        PlayerStrip(t("Stockfish · Level 4", "المحرّك · المستوى 4"), isEngine = true, clock = ClockState(185_000, active = false))
        PlayerStrip(t("You", "أنت"), rating = 655, captured = listOf(Piece(Side.BLACK, PieceKind.KNIGHT), Piece(Side.BLACK, PieceKind.PAWN), Piece(Side.BLACK, PieceKind.PAWN)), materialAdvantage = 2, clock = ClockState(14_300, active = true))
        PlayerStrip(t("Ahmed", "أحمد"), rating = 712, clock = ClockState(62_000, active = true))
    }
}

// ------------------------------------------------------------------------------------------------- previews

@ShahPreviews @Composable private fun PreviewBoardReview() = GalleryTheme { BoardReviewSection() }
@ShahPreviews @Composable private fun PreviewBoardThemes() = GalleryTheme { BoardThemesSection() }
@ShahPreviews @Composable private fun PreviewBoardStates() = GalleryTheme { BoardStatesSection() }
@ShahPreviews @Composable private fun PreviewBadges() = GalleryTheme { BadgesSection() }
@ShahPreviews @Composable private fun PreviewButtons() = GalleryTheme { ButtonsSection() }
@ShahPreviews @Composable private fun PreviewCards() = GalleryTheme { CardsSection() }
@ShahPreviews @Composable private fun PreviewChips() = GalleryTheme { ChipsSection() }
@ShahPreviews @Composable private fun PreviewSegmented() = GalleryTheme { SegmentedSection() }
@ShahPreviews @Composable private fun PreviewTopBars() = GalleryTheme { TopBarsSection() }
@ShahPreviews @Composable private fun PreviewTabBar() = GalleryTheme { TabBarSection() }
@ShahPreviews @Composable private fun PreviewMoveList() = GalleryTheme { MoveListSection() }
@ShahPreviews @Composable private fun PreviewEval() = GalleryTheme { EvalSection() }
@ShahPreviews @Composable private fun PreviewCoach() = GalleryTheme { CoachSection() }
@ShahPreviews @Composable private fun PreviewSheet() = GalleryTheme { SheetSection() }
@ShahPreviews @Composable private fun PreviewDialog() = GalleryTheme { DialogSection() }
@ShahPreviews @Composable private fun PreviewInputs() = GalleryTheme { InputsSection() }
@ShahPreviews @Composable private fun PreviewRows() = GalleryTheme { RowsSection() }
@ShahPreviews @Composable private fun PreviewBanners() = GalleryTheme { BannersSection() }
@ShahPreviews @Composable private fun PreviewStates() = GalleryTheme { StatesSection() }
@ShahPreviews @Composable private fun PreviewProgress() = GalleryTheme { ProgressSection() }

// ------------------------------------------------------------------------------------------------- v0.2 session & memory

@Composable
fun StepHeaderProgressSection() {
    Column(verticalArrangement = Arrangement.spacedBy(ShahSpace.md)) {
        StepHeader(
            title = t("Learn · Step 2 of 4", "تعلّم · الخطوة 2 من 4"),
            onClose = {},
            onInfo = {},
            onOverflow = {},
            progress = SessionProgress(
                listOf(
                    SessionSegment(SessionSegmentState.Done),
                    SessionSegment(SessionSegmentState.InProgress, progress = 0.67f),
                    SessionSegment(SessionSegmentState.Upcoming),
                    SessionSegment(SessionSegmentState.Upcoming),
                ),
            ),
        )
        StepHeader(
            title = t("Review · Step 3 of 4 (elevated)", "راجع · الخطوة 3 من 4 (مرفوع)"),
            onClose = {},
            elevated = true,
            onInfo = {},
            onOverflow = {},
            progress = SessionProgress(
                listOf(
                    SessionSegment(SessionSegmentState.Done),
                    SessionSegment(SessionSegmentState.Done),
                    SessionSegment(SessionSegmentState.Rest),
                    SessionSegment(SessionSegmentState.Skipped),
                ),
            ),
        )
        Pad {
            Caption(t("Progress bar · all done", "شريط التقدّم · مكتمل"))
            SessionProgressBar(
                segments = List(4) { SessionSegment(SessionSegmentState.Done) },
                animate = false,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MemoryChipSection() {
    Pad {
        Caption(t("AddedToMemoryChip", "شريحة الإضافة للمراجعة"))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(ShahSpace.sm), verticalArrangement = Arrangement.spacedBy(ShahSpace.sm)) {
            AddedToMemoryChip(nextReviewLabel = formatRecallInterval(1), onClick = {})
            AddedToMemoryChip(nextReviewLabel = formatRecallInterval(3), onClick = {})
        }
    }
}

@Composable
fun RecallRatingSection() {
    val options = listOf(
        RecallRatingOption(RecallGrade.Again, formatRecallInterval(1), nextDateLabel = t("Monday 7 Dec", "الإثنين 7 كانون الأول")),
        RecallRatingOption(RecallGrade.Hard, formatRecallInterval(2), nextDateLabel = t("Tuesday 8 Dec", "الثلاثاء 8 كانون الأول")),
        RecallRatingOption(RecallGrade.Good, formatRecallInterval(5), nextDateLabel = t("Friday 11 Dec", "الجمعة 11 كانون الأول")),
        RecallRatingOption(RecallGrade.Easy, formatRecallInterval(14), nextDateLabel = t("Sunday 20 Dec", "الأحد 20 كانون الأول")),
    )
    var selected by remember { mutableStateOf<RecallGrade?>(null) }
    Pad {
        Caption(t("Default (4 grades; Good suggested)", "افتراضي (4 خيارات؛ عرفتها مقترح)"))
        RecallRatingBar(
            options = options,
            onSelect = { selected = it },
            title = t("How well did you know it?", "إلى أي مدى عرفتها؟"),
            selectedGrade = selected,
        )
        Caption(t("Hint used (3 grades; Easy hidden, Hard suggested)", "بعد تلميح (3 خيارات؛ بصعوبة مقترح)"))
        RecallRatingBar(
            options = options,
            onSelect = {},
            hintUsed = true,
        )
        Caption(t("Committing (disabled <= 150ms, no spinner; Hard selected)", "قيد الحفظ (معطّل مؤقتاً بلا مؤشّر دوران)"))
        RecallRatingBar(
            options = options,
            onSelect = {},
            committing = true,
            selectedGrade = RecallGrade.Hard,
        )
        Caption(t("2×2 grid variant (auto at fontScale >= 1.5)", "شبكة 2×2 (تلقائي عند تكبير الخط ≥ 1.5)"))
        RecallRatingBar(
            options = options,
            onSelect = {},
            useGridOverride = true,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TrendChipSection() {
    Pad {
        Caption(t("Normal (28dp · PatternCard)", "عادي (28dp)"))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(ShahSpace.sm), verticalArrangement = Arrangement.spacedBy(ShahSpace.sm)) {
            PatternTrend.entries.forEach { TrendChip(trend = it, size = TrendChipSize.Normal) }
        }
        Caption(t("Large (36dp · M2 detail, tappable 48dp hit)", "كبير (36dp · قابل للنقر)"))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(ShahSpace.sm), verticalArrangement = Arrangement.spacedBy(ShahSpace.xs)) {
            PatternTrend.entries.forEach { TrendChip(trend = it, size = TrendChipSize.Large, onClick = {}) }
        }
    }
}

@Composable
fun RepeatMarkerSection() {
    val sampleTimeline = listOf(
        RepeatOutcome.Repeated, RepeatOutcome.Repeated, RepeatOutcome.Untested,
        RepeatOutcome.Mixed, RepeatOutcome.Avoided, RepeatOutcome.Untested,
        RepeatOutcome.Avoided, RepeatOutcome.Repeated, RepeatOutcome.Avoided, RepeatOutcome.Avoided,
    )
    Pad {
        ShahCard {
            Caption(t("Markers on surface (16dp compact & 20dp large): Repeated · Avoided · Untested · Mixed", "العلامات على surface (16dp و20dp)"))
            Row(horizontalArrangement = Arrangement.spacedBy(ShahSpace.lg), verticalAlignment = Alignment.CenterVertically) {
                RepeatOutcome.entries.forEach { RepeatMarker(outcome = it, size = RepeatMarkerSize.Compact) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(ShahSpace.lg), verticalAlignment = Alignment.CenterVertically) {
                RepeatOutcome.entries.forEach { RepeatMarker(outcome = it, size = RepeatMarkerSize.Large) }
            }
            Caption(t("Compact RepeatTimeline (10 games; 5 + '+5' at fontScale >= 1.5)", "الخط الزمني المختصر (10 مباريات)"))
            RepeatTimeline(outcomes = sampleTimeline)
            Caption(t("RepeatTimelineRow helper (D1/D2 rows)", "صفوف هل تكرّر؟"))
            RepeatTimelineRow(
                outcome = RepeatOutcome.Avoided,
                title = t("Hanging pieces", "القطع المعلّقة"),
                statusLabel = repeatOutcomeLabel(RepeatOutcome.Avoided),
                detail = t("2 chances, both handled.", "فرصتان، تعاملت معهما جيداً."),
                onClick = {},
            )
            RepeatTimelineRow(
                outcome = RepeatOutcome.Repeated,
                title = t("Missed threats", "التهديدات الفائتة"),
                statusLabel = repeatOutcomeLabel(RepeatOutcome.Repeated),
                leadingDetailSlot = { MoveChip("23.Nxe5", quality = MoveQuality.Mistake, onClick = {}) },
                detail = t("ignored Qh4.", "تجاهلت Qh4."),
                onClick = {},
            )
            RepeatTimelineRow(
                outcome = RepeatOutcome.Mixed,
                title = t("Forks", "الشوكة"),
                statusLabel = repeatOutcomeLabel(RepeatOutcome.Mixed),
                detail = t("Repeated once, avoided twice.", "تكرّر مرة وتجنّبته مرتين."),
                onClick = {},
            )
            RepeatTimelineRow(
                outcome = RepeatOutcome.Untested,
                title = t("Two-move tactics", "تكتيك نقلتين"),
                statusLabel = repeatOutcomeLabel(RepeatOutcome.Untested),
                onClick = null,
            )
        }
    }
}

@ShahPreviews @Composable private fun PreviewStepHeaderProgress() = GalleryTheme { StepHeaderProgressSection() }
@ShahPreviews @Composable private fun PreviewMemoryChip() = GalleryTheme { MemoryChipSection() }
@ShahPreviews @Composable private fun PreviewRecallRating() = GalleryTheme { RecallRatingSection() }
@ShahPreviews @Composable private fun PreviewTrendChip() = GalleryTheme { TrendChipSection() }
@ShahPreviews @Composable private fun PreviewRepeatMarker() = GalleryTheme { RepeatMarkerSection() }

@Preview(name = "v0.2 · EN · 200% font", locale = "en", fontScale = 2f, widthDp = 412, heightDp = 2400, showBackground = true)
@Composable
private fun PreviewV02LargeFont() = GalleryTheme {
    Column(Modifier.verticalScroll(rememberScrollState())) {
        StepHeaderProgressSection()
        MemoryChipSection()
        RecallRatingSection()
        TrendChipSection()
        RepeatMarkerSection()
    }
}

@Preview(name = "Gallery · EN · 200% font", locale = "en", fontScale = 2f, widthDp = 412, heightDp = 1600, showBackground = true)
@Composable
private fun PreviewGalleryLargeFont() = GalleryTheme { Column(Modifier.verticalScroll(rememberScrollState())) { ButtonsSection(); CoachSection() } }

// ------------------------------------------------------------------------------------------------- v1.1 «المجلس»

/** Every v1.1 component (DESIGN-SYSTEM-DELTAS §1–2) in the current theme and language. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MajlisSection() {
    val c = ShahTheme.colors
    Column(verticalArrangement = Arrangement.spacedBy(ShahSpace.md)) {
        Pad {
            Caption(t("NadeemAvatar · 28 / 36 / 54 / 72 × idle · talking · thinking", "نديم · 28 / 36 / 54 / 72 × ساكت · يتكلّم · يفكّر"))
            NadeemState.entries.forEach { st ->
                Row(horizontalArrangement = Arrangement.spacedBy(ShahSpace.lg), verticalAlignment = Alignment.CenterVertically) {
                    listOf(ShahLayout.nadeemAvatarSmall, ShahLayout.nadeemAvatar, ShahLayout.nadeemAvatarLarge, ShahLayout.nadeemAvatarHero).forEach { size ->
                        NadeemAvatar(size = size, state = st)
                    }
                }
            }
            Caption(t("StatusChip", "شريحة الحالة"))
            Row(horizontalArrangement = Arrangement.spacedBy(ShahSpace.sm), verticalAlignment = Alignment.CenterVertically) {
                StatusChip(t("Match arrived", "وصلت مباراة"), dotColor = c.success, onClick = {})
                StatusChip(ltrIsolate("712"), icon = ShahIcons.Bolt)
                ShahIconButton(ShahIcons.Search, t("Search", "بحث"), {})
                ShahIconButton(ShahIcons.AnalysisBoard, t("Analysis board", "رقعة التحليل"), {})
            }
        }
        CoachLine(
            buildAnnotatedString {
                append(t("You lost yesterday vs karim_77 after a good start. It turned on ", "خسرت أمس ضد كريم_77 بعد ما كنت أحسن. انحسمت "))
                withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(t("move ", "بالنقلة ") + ltrIsolate("14")) }
                append(t(": the king left ", ": الملك ترك "))
                withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(ltrIsolate("f2")) }
                append(t(" unguarded.", " بلا حارس."))
            },
            kicker = t("Nadeem", "نديم"),
            state = NadeemState.Talking,
            modifier = Modifier.padding(horizontal = ShahLayout.screenPadding),
        )
        CoachLine(
            buildAnnotatedString { append(t("Thinking about your last game…", "أفكّر بمباراتك الأخيرة…")) },
            kicker = t("Nadeem · your games", "نديم · مبارياتك"),
            avatarSize = ShahLayout.nadeemAvatar,
            state = NadeemState.Thinking,
            maxLines = 2,
            modifier = Modifier.padding(horizontal = ShahLayout.screenPadding),
        )
        Pad {
            Caption(t("mqText (verdict text colours on coachSurface)", "ألوان نص التصنيف"))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(ShahSpace.md)) {
                MoveQuality.entries.forEach { q -> Text(q.label(), style = ShahTheme.type.label, color = c.mqText(q)) }
            }
            Caption(t("Board: danger arrow, short arrow (d7–d6), clamped h8 badge, pulse on f2", "رقعة: سهم خطر، سهم قصير، شارة h8 داخل الرقعة، نبض على f2"))
            val s = remember { Samples.majlisBoardState() }
            ChessBoard(s, Modifier.fillMaxWidth(), decorations = Samples.majlisDecorations, inset = true)
        }
        Pad { Caption(t("RailTile (board · icon)", "بطاقات الشريط")) }
        Row(
            Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = ShahLayout.screenPadding),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            RailTile(
                title = t("The exposed f2", "f2 المكشوف"),
                onClick = {},
                kicker = t("Your recurring opponent", "خصمك المتكرر"),
                subtitle = t("Came back 3 times · you broke it twice", "رجع 3 مرات · كسرته مرتين"),
                board = BoardPosition.fromPosition(Samples.positionAfter(7)),
                decorations = BoardDecorations(pulse = io.miro.shah.core.chess.Squares.sq("f2")),
                footer = { PowerBarSample(alive = 2) },
            )
            RailTile(
                title = t("The fork", "شوكة الحصان"),
                onClick = {},
                kicker = t("Course · tactics", "كورس · التكتيك"),
                subtitle = t("Lesson 1 of 6", "الدرس 1 من 6"),
                icon = ShahIcons.Ladder,
            )
        }
        Column {
            GameRow(
                title = t("Loss vs karim_77 ", "خسارة ضد كريم_77 ") + ltrIsolate("(731)"),
                subtitle = t("Italian · 10+5 · yesterday", "الإيطالية · ") + ltrIsolate("10+5") + t("", " · أمس"),
                result = GameResultKind.Loss,
                onClick = {},
                trailing = "84.5",
                badges = { MiniCounts(listOf(MoveQuality.Blunder to 1, MoveQuality.Mistake to 1, MoveQuality.Miss to 1)) },
            )
            GameRow(
                title = t("Win vs Omar_KSA ", "فوز ضد Omar_KSA ") + ltrIsolate("(704)"),
                subtitle = t("Sicilian · Bb5+ · Sunday", "الصقلية · ") + ltrIsolate("Bb5+") + t("", " · الأحد"),
                result = GameResultKind.Win,
                onClick = {},
                trailing = "88.1",
            )
            GameRow(
                title = t("Draw vs Zaid_99 ", "تعادل ضد Zaid_99 ") + ltrIsolate("(745)"),
                subtitle = t("London System · Saturday", "نظام لندن · السبت"),
                result = GameResultKind.Draw,
                onClick = {},
                trailing = "79.3",
            )
        }
        var tab by remember { mutableIntStateOf(0) }
        Box(Modifier.fillMaxWidth().padding(top = ShahLayout.navFabRaise)) {
            ShahBottomNav(
                start = listOf(
                    BottomNavItem(t("Majlis", "المجلس"), ShahIcons.Home, tab == 0) { tab = 0 },
                    BottomNavItem(t("Play", "العب"), ShahIcons.Knight, tab == 1) { tab = 1 },
                ),
                end = listOf(
                    BottomNavItem(t("Learn", "تعلّم"), ShahIcons.Ladder, tab == 3) { tab = 3 },
                    BottomNavItem(t("Openings", "افتتاحيات"), ShahIcons.Branch, tab == 4) { tab = 4 },
                ),
                centreLabel = t("Nadeem", "نديم"),
                onCentre = { tab = 2 },
                centreSelected = tab == 2,
            )
        }
    }
}

@Composable
private fun PowerBarSample(alive: Int) {
    val c = ShahTheme.colors
    Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        repeat(3) { i ->
            Box(Modifier.width(22.dp).height(6.dp).background(if (i < alive) c.danger else c.surfaceSunken, androidx.compose.foundation.shape.RoundedCornerShape(3.dp)))
        }
    }
}

@Composable
private fun MiniCounts(counts: List<Pair<MoveQuality, Int>>) {
    Row(horizontalArrangement = Arrangement.spacedBy(ShahSpace.sm), verticalAlignment = Alignment.CenterVertically) {
        counts.forEach { (q, n) ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                MoveQualityBadge(q, size = io.miro.shah.core.designsystem.BadgeTokens.miniSize)
                Text(ltrIsolate(n.toString()), style = ShahTheme.type.caption, color = ShahTheme.colors.textSecondary)
            }
        }
    }
}

@ShahPreviews @Composable private fun PreviewMajlis() = GalleryTheme { MajlisSection() }
