package com.isdayou.app.ml

import android.content.Context
import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Where a background model load stands, so the UI can react. */
sealed interface ModelState<out T> {
    data object Loading : ModelState<Nothing>
    data class Ready<T>(val model: T) : ModelState<T>
    data class Failed(val message: String) : ModelState<Nothing>
}

/**
 * Loads one model on [dispatcher], never on the main thread. [load] can be called many times:
 * it does nothing while a load is running or after one succeeded, so two loads never run at once.
 * After a failure, calling [load] again retries ("Try again").
 */
class ModelLoader<T : Any>(
    private val scope: CoroutineScope,
    private val dispatcher: CoroutineDispatcher,
    private val create: () -> T,
) {
    private val _state = MutableStateFlow<ModelState<T>>(ModelState.Loading)
    val state: StateFlow<ModelState<T>> = _state.asStateFlow()
    private var job: Job? = null

    @Synchronized
    fun load() {
        if (job?.isActive == true || _state.value is ModelState.Ready) return
        _state.value = ModelState.Loading
        job = scope.launch(dispatcher) {
            _state.value = runCatching { create() }.fold(
                onSuccess = { ModelState.Ready(it) },
                onFailure = { ModelState.Failed(it.message ?: it.javaClass.simpleName) },
            )
        }
    }
}

/**
 * The one FishClassifier for the whole app. [start] is called when the app opens; the model stays loaded
 * until Android ends the app process (it is not tied to an activity, so it is never loaded twice).
 */
object SharedClassifier {
    private const val TAG = "IsdaYou"

    @Volatile private var loader: ModelLoader<FishClassifier>? = null

    /** Starts loading in the background (if not already loaded or loading) and returns the loader. */
    fun start(context: Context): ModelLoader<FishClassifier> {
        val app = context.applicationContext
        val l = loader ?: synchronized(this) {
            loader ?: ModelLoader(CoroutineScope(SupervisorJob()), Dispatchers.Default) {
                val t0 = SystemClock.elapsedRealtime()
                try {
                    FishClassifier(app).also {
                        Log.i(TAG, "Fish classifier loaded in ${SystemClock.elapsedRealtime() - t0} ms")
                    }
                } catch (e: Throwable) {
                    Log.e(TAG, "Fish classifier failed to load after ${SystemClock.elapsedRealtime() - t0} ms", e)
                    throw e
                }
            }.also { loader = it }
        }
        l.load()
        return l
    }
}
