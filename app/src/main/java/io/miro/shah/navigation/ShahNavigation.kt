package io.miro.shah.navigation

import android.os.Bundle
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.platform.LocalContext
import androidx.navigation.NavHostController
import androidx.navigation.NavBackStackEntry
import io.miro.shah.core.coach.agent.CoachAttachment
import io.miro.shah.core.coach.template.TemplateCoach
import io.miro.shah.core.designsystem.board.BoardPosition
import io.miro.shah.feature.games.GamesScreen
import io.miro.shah.feature.games.GamesViewModel
import io.miro.shah.core.data.learning.NemesisState
import io.miro.shah.core.data.library.ExampleGame
import io.miro.shah.feature.library.AnalysisBoardScreen
import io.miro.shah.feature.library.AnalysisBoardViewModel
import io.miro.shah.feature.library.FenCheck
import io.miro.shah.feature.library.FenInput
import io.miro.shah.feature.library.LibraryScreen
import io.miro.shah.feature.library.LibraryViewModel
import io.miro.shah.feature.library.PgnImportScreen
import io.miro.shah.feature.library.PgnImportViewModel
import io.miro.shah.feature.library.ShahLibraryPorts
import io.miro.shah.feature.me.MeScreen
import io.miro.shah.feature.me.MilestonesSection
import io.miro.shah.feature.me.MeViewModel
import io.miro.shah.feature.memory.MemoryActions
import io.miro.shah.feature.memory.MemoryEntryCard
import io.miro.shah.feature.memory.MemoryScreen
import io.miro.shah.feature.memory.MemoryViewModel
import io.miro.shah.feature.memory.PatternDetailScreen
import io.miro.shah.feature.memory.PatternDetailViewModel
import io.miro.shah.feature.review.RepeatCardViewModel
import io.miro.shah.core.chess.Side
import io.miro.shah.core.sources.chesscom.ChessComClient
import io.miro.shah.feature.play.OpponentShadowsSection
import io.miro.shah.feature.play.PlayScreen
import io.miro.shah.feature.play.ShadowOpponent
import io.miro.shah.feature.play.rememberSavedShadows
import io.miro.shah.feature.prep.PrepArchive
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import io.miro.shah.sound.PlaySoundEffect
import io.miro.shah.sound.PuzzleSoundEffect
import io.miro.shah.sound.ReviewSoundEffect
import io.miro.shah.feature.play.PlayViewModel
import io.miro.shah.feature.puzzles.PuzzleScreen
import io.miro.shah.feature.puzzles.PuzzleHub
import io.miro.shah.feature.puzzles.PuzzleMode
import io.miro.shah.feature.puzzles.PuzzleViewModel
import io.miro.shah.feature.review.ReviewScreen
import io.miro.shah.feature.review.ReviewViewModel
import io.miro.shah.feature.today.MomentKey
import io.miro.shah.feature.today.MomentTrainerScreen
import io.miro.shah.feature.today.MomentTrainerViewModel
import io.miro.shah.core.designsystem.components.BottomNavItem
import io.miro.shah.core.designsystem.components.ShahBottomNav
import io.miro.shah.feature.learn.LearnHub
import io.miro.shah.feature.mastergames.MasterGameStudyScreen
import io.miro.shah.feature.mastergames.MasterGameStudyViewModel
import io.miro.shah.feature.mastergames.MasterGamesScreen
import io.miro.shah.feature.mastergames.MasterGamesViewModel
import io.miro.shah.feature.prep.OpponentPrepScreen
import io.miro.shah.feature.majlis.GamePracticeHub
import io.miro.shah.feature.majlis.OpeningsHub
import io.miro.shah.feature.majlis.PlayHub
import io.miro.shah.feature.majlis.HubsViewModel
import io.miro.shah.feature.majlis.LearnActions
import io.miro.shah.feature.learn.CourseItemKind
import io.miro.shah.feature.learn.CourseItem
import io.miro.shah.feature.learn.PersonalCourseScreen
import io.miro.shah.feature.learn.PersonalCourseViewModel
import io.miro.shah.feature.puzzles.PuzzleFilter
import io.miro.shah.feature.learn.LearnLadder
import io.miro.shah.feature.learn.OpeningLibraryLink
import io.miro.shah.feature.learn.OpeningLibraryScreen
import io.miro.shah.feature.learn.LearnViewModel
import io.miro.shah.feature.learn.LessonScreen
import io.miro.shah.feature.learn.LessonViewModel
import io.miro.shah.feature.learn.lessonViewModelFactory
import io.miro.shah.feature.majlis.OpeningsActions
import io.miro.shah.feature.majlis.PlayActions
import io.miro.shah.feature.play.PlaySettings
import io.miro.shah.feature.practice.CardReviewScreen
import io.miro.shah.feature.practice.CardReviewViewModel
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import io.miro.shah.settings.AppPrefs
import io.miro.shah.settings.PositionPreview
import io.miro.shah.settings.ShellPage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavType
import androidx.navigation.compose.*
import androidx.navigation.navArgument
import io.miro.shah.AppContainer
import io.miro.shah.core.designsystem.ShahLayout
import io.miro.shah.feature.progress.ProgressCard
import io.miro.shah.feature.progress.ProgressSection
import io.miro.shah.R
import io.miro.shah.core.designsystem.icons.ShahIcons
import io.miro.shah.onboarding.OnboardingHost
import io.miro.shah.onboarding.OnboardingMode
import io.miro.shah.onboarding.OnboardingViewModel
import io.miro.shah.settings.SettingsPage
import io.miro.shah.settings.SettingsScreen
import io.miro.shah.feature.report.ReportScreen
import io.miro.shah.feature.report.ReportViewModel
import io.miro.shah.update.UpdateSheet
import io.miro.shah.update.InstalledUpdateNotes
import io.miro.shah.core.coach.voice.SpeechLanguage

import io.miro.shah.feature.repertoire.RepertoireScreen
import io.miro.shah.feature.repertoire.RepertoireDrill
import io.miro.shah.feature.repertoire.RepertoireEditor
import io.miro.shah.feature.repertoire.repertoireLines
import io.miro.shah.core.data.learning.RepertoireLine

private data class Tab(val route: String, val label: Int, val icon: androidx.compose.ui.graphics.vector.ImageVector)

/** Screens that show the bottom navigation (tab roots and their light companions); full-screen flows hide it. */
private val NAV_VISIBLE = setOf(
    ShellRoutes.HOME, ShellRoutes.PLAY_HUB, ShellRoutes.LEARN, ShellRoutes.OPENINGS,
    ShellRoutes.ME, ShellRoutes.GAMES, ShellRoutes.FILTERED_GAMES, ShellRoutes.MEMORY,
)

@Composable
fun ShahNavigation(container: AppContainer, launchLink: String?, onLinkHandled: () -> Unit) {
    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    // Navigation v2: المجلس · العب · (نديم) · تعلّم · افتتاحيات. Start = the first two, end = the last two (RTL-aware).
    val startTabs = remember {
        listOf(Tab(ShellRoutes.HOME, R.string.tab_majlis, ShahIcons.Home), Tab(ShellRoutes.PLAY_HUB, R.string.tab_play, ShahIcons.Knight))
    }
    val endTabs = remember {
        listOf(Tab(ShellRoutes.LEARN, R.string.tab_learn, ShahIcons.Ladder), Tab(ShellRoutes.OPENINGS, R.string.tab_openings, ShahIcons.Branch))
    }
    val destination = entry?.destination?.route
    // The tab a screen belongs to (for the selected pill); Me, games and memory live under the home.
    val selectedTab = ShellRoutes.tabOf(destination, nav.previousBackStackEntry?.destination?.route)
    val atRoot = destination in NAV_VISIBLE
    val back: () -> Unit = { nav.popBackStack() }
    val openPlay: () -> Unit = { nav.navigate(ShellRoutes.PLAY) }
    val openImport: () -> Unit = { nav.navigate(SettingsPage.IMPORT.route) }
    // A game opens on its report; a moment of a game (a ply) opens the review at that move.
    val openReview: (String, Int?) -> Unit = { id, ply -> nav.navigate(ShellRoutes.game(id, ply)) }
    val openMoment: (MomentKey) -> Unit = { nav.navigate(ShellRoutes.moment(it)) }
    val memoryActions = MemoryActions(
        onBack = back, onOpenPattern = { nav.navigate(ShellRoutes.memoryPattern(it)) }, onOpenGame = openReview,
        onPractise = { theme -> nav.navigate(ShellRoutes.puzzles(theme)) }, onReviewNow = { nav.navigate(ShellRoutes.PRACTICE) },
        onAddGames = { nav.navigate(ShellRoutes.LIBRARY) }, onBackup = { nav.navigate(SettingsPage.BACKUP.route) },
        onFaceNemesis = { nav.navigate(ShellRoutes.play(it)) },
    )
    val openPuzzles: (String?, Int?, Int?) -> Unit = { theme, min, max ->
        nav.navigate(ShellRoutes.puzzles(theme, min, max))
    }
    val start = rememberSaveable { if (container.settings.current.onboardingDone) ShellRoutes.HOME else "onboarding" }
    val prefs by container.settings.prefs.collectAsStateWithLifecycle()
    // The centre Nadeem button opens the coach with the context of where he is (the home's deciding moment, if any).
    var homeContext by remember { mutableStateOf<CoachAttachment?>(null) }
    val coachSheet = remember { CoachSheetState() }
    val openCoach: (CoachAttachment?, String?) -> Unit = { attachment, prompt ->
        coachSheet.open(CoachRequest(attachment, prompt, screen = tabLabel(selectedTab)))
    }
    LaunchedEffect(entry, prefs.onboardingDone, launchLink) {
        if (entry != null && entry?.destination?.route != "onboarding" && prefs.onboardingDone && launchLink != null) {
            val coachAttachment = ShellRoutes.externalCoach(launchLink)
            if (coachAttachment != null) {
                openCoach(coachAttachment, null)
            } else {
                // singleTop: a PGN opened while the import screen is already showing must not stack a second, empty one.
                ShellRoutes.externalRoute(launchLink)?.let { nav.navigate(it) { launchSingleTop = true } }
            }
            onLinkHandled()
        }
    }
    val openNadeem: () -> Unit = {
        val ctx = homeContext.takeIf { destination == ShellRoutes.HOME }
        openCoach(ctx, null)
    }
    @Composable fun items(list: List<Tab>) = list.map { tab ->
        BottomNavItem(
            label = stringResource(tab.label), icon = tab.icon, selected = selectedTab == tab.route,
            // Re-tapping the current tab pops it to its root.
            onClick = { if (selectedTab == tab.route) { if (destination != tab.route) nav.popBackStack(tab.route, inclusive = false) } else nav.openTab(tab.route) },
        )
    }
    Scaffold(bottomBar = {
        if (atRoot) ShahBottomNav(
            start = items(startTabs), end = items(endTabs), centreLabel = stringResource(R.string.tab_nadeem),
            onCentre = openNadeem, centreSelected = coachSheet.isOpen,
        )
    }) { padding ->
        NavHost(nav, start, modifier = Modifier.padding(padding).consumeWindowInsets(padding)) {
            composable("onboarding") {
                val vm = viewModel { OnboardingViewModel(container, OnboardingMode.FIRST_RUN) }
                OnboardingHost(vm) {
                    nav.navigate(ShellRoutes.HOME) { popUpTo("onboarding") { inclusive = true } }
                }
            }
            composable(ShellRoutes.HOME) {
                val pendingNotes by container.updater.whatsNew.collectAsStateWithLifecycle()
                val updateNotes: (@Composable () -> Unit)? =
                    if (pendingNotes != null) ({ InstalledUpdateNotes(container.updater) }) else null
                MajlisRoute(container, nav, openReview, openPuzzles, updateNotes) { homeContext = it }
            }
            composable(ShellRoutes.PLAY_HUB) {
                val savedShadows = rememberSavedShadows(container)
                PlayHub(
                    viewModel(factory = HubsViewModel.factory(container.data)),
                    PlayActions(
                        playLevel = { nav.navigate(ShellRoutes.playLevel(it)) },
                        playFrom = { fen, level -> nav.navigate(ShellRoutes.playFrom(fen, level)) },
                        puzzles = { openPuzzles(it, null, null) },
                        openGame = { openReview(it, null) },
                        addGames = { nav.navigate(ShellRoutes.LIBRARY) },
                        playNemesis = { nav.navigate(ShellRoutes.play(it)) },
                    ),
                    shadows = {
                        OpponentShadowsSection(
                            items = savedShadows,
                            onSelectShadow = { username -> nav.navigate(ShellRoutes.playShadow(username)) },
                            onOpenPrep = { nav.navigate(ShellRoutes.prep()) },
                            modifier = Modifier.padding(horizontal = ShahLayout.screenPadding),
                            showEmptyCard = true,
                        )
                    },
                ) { ProgressCard(container.progress, ProgressSection.PUZZLES, nav::openSkillPractice, Modifier.padding(horizontal = ShahLayout.screenPadding)) }
            }
            composable(ShellRoutes.LEARN) {
                LearnHub(
                    container, viewModel(factory = PersonalCourseViewModel.factory(container)),
                    nadeem = { nav.navigate(ShellRoutes.NADEEM_COURSES) },
                    courses = { nav.navigate(ShellRoutes.CURRICULUM) },
                    openings = { nav.navigate(ShellRoutes.LEARN_OPENINGS) },
                    puzzles = { openPuzzles(null, null, null) },
                    prep = { nav.navigate(ShellRoutes.prep()) },
                    masterGames = { nav.navigate(ShellRoutes.MASTER_GAMES) },
                    ownGames = { nav.navigate(ShellRoutes.GAME_PRACTICE) },
                )
            }
            composable(ShellRoutes.MASTER_GAMES) {
                MasterGamesScreen(
                    viewModel = viewModel(factory = MasterGamesViewModel.factory(container.data.masterGames)),
                    onBack = back,
                    onOpenGame = { gameId -> nav.navigate(ShellRoutes.masterGame(gameId)) },
                )
            }
            composable(
                ShellRoutes.MASTER_GAME,
                arguments = listOf(navArgument("gameId") { type = NavType.StringType }),
            ) { entry ->
                val gameId = requireNotNull(entry.arguments.text("gameId"))
                MasterGameStudyScreen(
                    viewModel = viewModel(
                        key = "master-game-$gameId",
                        factory = MasterGameStudyViewModel.factory(gameId, container.data.masterGames),
                    ),
                    onBack = back,
                )
            }
            composable(ShellRoutes.NADEEM_COURSES) { courseEntry ->
                NadeemCourses(container, nav, courseEntry, back)
            }
            composable(ShellRoutes.NADEEM_HISTORY, arguments = listOf(navArgument("number") { type = NavType.IntType })) {
                NadeemCourses(container, nav, it, back, it.arguments?.getInt("number"))
            }
            composable(ShellRoutes.CURRICULUM) {
                ShellPage(R.string.learn_ladder_title, back) {
                    LearnLadder(
                        viewModel(factory = LearnViewModel.factory(container.data, container.courses)),
                        openLesson = { nav.navigate(ShellRoutes.lesson(it)) },
                        openGame = openReview,
                    )
                    ProgressCard(container.progress, ProgressSection.TRACKS, nav::openSkillPractice)
                }
            }
            composable(ShellRoutes.PREP, arguments = optionalStrings(listOf("opponent"))) {
                OpponentPrepScreen(
                    container = container,
                    opponent = it.arguments.text("opponent"),
                    back = back,
                    playShadow = { username, yourSide, rating, lineUci ->
                        nav.navigate(ShellRoutes.playShadow(username, yourSide, rating, lineUci))
                    },
                ) { id ->
                    nav.navigate(ShellRoutes.repertoireDrill(id))
                }
            }
            composable(ShellRoutes.GAME_PRACTICE) {
                GamePracticeHub(viewModel(factory = HubsViewModel.factory(container.data)), LearnActions(
                    openMoment = openMoment, review = { nav.navigate(ShellRoutes.PRACTICE) },
                    pattern = { nav.navigate(ShellRoutes.memoryPattern(it)) }, puzzles = { openPuzzles(it, null, null) },
                    memory = { nav.navigate(ShellRoutes.MEMORY) }, addGames = { nav.navigate(ShellRoutes.LIBRARY) },
                ), back)
            }
            composable(ShellRoutes.LESSON, arguments = listOf(navArgument("lessonId") { type = NavType.StringType }) +
                optionalStrings(listOf(ShellRoutes.COURSE_ITEM_ARG))) {
                val id = requireNotNull(it.arguments.text("lessonId"))
                var draft by remember(id) { mutableStateOf<RepertoireLine?>(null) }
                val arabic = io.miro.shah.feature.today.isArabicUi()
                val lessonLines by produceState<Map<Int, RepertoireLine>>(emptyMap(), id, arabic) {
                    if (id.startsWith("OL.")) {
                        value = io.miro.shah.feature.repertoire.repertoireResult {
                            container.courses.catalog().lesson(id)?.repertoireLines(arabic).orEmpty()
                        }.getOrDefault(emptyMap())
                    }
                }
                draft?.let { line ->
                    RepertoireEditor(line, container.repertoire, onDrill = { lineId ->
                        nav.navigate(ShellRoutes.repertoireDrill(lineId))
                    }) { draft = null }
                }
                val courseToken = it.arguments.text(ShellRoutes.COURSE_ITEM_ARG)
                val lesson: LessonViewModel = viewModel(key = "lesson-$id", factory = lessonViewModelFactory(
                    id, container.data, container.courses, container.engine, replayFromStart = courseToken == COURSE_REPLAY,
                ))
                val leaveLesson: () -> Unit = {
                    if (courseToken == null && !id.startsWith("OL.")) back()
                    else lesson.afterCompletionSaved { if (nav.currentBackStackEntry == it) back() }
                }
                BackHandler(enabled = courseToken != null || id.startsWith("OL."), onBack = leaveLesson)
                LessonScreen(
                    saveOpeningLine = { index ->
                        lessonLines[index]?.let { line ->
                            TextButton({ draft = line }) { Text(stringResource(R.string.rep_save)) }
                        }
                    },
                    vm = lesson,
                    onBack = leaveLesson,
                    // The next lesson takes this one's place, so back always returns to the path.
                    openLesson = { next ->
                        lesson.afterCompletionSaved {
                            if (nav.currentBackStackEntry == it) {
                                nav.navigate(ShellRoutes.lesson(next)) { popUpTo(ShellRoutes.LESSON) { inclusive = true } }
                            }
                        }
                    },
                    nextInCourse = courseAdvance(container, nav, it),
                )
            }
            composable(ShellRoutes.REPERTOIRE) {
                RepertoireScreen(container.repertoire, back) { id ->
                    nav.navigate(ShellRoutes.repertoireDrill(id))
                }
            }
            composable(ShellRoutes.REPERTOIRE_DRILL, arguments = optionalStrings(listOf(ShellRoutes.REPERTOIRE_LINE_ARG))) {
                RepertoireDrill(container.repertoire, container.engine, it.arguments.text(ShellRoutes.REPERTOIRE_LINE_ARG), back) {
                    nav.navigate(ShellRoutes.REPERTOIRE)
                }
            }
            composable("${ShellRoutes.OPENING_LIBRARY}?courseId={courseId}", arguments = optionalStrings(listOf("courseId"))) { entry ->
                OpeningLibraryScreen(
                    container.courses, container.data.lessons, entry.arguments.text("courseId"),
                    onBack = back,
                    openCourse = { nav.navigate("${ShellRoutes.OPENING_LIBRARY}?courseId=${android.net.Uri.encode(it)}") },
                    openLesson = { id -> nav.navigate(ShellRoutes.lesson(id)) },
                )
            }
            listOf(ShellRoutes.OPENINGS, ShellRoutes.LEARN_OPENINGS).forEach { route -> composable(route) {
                OpeningsHub(viewModel(factory = HubsViewModel.factory(container.data)), OpeningsActions(
                    openGames = { opening, color -> nav.navigate(ShellRoutes.games(io.miro.shah.feature.me.MeGameFilter(opening = opening, color = color))) },
                    board = { nav.navigate(ShellRoutes.board(io.miro.shah.core.chess.Position.START_FEN)) },
                    importGames = { nav.navigate(ShellRoutes.LIBRARY) },
                ), openingLibrary = {
                    io.miro.shah.core.designsystem.components.ShahListRow(
                        stringResource(R.string.rep_title),
                        modifier = Modifier.padding(horizontal = ShahLayout.screenPadding),
                        leadingIcon = ShahIcons.Branch,
                        onClick = { nav.navigate(ShellRoutes.REPERTOIRE) },
                    )
                    OpeningLibraryLink { nav.navigate(ShellRoutes.OPENING_LIBRARY) }
                }, onBack = back.takeIf { route == ShellRoutes.LEARN_OPENINGS }) {
                    ProgressCard(container.progress, ProgressSection.OPENINGS, nav::openSkillPractice, Modifier.padding(horizontal = ShahLayout.screenPadding))
                }
            } }
            composable(ShellRoutes.PRACTICE) {
                CardReviewScreen(
                    viewModel(factory = CardReviewViewModel.factory(container.data, container.engine, container.courses)), onBack = back,
                    onTrainMoments = { nav.navigate(ShellRoutes.MOMENTS_NEXT) { popUpTo(ShellRoutes.PRACTICE) { inclusive = true } } },
                    onPuzzles = { nav.navigate(ShellRoutes.puzzles()) },
                )
            }
            composable(ShellRoutes.MOMENTS_NEXT) { NextMomentResolver(container, nav) }
            composable(ShellRoutes.PLAY_FROM, arguments = fenArgument() + optionalStrings(listOf("level"))) {
                val fen = requireNotNull(it.arguments.text("fen"))
                val level = ShellRoutes.engineLevel(it.arguments.text("level"))
                val play: PlayViewModel = viewModel(factory = PlayViewModel.factory(container.data, container.engine))
                LaunchedEffect(play, fen) {
                    val side = runCatching { io.miro.shah.core.chess.Position.fromFen(fen).sideToMove }.getOrNull()
                    if (side != null) play.configure(
                        if (level != null) PlaySettings(color = side, startFen = fen, level = level) else PlaySettings(color = side, startFen = fen))
                }
                PlaySoundEffect(play.state, { container.settings.current.sounds }, container.boardSounds)
                PlayScreen(play, onReviewGame = { openReview(it, null) }, onBack = back)
            }
            composable(ShellRoutes.MOMENT, arguments = listOf(
                navArgument("gameId") { type = NavType.StringType },
                navArgument("ply") { type = NavType.IntType },
            ) + optionalStrings(listOf(ShellRoutes.COURSE_ITEM_ARG))) {
                val args = requireNotNull(it.arguments)
                val startMoment = MomentKey(requireNotNull(args.getString("gameId")), args.getInt("ply"))
                MomentTrainerScreen(
                    viewModel(factory = MomentTrainerViewModel.factory(container.data,
                        container.engine, container::effectiveCoachSettings, startMoment, container.coach)),
                    onBack = back,
                    onOpenGame = openReview,
                    onOpenPuzzles = openPuzzles,
                    nextInCourse = courseAdvance(container, nav, it),
                )
            }
            listOf(ShellRoutes.GAMES, ShellRoutes.FILTERED_GAMES).forEach { route ->
                val filtered = route == ShellRoutes.FILTERED_GAMES
                composable(route, arguments = if (filtered) optionalStrings(ShellRoutes.gamesArgs) else emptyList()) {
                    val initial = if (filtered) ShellRoutes.gamesFilter(it.arguments::text) else null
                    val scope = rememberCoroutineScope()
                    GamesScreen(
                        viewModel(factory = GamesViewModel.factory(container.data, initial, container.app)),
                        onOpenGame = { id -> openReview(id, null) },
                        onPlay = openPlay,
                        onAddGames = { nav.navigate(ShellRoutes.LIBRARY) },
                        onExample = {
                            scope.launch {
                                val key = runCatching { ExampleGame.ensure(container.data.db) }.getOrNull()
                                if (key != null) openReview(key, null)
                            }
                        },
                    )
                }
            }
            composable(ShellRoutes.ME) {
                MeScreen(
                    viewModel(factory = MeViewModel.factory(container.data)),
                    onOpenGames = { nav.openTab(ShellRoutes.games(it), restore = false) },
                    onOpenMoment = openMoment,
                    onOpenPuzzles = { openPuzzles(it, null, null) },
                    onAskCoach = { openCoach(null, it) },
                    onOpenSettings = { nav.navigate(SettingsPage.MAIN.route) },
                    onImportHistory = openImport,
                    progress = { ProgressCard(container.progress, ProgressSection.ALL, nav::openSkillPractice) },
                    milestones = { MilestonesSection(container.data.milestones, container.courses) },
                    memoryEntry = {
                        MemoryEntryCard(viewModel(factory = MemoryViewModel.factory(container.data)), onOpen = { nav.navigate(ShellRoutes.MEMORY) })
                    },
                    onFaceNemesis = { nav.navigate(ShellRoutes.play(it)) },
                    onOpenPattern = { nav.navigate(ShellRoutes.memoryPattern(it)) },
                )
            }
            composable(ShellRoutes.MEMORY) {
                MemoryScreen(viewModel(factory = MemoryViewModel.factory(container.data)), memoryActions)
            }
            composable(ShellRoutes.MEMORY_PATTERN, arguments = listOf(navArgument("key") { type = NavType.StringType })) {
                val key = requireNotNull(it.arguments.text("key"))
                PatternDetailScreen(viewModel(key = "memory-pattern-$key", factory = PatternDetailViewModel.factory(key, container.data)), key, memoryActions)
            }
            // Nadeem is a sheet. These routes only exist for links (shah://coach?fen=…): they open the sheet over what is
            // below them and leave the back stack.
            listOf(ShellRoutes.COACH, ShellRoutes.COACH_PUSHED, ShellRoutes.COACH_POSITION).forEach { route ->
                val arguments = when (route) {
                    ShellRoutes.COACH_POSITION -> fenArgument() + optionalStrings(ShellRoutes.coachArgs)
                    ShellRoutes.COACH_PUSHED -> optionalStrings(listOf("prompt"))
                    else -> emptyList()
                }
                composable(route, arguments = arguments) {
                    val attachment = ShellRoutes.attachment(it.arguments::text)
                    val prompt = it.arguments.text("prompt")
                    LaunchedEffect(Unit) {
                        openCoach(attachment, prompt)
                        nav.popBackStack()
                    }
                }
            }
            composable(ShellRoutes.REPORT, arguments = listOf(navArgument("gameId") { type = NavType.StringType })) {
                val id = requireNotNull(it.arguments.text("gameId"))
                val config = container.effectiveCoachSettings()
                ReportScreen(
                    viewModel(key = "report-$id", factory = ReportViewModel.factory(id, container.data, TemplateCoach(config.language, config.dialect))),
                    openReview = { ply -> nav.navigate(ShellRoutes.review(id, ply)) },
                    onBack = back,
                )
            }
            composable(ShellRoutes.REVIEW, arguments = listOf(
                navArgument("gameId") { type = NavType.StringType },
            ) + optionalStrings(listOf("ply"))) {
                val id = requireNotNull(it.arguments.text("gameId"))
                val ply = ShellRoutes.ply(it.arguments.text("ply"))
                val config = container.effectiveCoachSettings()
                val vm: ReviewViewModel = viewModel(factory = ReviewViewModel.factory(id, container.data,
                    container.engine, TemplateCoach(config.language, config.dialect), ply, container.voice,
                    voiceSettings = { container.coachSettings.current.voice },
                    speechLanguage = { SpeechLanguage.from(container.effectiveCoachSettings().language) }))
                ReviewSoundEffect(vm.state, { container.settings.current.sounds }, container.boardSounds)
                val scope = rememberCoroutineScope()
                val context = LocalContext.current
                val momentUnavailable = stringResource(R.string.nav_moment_unavailable)
                ReviewScreen(
                    vm,
                    onBack = back,
                    showEvalNumber = prefs.showEvalNumber,
                    repertoire = container.repertoire,
                    repeatCard = viewModel(key = "repeat-$id", factory = RepeatCardViewModel.factory(id, container.data)),
                    onOpenPuzzles = { theme -> openPuzzles(theme, null, null) },
                    onTrainMoment = { momentId ->
                        scope.launch {
                            val moment = try {
                                container.data.db.analyses().moment(momentId)
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Exception) {
                                null
                            }
                            if (nav.currentBackStackEntry == it) {
                                if (moment != null) openMoment(MomentKey(moment.gameKey, moment.ply))
                                else Toast.makeText(context, momentUnavailable, Toast.LENGTH_SHORT).show()
                            }
                        }
                    },
                )
            }
            composable(ShellRoutes.PLAY_LEVEL, arguments = listOf(navArgument("level") { type = NavType.IntType })) {
                val level = (it.arguments?.getInt("level") ?: PlaySettings().level).coerceIn(1, 10)
                val play: PlayViewModel = viewModel(factory = PlayViewModel.factory(container.data, container.engine))
                val savedShadows = rememberSavedShadows(container)
                val activeNemeses = rememberActiveNemeses(container)
                val scope = rememberCoroutineScope()
                val context = LocalContext.current
                // Once per entry: a later change on the setup screen survives rotation.
                var applied by rememberSaveable { mutableStateOf(false) }
                LaunchedEffect(play) { if (!applied) { play.configure(play.state.value.settings.withLevel(level)); applied = true } }
                PlaySoundEffect(play.state, { container.settings.current.sounds }, container.boardSounds)
                PlayScreen(
                    viewModel = play,
                    onReviewGame = { openReview(it, null) },
                    onBack = back,
                    savedShadows = savedShadows,
                    onSelectSavedShadow = { username ->
                        scope.launch { selectCachedShadow(container, context.cacheDir, play, username) }
                    },
                    activeNemeses = activeNemeses,
                )
            }
            composable(ShellRoutes.PLAY_ROUTE, arguments = optionalStrings(listOf(ShellRoutes.NEMESIS_ARG))) { entry ->
                val nemesisArg = entry.arguments.text(ShellRoutes.NEMESIS_ARG)?.takeIf { it.isNotBlank() }
                val play: PlayViewModel = viewModel(factory = PlayViewModel.factory(container.data, container.engine))
                val savedShadows = rememberSavedShadows(container)
                val activeNemeses = rememberActiveNemeses(container)
                val scope = rememberCoroutineScope()
                val context = LocalContext.current
                var applied by rememberSaveable(nemesisArg) { mutableStateOf(false) }
                LaunchedEffect(play, nemesisArg) {
                    if (!applied && nemesisArg != null) {
                        play.selectNemesis(nemesisArg)
                        applied = true
                    }
                }
                PlaySoundEffect(play.state, { container.settings.current.sounds }, container.boardSounds)
                PlayScreen(
                    viewModel = play,
                    onReviewGame = { openReview(it, null) },
                    onBack = back,
                    savedShadows = savedShadows,
                    onSelectSavedShadow = { username ->
                        scope.launch { selectCachedShadow(container, context.cacheDir, play, username) }
                    },
                    activeNemeses = activeNemeses,
                )
            }
            composable(
                ShellRoutes.PLAY_SHADOW,
                arguments = listOf(navArgument("opponent") { type = NavType.StringType }) +
                    optionalStrings(listOf("side", "rating", "lineUci")),
            ) { entry ->
                val opponent = requireNotNull(entry.arguments.text("opponent"))
                val yourSide = Side.entries.firstOrNull { it.name == entry.arguments.text("side") }
                val rating = entry.arguments.text("rating")?.toIntOrNull()
                val lineUci = remember(entry) { ShellRoutes.unpack(entry.arguments.text("lineUci")) }
                val play: PlayViewModel = viewModel(factory = PlayViewModel.factory(container.data, container.engine))
                val savedShadows = rememberSavedShadows(container)
                val scope = rememberCoroutineScope()
                val context = LocalContext.current
                var applied by rememberSaveable(opponent, yourSide, rating, lineUci) { mutableStateOf(false) }
                LaunchedEffect(play, opponent, yourSide, rating, lineUci) {
                    if (!applied) {
                        selectCachedShadow(
                            container = container,
                            cacheDir = context.cacheDir,
                            play = play,
                            username = opponent,
                            yourSide = yourSide,
                            profileRating = rating,
                            startLineUci = lineUci,
                        )
                        applied = true
                    }
                }
                PlaySoundEffect(play.state, { container.settings.current.sounds }, container.boardSounds)
                PlayScreen(
                    viewModel = play,
                    onReviewGame = { openReview(it, null) },
                    onBack = back,
                    savedShadows = savedShadows,
                    onSelectSavedShadow = { username ->
                        scope.launch { selectCachedShadow(container, context.cacheDir, play, username) }
                    },
                )
            }
            composable(ShellRoutes.POSITION, arguments = fenArgument() + optionalStrings(listOf("lineUci"))) {
                PositionRoute(requireNotNull(it.arguments.text("fen")),
                    ShellRoutes.unpack(it.arguments.text("lineUci")), prefs, back)
            }
            composable(ShellRoutes.LIBRARY) {
                LibraryScreen(
                    viewModel(factory = LibraryViewModel.factory(ShahLibraryPorts(container.data, container.app, container::applySync, container::ongoingChessComFens))),
                    onBack = back,
                    onLinkAccount = { nav.navigate(SettingsPage.LINK.route) },
                    onImportFile = { nav.navigate(ShellRoutes.pgnImport("file")) },
                    onPaste = { nav.navigate(ShellRoutes.pgnImport("paste")) },
                    onImportHistory = openImport,
                    onOpenBoard = { fen -> nav.navigate(ShellRoutes.board(fen)) },
                    onOpenGame = { id -> openReview(id, null) },
                )
            }
            composable(ShellRoutes.PGN_IMPORT, arguments = optionalStrings(listOf("mode"))) {
                PgnImportScreen(
                    viewModel(factory = PgnImportViewModel.factory(container.data, container.app, container::ongoingChessComLinks)),
                    onBack = back,
                    onOpenGame = { id -> openReview(id, null) },
                    onOpenGames = { nav.openTab(ShellRoutes.GAMES) },
                    openFilePickerFirst = it.arguments.text("mode") == "file",
                )
            }
            composable(ShellRoutes.BOARD, arguments = fenArgument()) {
                val checked = FenInput.check(requireNotNull(it.arguments.text("fen")))
                if (checked is FenCheck.Ok) {
                    AnalysisBoardScreen(viewModel(factory = AnalysisBoardViewModel.factory(checked.fen, container.engine)), onBack = back, repertoire = container.repertoire)
                } else {
                    ShellPage(R.string.lib_board_screen_title, back) { Text(stringResource(R.string.nav_invalid_position)) }
                }
            }
            composable(ShellRoutes.PUZZLE, arguments = optionalStrings(ShellRoutes.puzzleArgs)) {
                val filter = ShellRoutes.puzzleFilter(it.arguments::text)
                PuzzleHub(container.data, filter, back,
                    onMode = { mode, selection -> nav.navigate(ShellRoutes.puzzleSolve(mode, selection)) })
            }
            composable(ShellRoutes.PUZZLE_SOLVE, arguments = optionalStrings(ShellRoutes.puzzleSolveArgs)) {
                val filter = ShellRoutes.puzzleFilter(it.arguments::text)
                val mode = PuzzleMode.entries.firstOrNull { mode -> mode.name == it.arguments.text("mode") } ?: PuzzleMode.RATED
                val puzzles: PuzzleViewModel = viewModel(factory = PuzzleViewModel.factory(container.data, filter, container.engine, mode))
                PuzzleSoundEffect(puzzles.state, { container.settings.current.sounds }, container.boardSounds)
                PuzzleScreen(puzzles, onBack = back, onGames = { nav.openTab(ShellRoutes.GAMES) },
                    nextInCourse = courseAdvance(container, nav, it))
            }
            SettingsPage.entries.forEach { page ->
                composable(page.route) {
                    SettingsScreen(page, container, { nav.popBackStack() }, openMemory = { nav.navigate(ShellRoutes.MEMORY) }) { nav.navigate(it.route) }
                }
            }
        }
    }
    UpdateSheet(container.updater, atRoot || entry?.destination?.route == SettingsPage.UPDATES.route,
        manual = entry?.destination?.route == SettingsPage.UPDATES.route)
    CoachSheetHost(
        coachSheet, container,
        openBoard = { fen, line -> nav.navigate(ShellRoutes.position(fen, line)) },
        openGame = openReview,
        openPuzzles = { theme, ids -> nav.navigate(ShellRoutes.puzzles(theme.takeIf { it.isNotBlank() }, ids = ids)) },
        openLesson = { nav.navigate(ShellRoutes.lesson(it)) },
        openReviews = { nav.navigate(ShellRoutes.PRACTICE) },
        openAiSettings = { nav.navigate(SettingsPage.AI.route) },
    )
}

/** The name of the screen a tab root belongs to (what Nadeem says he is looking at); null for screens with no tab. */
@androidx.annotation.StringRes
private fun tabLabel(tab: String?): Int? = when (tab) {
    ShellRoutes.HOME -> R.string.tab_majlis
    ShellRoutes.PLAY_HUB -> R.string.tab_play
    ShellRoutes.LEARN -> R.string.tab_learn
    ShellRoutes.OPENINGS -> R.string.tab_openings
    else -> null
}

private fun NavHostController.openTab(route: String, restore: Boolean = true) {
    navigate(route) {
        popUpTo(ShellRoutes.HOME) { saveState = currentDestination?.route != ShellRoutes.FILTERED_GAMES }
        launchSingleTop = true
        restoreState = restore
    }
}

@Composable
private fun NadeemCourses(
    container: AppContainer, nav: NavHostController, entry: NavBackStackEntry, back: () -> Unit, historyNumber: Int? = null,
) {
    val owner = remember(nav, entry) { nav.getBackStackEntry(ShellRoutes.LEARN) }
    val coachPrefs by container.coachSettings.settings.collectAsStateWithLifecycle()
    PersonalCourseScreen(
        viewModel(viewModelStoreOwner = owner, factory = PersonalCourseViewModel.factory(container)),
        coachPrefs, historyNumber, back,
        open = { item, number, replay -> nav.navigate(item.courseRoute(number, replay)) { launchSingleTop = true } },
        openHistory = { nav.navigate(ShellRoutes.nadeemHistory(it)) },
        openCoachSettings = { nav.navigate(SettingsPage.AI.route) },
    )
}

private const val COURSE_REPLAY = "replay"

private fun CourseItem.courseRoute(number: Int, replay: Boolean = false): String {
    val courseItem = if (replay) COURSE_REPLAY else "$number:$key"
    return when (kind) {
        CourseItemKind.LESSON -> ShellRoutes.lesson(ref, courseItem)
        CourseItemKind.MOMENT -> ShellRoutes.moment(momentKey(), courseItem)
        CourseItemKind.PUZZLE -> ShellRoutes.puzzleSolve(PuzzleMode.THEME, PuzzleFilter(theme = theme, puzzleIds = listOf(ref)), courseItem)
    }
}

@Composable
private fun courseAdvance(container: AppContainer, nav: NavHostController, entry: NavBackStackEntry): (() -> Unit)? {
    val route = entry.arguments.text(ShellRoutes.COURSE_ITEM_ARG) ?: return null
    val number = route.substringBefore(':').toIntOrNull() ?: return { nav.popBackStack() }
    val from = route.substringAfter(':')
    val learn = remember(nav, entry) { nav.getBackStackEntry(ShellRoutes.LEARN) }
    val vm: PersonalCourseViewModel = viewModel(viewModelStoreOwner = learn, factory = PersonalCourseViewModel.factory(container))
    return {
        vm.advance(number, from) { next ->
            if (nav.currentBackStackEntry == entry && nav.popBackStack()) {
                next?.let { nav.navigate(it.courseRoute(number)) }
            }
        }
    }
}

private fun optionalStrings(names: List<String>) = names.map {
    navArgument(it) {
        type = NavType.StringType
        nullable = true
        defaultValue = null
    }
}

private fun fenArgument() = listOf(navArgument("fen") { type = NavType.StringType })
private fun Bundle?.text(name: String) = this?.getString(name)

@Composable
private fun PositionRoute(fen: String, moves: List<String>, prefs: AppPrefs, back: () -> Unit) {
    val line = remember(fen, moves) { positionLine(fen, moves) }
    var index by rememberSaveable(fen, moves) { mutableIntStateOf(0) }
    ShellPage(R.string.nav_position, back) {
        val position = line.getOrNull(index)?.let { BoardPosition.fromFen(it.fen) }
        if (position == null) Text(stringResource(R.string.nav_invalid_position))
        else {
            PositionPreview(position, prefs)
            if (line.size > 1) Row {
                TextButton(onClick = { index-- }, enabled = index > 0) {
                    Text(stringResource(R.string.review_nav_prev))
                }
                TextButton(onClick = { index++ }, enabled = index < line.lastIndex) {
                    Text(stringResource(R.string.review_nav_next))
                }
            }
        }
    }
}

private suspend fun selectCachedShadow(
    container: AppContainer,
    cacheDir: File,
    play: PlayViewModel,
    username: String,
    yourSide: Side? = play.state.value.settings.color,
    profileRating: Int? = null,
    startLineUci: List<String> = emptyList(),
) {
    val key = ChessComClient.normalizeUsername(username) ?: username
    val cached = withContext(Dispatchers.IO) {
        runCatching {
            PrepArchive(container.chessCom, File(cacheDir, "opponent-prep-v1"))
                .cachedGames(key).values.flatten()
        }.getOrDefault(emptyList())
    }
    val shadow = ShadowOpponent.fromCached(
        username = username,
        opponentSide = (yourSide ?: Side.WHITE).opposite,
        games = cached,
        explicitRating = profileRating,
    )
    play.selectShadow(shadow, yourSide = yourSide, lineUci = startLineUci)
}

@Composable
private fun rememberActiveNemeses(container: AppContainer): List<NemesisState> {
    val nemeses by remember(container) {
        container.data.nemeses.observeNemeses()
            .map { rows -> rows.filter { !it.broken } }
            .catch { emit(emptyList()) }
    }.collectAsStateWithLifecycle(initialValue = emptyList())
    return nemeses
}
