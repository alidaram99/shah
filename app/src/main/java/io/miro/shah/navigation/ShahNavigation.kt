package io.miro.shah.navigation

import android.net.Uri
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
import io.miro.shah.R
import io.miro.shah.core.designsystem.icons.ShahIcons
import io.miro.shah.onboarding.OnboardingHost
import io.miro.shah.onboarding.OnboardingMode
import io.miro.shah.onboarding.OnboardingViewModel
import io.miro.shah.settings.SettingsPage
import io.miro.shah.settings.SettingsScreen
import io.miro.shah.update.UpdateSheet
import io.miro.shah.update.InstalledUpdateNotes

internal object ShellRoutes {
    const val TODAY = "today"
    const val GAMES = "games"
    const val COACH = "coach"
    const val ME = "me"
    const val REVIEW = "review/{gameId}?ply={ply}"
    const val PLAY = "play"
    const val PUZZLE = "puzzle"
    const val POSITION = "position/{fen}"
    const val COACH_POSITION = "coach-position/{fen}"

    fun review(gameId: String, ply: Int?) = "review/${Uri.encode(gameId)}" + (ply?.let { "?ply=$it" } ?: "")
    fun position(fen: String, coach: Boolean) = (if (coach) "coach-position/" else "position/") + Uri.encode(fen)
}

private data class Tab(val route: String, val label: Int, val icon: androidx.compose.ui.graphics.vector.ImageVector)

@Composable
fun ShahNavigation(container: AppContainer, launchLink: String?) {
    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    val tabs = remember {
        listOf(
            Tab(ShellRoutes.TODAY, R.string.tab_today, ShahIcons.Today),
            Tab(ShellRoutes.GAMES, R.string.tab_games, ShahIcons.Games),
            Tab(ShellRoutes.COACH, R.string.tab_coach, ShahIcons.Coach),
            Tab(ShellRoutes.ME, R.string.tab_me, ShahIcons.Me),
        )
    }
    val atRoot = tabs.any { it.route == entry?.destination?.route }
    val start = rememberSaveable { if (container.settings.current.onboardingDone) ShellRoutes.TODAY else "onboarding" }
    var handledLink by rememberSaveable { mutableStateOf<String?>(null) }
    val prefs by container.settings.prefs.collectAsStateWithLifecycle()
    LaunchedEffect(entry, prefs.onboardingDone, launchLink) {
        if (entry != null && entry?.destination?.route != "onboarding" && prefs.onboardingDone && launchLink != handledLink) {
            handledLink = launchLink
            launchLink?.let(::externalRoute)?.let { nav.navigate(it) }
        }
    }
    Scaffold(bottomBar = {
        if (atRoot) NavigationBar {
            tabs.forEach { tab ->
                NavigationBarItem(
                    selected = entry?.destination?.route == tab.route,
                    onClick = {
                        nav.navigate(tab.route) {
                            popUpTo(ShellRoutes.TODAY) { saveState = true }
                            launchSingleTop = true
                            restoreState = true
                        }
                    },
                    icon = { Icon(tab.icon, contentDescription = null) },
                    label = { Text(stringResource(tab.label)) },
                )
            }
        }
    }) { padding ->
        NavHost(nav, start, modifier = Modifier.padding(padding).consumeWindowInsets(padding)) {
            composable("onboarding") {
                val vm = viewModel { OnboardingViewModel(container, OnboardingMode.FIRST_RUN) }
                OnboardingHost(vm) {
                    nav.navigate(ShellRoutes.TODAY) { popUpTo("onboarding") { inclusive = true } }
                }
            }
            composable(ShellRoutes.TODAY) {
                TodayRoute({ nav.navigate(ShellRoutes.PUZZLE) }, { nav.navigate(ShellRoutes.PLAY) }) {
                    InstalledUpdateNotes(container.updater)
                }
            }
            composable(ShellRoutes.GAMES) {
                GamesRoute({ id, ply -> nav.navigate(ShellRoutes.review(id, ply)) }, { nav.navigate(ShellRoutes.PLAY) })
            }
            composable(ShellRoutes.ME) { MeRoute { nav.navigate(SettingsPage.MAIN.route) } }
            composable(ShellRoutes.COACH) { CoachRoute(null, prefs, { nav.navigate(SettingsPage.AI.route) }) }
            composable(ShellRoutes.REVIEW, arguments = listOf(
                navArgument("gameId") { type = NavType.StringType },
                navArgument("ply") { type = NavType.IntType; defaultValue = -1 },
            )) {
                val gameId = requireNotNull(it.arguments?.getString("gameId"))
                val ply = it.arguments?.getInt("ply")?.takeIf { index -> index >= 0 }
                ReviewRoute(gameId, ply, { nav.popBackStack() }, { fen -> nav.navigate(ShellRoutes.position(fen, true)) })
            }
            composable(ShellRoutes.POSITION, arguments = listOf(navArgument("fen") { type = NavType.StringType })) {
                PlayRoute(it.arguments?.getString("fen"), prefs) { nav.popBackStack() }
            }
            composable(ShellRoutes.COACH_POSITION, arguments = listOf(navArgument("fen") { type = NavType.StringType })) {
                CoachRoute(it.arguments?.getString("fen"), prefs, { nav.navigate(SettingsPage.AI.route) }) { nav.popBackStack() }
            }
            composable(ShellRoutes.PLAY) { PlayRoute(null, prefs) { nav.popBackStack() } }
            composable(ShellRoutes.PUZZLE) { PuzzleRoute { nav.popBackStack() } }
            SettingsPage.entries.forEach { page ->
                composable(page.route) {
                    SettingsScreen(page, container, { nav.popBackStack() }) { nav.navigate(it.route) }
                }
            }
        }
    }
    UpdateSheet(container.updater, atRoot || entry?.destination?.route == SettingsPage.UPDATES.route,
        manual = entry?.destination?.route == SettingsPage.UPDATES.route)
}

private fun externalRoute(link: String): String? {
    val uri = Uri.parse(link)
    if (uri.scheme != "shah") return null
    return when (uri.host) {
        "game" -> uri.pathSegments.singleOrNull()?.takeIf { it.length in 1..256 }?.let {
            ShellRoutes.review(it, uri.getQueryParameter("ply")?.toIntOrNull()?.takeIf { ply -> ply >= 0 })
        }
        "position", "coach" -> uri.getQueryParameter("fen")?.takeIf { it.length in 1..128 }?.let {
            ShellRoutes.position(it, uri.host == "coach")
        }
        else -> null
    }
}
