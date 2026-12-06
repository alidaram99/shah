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
import io.miro.shah.core.designsystem.icons.ShahIcons
import io.miro.shah.core.designsystem.label
import io.miro.shah.core.designsystem.ltrIsolate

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

@Preview(name = "Gallery · EN · 200% font", locale = "en", fontScale = 2f, widthDp = 412, heightDp = 1600, showBackground = true)
@Composable
private fun PreviewGalleryLargeFont() = GalleryTheme { Column(Modifier.verticalScroll(rememberScrollState())) { ButtonsSection(); CoachSection() } }
