package io.miro.shah.feature.memory

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.miro.shah.core.data.ShahData
import java.time.ZoneId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** One-shot things the screen must say. */
sealed interface MemoryEvent {
    /** A pattern was hidden: show "Pattern hidden. Its positions are paused." with Undo. */
    data class Hidden(val pattern: String) : MemoryEvent
    /** Hiding / showing failed (database error); nothing changed. */
    data object Failed : MemoryEvent
}

/** M1 (and the entry card on Me): every state of "What the coach remembers". */
@OptIn(ExperimentalCoroutinesApi::class)
class MemoryViewModel(
    private val source: MemorySource,
    private val clock: () -> Long = System::currentTimeMillis,
    private val zone: () -> ZoneId = { ZoneId.systemDefault() },
) : ViewModel() {
    private val refresh = MutableStateFlow(0)
    private val _events = MutableSharedFlow<MemoryEvent>(extraBufferCapacity = 8)
    val events: SharedFlow<MemoryEvent> = _events.asSharedFlow()

    val state: StateFlow<MemoryUi> = refresh.flatMapLatest {
        flow<MemoryUi> {
            emit(MemoryUi.Loading)
            emitAll(source.observe().map { MemoryMapper.map(it, clock(), zone()) })
        }.catch { emit(MemoryUi.Error) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), MemoryUi.Loading)

    fun retry() { refresh.update { it + 1 } }

    /** ⋮ › "Hide this pattern": hides at once (it is reversible), the screen offers Undo. */
    fun hide(pattern: String) {
        viewModelScope.launch {
            try {
                source.hide(pattern)
                _events.emit(MemoryEvent.Hidden(pattern))
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _events.emit(MemoryEvent.Failed)
            }
        }
    }

    /** "Show" in the Hidden section, or the snackbar's Undo. */
    fun show(pattern: String) {
        viewModelScope.launch {
            try {
                source.show(pattern)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _events.emit(MemoryEvent.Failed)
            }
        }
    }

    companion object {
        fun factory(data: ShahData): ViewModelProvider.Factory = viewModelFactory {
            initializer { MemoryViewModel(ShahMemorySource(data)) }
        }
    }
}

sealed interface PatternDetailUi {
    data object Loading : PatternDetailUi
    /** The pattern is not in the player model (any more): nothing to show. */
    data object NotFound : PatternDetailUi
    data object Error : PatternDetailUi
    data class Ready(
        val detail: MemoryMapper.PatternDetail,
        val extras: PatternExtras,
        /** Extras are still being read; the rest is already true. */
        val extrasLoading: Boolean,
    ) : PatternDetailUi
}

/** M2 for one pattern. */
@OptIn(ExperimentalCoroutinesApi::class)
class PatternDetailViewModel(
    private val pattern: String,
    private val source: MemorySource,
    private val clock: () -> Long = System::currentTimeMillis,
    private val zone: () -> ZoneId = { ZoneId.systemDefault() },
) : ViewModel() {
    private val refresh = MutableStateFlow(0)
    private val extras = MutableStateFlow<PatternExtras?>(null)
    private val _events = MutableSharedFlow<MemoryEvent>(extraBufferCapacity = 8)
    val events: SharedFlow<MemoryEvent> = _events.asSharedFlow()

    val state: StateFlow<PatternDetailUi> = refresh.flatMapLatest {
        flow<PatternDetailUi> {
            emit(PatternDetailUi.Loading)
            loadExtras()
            emitAll(kotlinx.coroutines.flow.combine(source.observe(), extras) { rows, ex ->
                val detail = MemoryMapper.detail(pattern, rows, clock(), zone())
                if (detail == null) PatternDetailUi.NotFound
                else PatternDetailUi.Ready(detail, ex ?: PatternExtras.NONE, extrasLoading = ex == null)
            })
        }.catch { emit(PatternDetailUi.Error) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PatternDetailUi.Loading)

    private fun loadExtras() {
        viewModelScope.launch {
            extras.value = try {
                source.extras(pattern)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                PatternExtras.NONE
            }
        }
    }

    fun retry() { extras.value = null; refresh.update { it + 1 } }

    fun hide() {
        viewModelScope.launch {
            try { source.hide(pattern); _events.emit(MemoryEvent.Hidden(pattern)) } catch (e: CancellationException) { throw e } catch (_: Exception) { _events.emit(MemoryEvent.Failed) }
        }
    }

    fun show() {
        viewModelScope.launch {
            try { source.show(pattern) } catch (e: CancellationException) { throw e } catch (_: Exception) { _events.emit(MemoryEvent.Failed) }
        }
    }

    companion object {
        fun factory(pattern: String, data: ShahData): ViewModelProvider.Factory = viewModelFactory {
            initializer { PatternDetailViewModel(pattern, ShahMemorySource(data)) }
        }
    }
}
