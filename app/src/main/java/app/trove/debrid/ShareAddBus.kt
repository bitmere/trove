package app.trove.debrid

import app.trove.debrid.core.DebridDownload
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/** Holds one completed share-add until Downloads consumes it. */
internal object ShareAddBus {
    private val additions = MutableSharedFlow<DebridDownload>(replay = 1, extraBufferCapacity = 1)
    val completedAdds = additions.asSharedFlow()

    fun publish(download: DebridDownload) {
        additions.tryEmit(download)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    fun consume() {
        additions.resetReplayCache()
    }
}
