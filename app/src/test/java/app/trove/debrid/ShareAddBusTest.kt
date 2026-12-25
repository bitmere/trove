package app.trove.debrid

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ShareAddBusTest {
    @Test
    fun `late collector receives a held share add once`() = runTest {
        ShareAddBus.consume()
        val added = sampleDownload(id = "shared", name = "Shared")
        ShareAddBus.publish(added)

        val received = mutableListOf<String>()
        val collector = launch {
            ShareAddBus.completedAdds.collect { download ->
                received += download.id
                ShareAddBus.consume()
            }
        }
        runCurrent()
        assertEquals(listOf("shared"), received)

        collector.cancel()
        val late = mutableListOf<String>()
        val second = launch {
            ShareAddBus.completedAdds.collect { late += it.id }
        }
        runCurrent()
        assertTrue(late.isEmpty())
        second.cancel()
    }
}
