package io.miro.shah.feature.prep

import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource as tr
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDirection
import io.miro.shah.AppContainer
import io.miro.shah.R
import io.miro.shah.core.chess.Side
import io.miro.shah.core.data.learning.RepertoireLine
import io.miro.shah.core.designsystem.ShahSpace
import io.miro.shah.core.designsystem.ShahTheme
import io.miro.shah.core.designsystem.components.ButtonVariant
import io.miro.shah.core.designsystem.components.LoadingState
import io.miro.shah.core.designsystem.components.ShahButton
import io.miro.shah.core.designsystem.components.ShahCard
import io.miro.shah.core.designsystem.components.ShahListRow
import io.miro.shah.core.designsystem.icons.ShahIcons
import io.miro.shah.core.designsystem.ltrIsolate
import io.miro.shah.core.sources.chesscom.ArchiveMonth
import io.miro.shah.core.sources.chesscom.ChessComClient
import io.miro.shah.core.sources.http.SourceResult
import io.miro.shah.settings.ShellPage
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

private const val MONTHS_PER_BATCH = 6

@Composable
internal fun OpponentPrepScreen(
    container: AppContainer,
    opponent: String?,
    back: () -> Unit,
    playShadow: (username: String, yourSide: Side, rapidRating: Int?, lineUci: List<String>) -> Unit = { _, _, _, _ -> },
    drill: (String) -> Unit,
) {
    val context = LocalContext.current
    val connectivity = remember(context) { context.getSystemService(ConnectivityManager::class.java) }
    val source = remember(container) { PrepArchive(container.chessCom, File(context.cacheDir, "opponent-prep-v1")) }
    val savedStore = remember(container) { SavedOpponents(container.data.db) }
    val saved by remember(savedStore) { savedStore.names.catch { emit(emptyList()) } }.collectAsState(emptyList())
    val repertoire by remember(container) { container.repertoire.lines.catch { emit(emptyList()) } }.collectAsState(emptyList())
    val scope = rememberCoroutineScope()
    val keyboard = LocalSoftwareKeyboardController.current
    var query by rememberSaveable { mutableStateOf(opponent.orEmpty()) }
    var profile by remember { mutableStateOf<Pair<String, Int?>?>(null) }
    var name by remember { mutableStateOf<String?>(null) }
    var months by remember { mutableStateOf<List<ArchiveMonth>?>(null) }
    var loaded by remember { mutableStateOf<Map<ArchiveMonth, List<PrepGame>>>(emptyMap()) }
    var failure by remember { mutableStateOf<Int?>(null) }
    var task by remember { mutableStateOf<Job?>(null) }
    var running by remember { mutableStateOf(false) }

    fun offline(): Boolean {
        val manager = connectivity ?: return false
        val network = manager.activeNetwork ?: return true
        return manager.getNetworkCapabilities(network)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == false
    }

    fun load(input: String, refresh: Boolean) {
        val username = ChessComClient.normalizeUsername(input)
        if (username == null) {
            failure = R.string.prep_invalid
            return
        }
        task?.cancel()
        keyboard?.hide()
        query = username
        if (name != username || refresh) {
            profile = null
            name = username
            months = null
            loaded = emptyMap()
        }
        running = true
        failure = null
        task = scope.launch {
            try {
                if (offline()) {
                    loaded = loaded + source.cachedGames(username)
                    failure = if (loaded.values.any { it.isNotEmpty() }) R.string.prep_using_cached else R.string.prep_offline
                    return@launch
                }
                val archive = months ?: source.months(username).also { months = it }
                savedStore.save(username)
                for (month in archive.filterNot { it in loaded }.take(MONTHS_PER_BATCH)) {
                    loaded = loaded + (month to source.games(username, month))
                }
                if (profile == null) profile = source.profile(username)
            } catch (e: CancellationException) {
                throw e
            } catch (e: ArchiveException) {
                failure = if (offline()) R.string.prep_offline else when (val outcome = e.outcome) {
                    SourceResult.NotFound -> R.string.prep_unknown
                    is SourceResult.RateLimited -> R.string.prep_busy
                    is SourceResult.Failure -> if (outcome.status == 0 && outcome.cause is IOException) {
                        R.string.prep_offline
                    } else R.string.prep_failure
                    else -> R.string.prep_failure
                }
                if (failure == R.string.prep_offline) {
                    loaded = loaded + source.cachedGames(username)
                    if (loaded.values.any { it.isNotEmpty() }) failure = R.string.prep_using_cached
                }
            } catch (_: Exception) {
                failure = R.string.prep_failure
            } finally {
                if (isActive) running = false
            }
        }
    }

    LaunchedEffect(opponent) { opponent?.let { load(it, refresh = true) } }
    val games = remember(loaded) { loaded.values.flatten() }
    ShellPage(R.string.learn_prep_title, back) {
        OutlinedTextField(
            value = query, onValueChange = { query = it }, label = { Text(tr(R.string.prep_username)) },
            singleLine = true, enabled = !running, modifier = Modifier.fillMaxWidth(),
            textStyle = TextStyle(textDirection = TextDirection.Ltr),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { load(query, refresh = name != query) }),
        )
        if (running) {
            LoadingState(label = tr(R.string.prep_loading, loaded.size))
            ShahButton(tr(R.string.prep_cancel), {
                task?.cancel()
                running = false
                failure = R.string.prep_cancelled
            }, variant = ButtonVariant.Secondary)
        } else {
            ShahButton(tr(R.string.prep_fetch), { load(query, refresh = name != query || failure == null) },
                enabled = query.isNotBlank(), fullWidth = true)
        }
        failure?.let { PrepText(tr(it)) }
        if (name == null && failure == null) PrepText(tr(R.string.prep_intro))
        if (!running && failure == null && name != null && games.isEmpty()) PrepText(tr(R.string.prep_no_games))
        val current = name
        if (current != null && games.isNotEmpty()) {
            val range = loaded.keys.sorted().let { "${it.first().key} – ${it.last().key}" }
            key(current) {
                PrepStudy(
                    name = profile?.first ?: current,
                    rapidRating = profile?.second,
                    games = games,
                    dateRange = range,
                    repertoire = repertoire,
                    engine = container.engine,
                    playShadow = { yourSide, lineUci -> playShadow(current, yourSide, profile?.second, lineUci) },
                ) { draft ->
                    val repository = container.repertoire
                    val existing = repository.lines.first().firstOrNull { it.sameMoves(draft) }
                    if (existing != null) drill(existing.id)
                    else {
                        val result = runCatching { repository.save(draft) }
                        result.exceptionOrNull()?.let { error ->
                            if (error is CancellationException) throw error
                            val duplicate = repository.lines.first().firstOrNull { it.sameMoves(draft) }
                            if (duplicate != null) drill(duplicate.id) else throw error
                        } ?: drill(draft.id)
                    }
                }
            }
        }
        if (!running && months.orEmpty().any { it !in loaded }) {
            ShahButton(tr(R.string.prep_older), { current?.let { load(it, refresh = false) } }, variant = ButtonVariant.Secondary)
        }
        if (saved.isNotEmpty()) {
            ShahCard(Modifier.fillMaxWidth()) {
                Text(tr(R.string.prep_saved), style = ShahTheme.type.titleSmall)
                saved.forEach { username ->
                    Row(horizontalArrangement = Arrangement.spacedBy(ShahSpace.xs)) {
                        ShahListRow(ltrIsolate(username), modifier = Modifier.weight(1f), leadingIcon = ShahIcons.Me,
                            onClick = { if (!running) load(username, refresh = true) })
                        ShahButton(tr(R.string.prep_remove), {
                            scope.launch {
                                try { savedStore.remove(username) }
                                catch (e: CancellationException) { throw e }
                                catch (_: Exception) { failure = R.string.prep_failure }
                            }
                        }, enabled = !running, variant = ButtonVariant.Secondary)
                    }
                }
            }
        }
    }
}

@Composable
internal fun SavedPrepTile(container: AppContainer, modifier: Modifier = Modifier, open: (String) -> Unit) {
    val store = remember(container) { SavedOpponents(container.data.db) }
    val names by remember(store) { store.names.catch { emit(emptyList()) } }.collectAsState(emptyList())
    names.firstOrNull()?.let { name ->
        ShahListRow(tr(R.string.prep_home), summary = ltrIsolate(name), modifier = modifier,
            leadingIcon = ShahIcons.Target, onClick = { open(name) })
    }
}

@Composable
internal fun PrepText(text: String) {
    Text(text, style = ShahTheme.type.bodySmall, color = ShahTheme.colors.textSecondary)
}
