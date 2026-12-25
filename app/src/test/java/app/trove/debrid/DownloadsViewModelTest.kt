package app.trove.debrid
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.advanceTimeBy
import app.trove.debrid.core.DebridError
import app.trove.debrid.core.DebridDownload
import app.trove.debrid.core.DebridProvider
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

import app.trove.debrid.data.DownloadPage
import app.trove.debrid.core.DownloadKind
import app.trove.debrid.core.DownloadSort
import app.trove.debrid.core.DownloadStatus
import app.trove.debrid.data.TroveRepository
import app.trove.debrid.data.defaultPreferWords
import app.trove.debrid.ui.downloads.DownloadsViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DownloadsViewModelTest {

    private val pollingViewModels = mutableListOf<DownloadsViewModel>()

    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        pollingViewModels.forEach { it.viewModelScope.cancel() }
        Dispatchers.resetMain()
    }

    // Preparation must run on the runTest scheduler, as in
    // DownloadsLibraryPerformanceTest: the default Dispatchers.Default
    // escapes virtual time, and its resume onto Main can land after
    // resetMain(), when Main is again the unmocked-Looper MissingMain
    // dispatcher. That resume fails fatally on the Default worker and the
    // shared ExceptionCollector charges it to the next test in the fork
    // (UncaughtExceptionsBeforeTest), even in a class that never builds a
    // ViewModel. Injecting the test dispatcher keeps preparation, the
    // 250 ms debounce and the return to Main on the drainable scheduler.
    private fun TestScope.viewModel(repo: TroveRepository) =
        DownloadsViewModel(repo, StandardTestDispatcher(testScheduler)).also { pollingViewModels += it }

    private fun searchRepository(
        page: suspend (Int, () -> Result<DownloadPage>) -> Result<DownloadPage>,
    ): TroveRepository {
        val rows = (0 until 250).map {
            sampleDownload(id = "$it", name = "Movie $it", status = DownloadStatus.READY)
                .copy(createdAtEpochMs = it.toLong())
        }.toMutableList()
        return object : TroveRepository by FakeRepository(provider = FakeProvider(downloads = rows)) {
            override suspend fun listDownloadPage(
                provider: DebridProvider, kind: DownloadKind, offset: Int, limit: Int, bypassCache: Boolean,
            ): Result<DownloadPage> {
                val result = super.listDownloadPage(provider, kind, offset, limit, bypassCache)
                return page(offset) { result }
            }
        }
    }

    @Test
    fun `search publishes loaded matches while syncing then includes the whole tab`() = runTest {
        val gate = CompletableDeferred<Unit>()
        val vm = viewModel(searchRepository { offset, result ->
            if (offset > 0) gate.await()
            result()
        })
        advanceUntilIdle()
        vm.setQuery("Movie 2")
        assertTrue(vm.state.value.searchSyncing)
        advanceTimeBy(250)
        runCurrent()
        assertEquals((listOf(2) + (20..29)).map { "$it" }.toSet(),
            vm.visibleDownloads(vm.state.value).map { it.id }.toSet())
        advanceTimeBy(50)
        runCurrent()
        assertTrue(vm.state.value.searchSyncing)
        assertEquals(100, vm.state.value.downloads.size)
        gate.complete(Unit)
        advanceUntilIdle()
        assertEquals(61, vm.visibleDownloads(vm.state.value).size)
        assertFalse(vm.state.value.searchSyncing)
        vm.setQuery("Movie 249")
        advanceUntilIdle()
        assertFalse(vm.state.value.searchSyncing)
        assertEquals(listOf("249"), vm.visibleDownloads(vm.state.value).map { it.id })
    }

    @Test
    fun `clearing search cancels its page and an older sync cannot clear a newer indicator`() = runTest {
        val gate = CompletableDeferred<Unit>()
        val vm = viewModel(searchRepository { offset, result ->
            if (offset > 0) gate.await()
            result()
        })
        advanceUntilIdle()
        vm.setQuery("Movie 2")
        advanceTimeBy(300)
        runCurrent()
        assertTrue(vm.state.value.pagedByTab.getValue(DownloadKind.TORRENT).pageLoading)
        vm.setQuery("")
        assertFalse(vm.state.value.searchSyncing)
        vm.setQuery("Movie 249")
        runCurrent()
        assertTrue(vm.state.value.searchSyncing)
        advanceTimeBy(300)
        runCurrent()
        vm.setQuery("")
        runCurrent()
        assertFalse(vm.state.value.searchSyncing)
        assertFalse(vm.state.value.pagedByTab.getValue(DownloadKind.TORRENT).pageLoading)
        gate.complete(Unit)
        advanceUntilIdle()
        assertEquals(100, vm.state.value.downloads.size)
    }

    @Test
    fun `refresh and sort cancellation clear the search sync indicator`() = runTest {
        for ((sort, startSync) in listOf(false to false, false to true, true to false, true to true)) {
            val vm = viewModel(searchRepository { _, result -> result() })
            advanceUntilIdle()
            vm.setQuery("Movie 249")
            if (startSync) runCurrent()
            assertTrue(vm.state.value.searchSyncing)
            if (sort) vm.setSort(DownloadSort.OLDEST) else vm.refreshFromUser()
            advanceUntilIdle()
            assertFalse(vm.state.value.searchSyncing)
            assertEquals(if (sort) 250 else 100, vm.state.value.downloads.size)
        }
    }

    @Test
    fun `search page failure clears the indicator and keeps loaded matches`() = runTest {
        val vm = viewModel(searchRepository { offset, result ->
            if (offset > 0) Result.failure(IllegalStateException("offline")) else result()
        })
        advanceUntilIdle()
        vm.setQuery("Movie 2")
        advanceUntilIdle()
        assertFalse(vm.state.value.searchSyncing)
        assertNotNull(vm.state.value.pagedByTab.getValue(DownloadKind.TORRENT).pageError)
        assertEquals(11, vm.visibleDownloads(vm.state.value).size)
    }

    private class PollRepository(status: DownloadStatus) : FakeRepository(
        provider = FakeProvider(downloads = mutableListOf(sampleDownload(status = status))),
    ) {
        val calls = mutableListOf<Triple<DownloadKind, Int, Boolean>>()
        var failure: Exception? = null
        var gate: CompletableDeferred<Unit>? = null

        override suspend fun listDownloadPage(
            provider: DebridProvider,
            kind: DownloadKind,
            offset: Int,
            limit: Int,
            bypassCache: Boolean,
        ): Result<app.trove.debrid.data.DownloadPage> {
            calls += Triple(kind, offset, bypassCache)
            gate?.await()
            failure?.let { return Result.failure(it) }
            return super.listDownloadPage(provider, kind, offset, limit, bypassCache)
        }
    }

    @Test
    fun `downloading rows start a sixty second bypass head poll`() = runTest {
        val repo = PollRepository(DownloadStatus.DOWNLOADING)
        val vm = viewModel(repo)
        runCurrent()
        assertEquals(1, repo.calls.size)
        advanceTimeBy(DownloadsViewModel.POLL_INTERVAL_MS - 1)
        runCurrent()
        assertEquals(1, repo.calls.size)
        advanceTimeBy(1)
        runCurrent()
        assertEquals(2, repo.calls.size)
        assertEquals(Triple(DownloadKind.TORRENT, 0, true), repo.calls.last())
        // The poll loop never idles; stop it so runTest can finish.
        vm.viewModelScope.cancel()
    }

    @Test
    fun `polling stops when last downloading row becomes ready`() = runTest {
        val repo = PollRepository(DownloadStatus.DOWNLOADING)
        val vm = viewModel(repo)
        runCurrent()
        repo.provider!!.downloads[0] = sampleDownload(status = DownloadStatus.READY)
        advanceTimeBy(DownloadsViewModel.POLL_INTERVAL_MS)
        runCurrent()
        assertEquals(DownloadStatus.READY, vm.state.value.downloads.single().status)
        advanceTimeBy(3 * DownloadsViewModel.POLL_INTERVAL_MS)
        runCurrent()
        assertEquals(2, repo.calls.size)
    }

    @Test
    fun `ready rows do not start polling`() = runTest {
        val repo = PollRepository(DownloadStatus.READY)
        viewModel(repo)
        runCurrent()
        advanceTimeBy(3 * DownloadsViewModel.POLL_INTERVAL_MS)
        runCurrent()
        assertEquals(1, repo.calls.size)
    }

    @Test
    fun `polling waits for active refresh`() = runTest {
        val repo = PollRepository(DownloadStatus.DOWNLOADING)
        val vm = viewModel(repo)
        runCurrent()
        repo.gate = CompletableDeferred()
        vm.refresh()
        runCurrent()
        val callsDuringRefresh = repo.calls.size
        advanceTimeBy(3 * DownloadsViewModel.POLL_INTERVAL_MS)
        runCurrent()
        assertEquals(callsDuringRefresh, repo.calls.size)
        repo.gate!!.complete(Unit)
        runCurrent()
        advanceTimeBy(DownloadsViewModel.POLL_INTERVAL_MS)
        runCurrent()
        assertEquals(callsDuringRefresh + 1, repo.calls.size)
        // The poll loop never idles; stop it so runTest can finish.
        vm.viewModelScope.cancel()
    }

    @Test
    fun `failed poll keeps rows without errors and retries next tick`() = runTest {
        val repo = PollRepository(DownloadStatus.DOWNLOADING)
        val vm = viewModel(repo)
        runCurrent()
        val rows = vm.state.value.downloads
        repo.failure = IllegalStateException("offline")
        advanceTimeBy(DownloadsViewModel.POLL_INTERVAL_MS)
        runCurrent()
        assertEquals(rows, vm.state.value.downloads)
        assertNull(vm.state.value.error)
        assertNull(vm.state.value.loadError)
        assertNull(vm.state.value.pagedByTab[DownloadKind.TORRENT]?.pageError)
        repo.failure = null
        advanceTimeBy(DownloadsViewModel.POLL_INTERVAL_MS)
        runCurrent()
        assertEquals(3, repo.calls.size)
        // The poll loop never idles; stop it so runTest can finish.
        vm.viewModelScope.cancel()
    }

    @Test
    fun `polling follows the visible tab only`() = runTest {
        val repo = PollRepository(DownloadStatus.DOWNLOADING)
        repo.provider!!.downloads += sampleDownload(id = "web", kind = DownloadKind.WEB,
            status = DownloadStatus.QUEUED)
        val vm = viewModel(repo)
        runCurrent()
        vm.setTab(DownloadKind.WEB)
        runCurrent()
        val beforeTick = repo.calls.size
        advanceTimeBy(DownloadsViewModel.POLL_INTERVAL_MS)
        runCurrent()
        assertEquals(beforeTick + 1, repo.calls.size)
        assertEquals(Triple(DownloadKind.WEB, 0, true), repo.calls.last())
        // The poll loop never idles; stop it so runTest can finish.
        vm.viewModelScope.cancel()
    }

    @Test
    fun `rate limited polling resumes only on foreground`() = runTest {
        val repo = PollRepository(DownloadStatus.QUEUED)
        val vm = viewModel(repo)
        runCurrent()
        repo.failure = DebridError.RateLimited(null)
        advanceTimeBy(DownloadsViewModel.POLL_INTERVAL_MS)
        runCurrent()
        advanceTimeBy(2 * DownloadsViewModel.POLL_INTERVAL_MS)
        runCurrent()
        assertEquals(2, repo.calls.size)
        repo.failure = null
        vm.onForeground()
        advanceTimeBy(DownloadsViewModel.POLL_INTERVAL_MS)
        runCurrent()
        assertEquals(3, repo.calls.size)
        // The poll loop never idles; stop it so runTest can finish.
        vm.viewModelScope.cancel()
    }

    @Test
    fun `background stops polling when notifications are off`() = runTest {
        val repo = PollRepository(DownloadStatus.DOWNLOADING)
        val vm = viewModel(repo)
        runCurrent()
        assertEquals(1, repo.calls.size)
        vm.onBackground()
        advanceTimeBy(3 * DownloadsViewModel.POLL_INTERVAL_MS)
        runCurrent()
        assertEquals(1, repo.calls.size)
    }

    @Test
    fun `polling resumes on foreground after background`() = runTest {
        val repo = PollRepository(DownloadStatus.DOWNLOADING)
        val vm = viewModel(repo)
        runCurrent()
        vm.onBackground()
        advanceTimeBy(3 * DownloadsViewModel.POLL_INTERVAL_MS)
        runCurrent()
        assertEquals(1, repo.calls.size)
        vm.onForeground()
        advanceTimeBy(DownloadsViewModel.POLL_INTERVAL_MS)
        runCurrent()
        assertEquals(2, repo.calls.size)
        // The poll loop never idles; stop it so runTest can finish.
        vm.viewModelScope.cancel()
    }

    @Test
    fun `background polling continues when notifications are on`() = runTest {
        val repo = PollRepository(DownloadStatus.DOWNLOADING)
        repo.savedDownloadProgressNotifications = true
        val vm = viewModel(repo)
        runCurrent()
        assertTrue(vm.state.value.notificationsEnabled)
        assertEquals(1, repo.calls.size)
        vm.onBackground()
        advanceTimeBy(2 * DownloadsViewModel.POLL_INTERVAL_MS)
        runCurrent()
        assertEquals(3, repo.calls.size)
        // The poll loop never idles; stop it so runTest can finish.
        vm.viewModelScope.cancel()
    }

    @Test
    fun `signed out when no provider`() = runTest {
        val repo = FakeRepository(provider = null)
        val vm = viewModel(repo)
        advanceUntilIdle()
        assertTrue(vm.state.value.signedOut)
        assertFalse(vm.state.value.loading)
    }

    @Test
    fun `loads downloads and filters by tab and query`() = runTest {
        val repo = FakeRepository(
            provider = FakeProvider(
                downloads = mutableListOf(
                    sampleDownload(id = "1", name = "Dune Part Two 2024"),
                    sampleDownload(id = "2", name = "The Last of Us S02E05", kind = DownloadKind.WEB),
                    sampleDownload(id = "3", name = "Dune 1984", status = DownloadStatus.DOWNLOADING),
                ),
            ),
        )
        val vm = viewModel(repo)
        advanceTimeBy(1_000)
        runCurrent()
        assertFalse(vm.state.value.signedOut)
        // Only the visible (Torrents) tab loads eagerly; Web loads on
        // first visit.
        assertEquals(2, vm.state.value.downloads.size)

        // Default tab is Torrents: 2 rows.
        assertEquals(2, vm.visibleDownloads(vm.state.value).size)
        vm.setTab(DownloadKind.WEB)
        advanceTimeBy(1_000)
        runCurrent()
        assertEquals(3, vm.state.value.downloads.size)
        assertEquals(1, vm.visibleDownloads(vm.state.value).size)
        assertEquals("2", vm.visibleDownloads(vm.state.value).first().id)

        vm.setTab(DownloadKind.TORRENT)
        vm.setQuery("dune 1984")
        advanceTimeBy(1_000)
        runCurrent()
        assertEquals(1, vm.visibleDownloads(vm.state.value).size)
        vm.setQuery("zzz")
        advanceTimeBy(1_000)
        runCurrent()
        assertEquals(0, vm.visibleDownloads(vm.state.value).size)
        // The poll loop never idles; stop it so runTest can finish.
        vm.viewModelScope.cancel()
    }

    @Test
    fun `pager pages filter independently of selection and retain query after refresh`() = runTest {
        val rows = DownloadKind.entries.map { kind ->
            sampleDownload(id = "same-id", name = "Match ${kind.name}", kind = kind)
        }
        val provider = FakeProvider(downloads = rows.toMutableList())
        val vm = viewModel(FakeRepository(provider = provider))
        advanceUntilIdle()
        vm.setQuery("match")
        advanceUntilIdle()

        for (selected in DownloadKind.entries + DownloadKind.TORRENT) {
            vm.setTab(selected)
            advanceUntilIdle()
            assertEquals(selected, vm.state.value.tab)
            // Each page shows its own rows once visited; unvisited
            // pages load page 0 on first visit.
            for (page in DownloadKind.entries) {
                if (vm.state.value.pagedByTab.getValue(page).visited) {
                    assertEquals(listOf(rows[page.ordinal]), vm.visibleDownloads(vm.state.value, page))
                }
            }
        }
        // Visit every tab, then all three pages filter independently.
        for (page in DownloadKind.entries) {
            vm.setTab(page)
            advanceUntilIdle()
        }
        for (page in DownloadKind.entries) {
            assertEquals(listOf(rows[page.ordinal]), vm.visibleDownloads(vm.state.value, page))
        }
        vm.setTab(DownloadKind.WEB)
        vm.refresh()
        advanceUntilIdle()
        assertEquals(DownloadKind.WEB, vm.state.value.tab)
        assertEquals("match", vm.state.value.query)
        assertEquals(listOf(rows[1]), vm.visibleDownloads(vm.state.value))
        vm.setQuery("missing")
        advanceUntilIdle()
        DownloadKind.entries.forEach { page ->
            assertTrue(vm.visibleDownloads(vm.state.value, page).isEmpty())
        }
    }

    @Test
    fun `play with one file emits the stream url`() = runTest {
        val repo = FakeRepository(
            provider = FakeProvider(downloads = mutableListOf(sampleDownload(fileCount = 1))),
        )
        val vm = viewModel(repo)
        advanceUntilIdle()
        vm.play(vm.state.value.downloads.first())
        advanceUntilIdle()
        assertEquals("https://example.com/play/abc123", vm.state.value.playUrl)
        assertNull(vm.state.value.filePicker)
    }

    @Test
    fun `play still works on a download replaced by a sort`() = runTest {
        val provider = FakeProvider(downloads = mutableListOf(sampleDownload(fileCount = 1)))
        val vm = viewModel(FakeRepository(provider = provider))
        advanceUntilIdle()
        val captured = vm.state.value.downloads.first()
        // A sort republishes fresh instances, as production deserialization
        // does: same (kind, id), different object.
        provider.downloads = provider.downloads.map { it.copy() }.toMutableList()
        vm.setSort(DownloadSort.OLDEST)
        advanceUntilIdle()
        val republished = vm.state.value.downloads.first()
        assertNotSame(captured, republished)
        assertEquals(captured.id, republished.id)
        // The card's tap lambda still captures the pre-sort instance, and
        // the screen gates Play on isCurrentDownload — the tap must still
        // reach the download it was aimed at.
        assertTrue(vm.isCurrentDownload(captured))
        if (vm.isCurrentDownload(captured)) vm.play(captured)
        advanceUntilIdle()
        assertEquals(provider.playUrl, vm.state.value.playUrl)
    }

    @Test
    fun `cancelled file lookup clears the resolving state`() = runTest {
        val provider = FakeProvider(downloads = mutableListOf(sampleDownload(fileCount = 0)))
        provider.getDownloadFailure = CancellationException("lookup cancelled")
        val vm = viewModel(FakeRepository(provider = provider))
        advanceUntilIdle()
        vm.openDownload(vm.state.value.downloads.first())
        advanceUntilIdle()
        // Without the finally, the rethrown cancellation skipped the
        // clearing update and resolvingDownload stuck, disabling Play.
        assertNull(vm.state.value.resolvingDownload)
        assertNull(vm.state.value.playUrl)
    }

    @Test
    fun `open details follow the latest list row`() = runTest {
        val downloading = sampleDownload(status = DownloadStatus.DOWNLOADING)
        val provider = FakeProvider(downloads = mutableListOf(downloading))
        val vm = viewModel(FakeRepository(provider = provider))
        // A downloading row keeps the poll loop alive, so this test cannot
        // advanceUntilIdle until the row becomes Ready.
        advanceTimeBy(1_000)
        runCurrent()
        vm.openDownload(vm.state.value.downloads.single())
        assertEquals(DownloadStatus.DOWNLOADING, vm.state.value.filePicker?.status)

        provider.downloads[0] = downloading.copy(status = DownloadStatus.READY, progress = 1f)
        vm.refresh()
        advanceUntilIdle()
        assertEquals(DownloadStatus.READY, vm.state.value.filePicker?.status)
        assertEquals(downloading.id, vm.state.value.filePicker?.id)
        assertEquals(downloading.files, vm.state.value.filePicker?.files)

        provider.downloads[0] = downloading.copy(
            status = DownloadStatus.READY, progress = 1f, files = emptyList(),
        )
        vm.refresh()
        advanceUntilIdle()
        assertEquals(DownloadStatus.READY, vm.state.value.filePicker?.status)
        assertEquals(downloading.files, vm.state.value.filePicker?.files)
        vm.viewModelScope.cancel()
    }

    @Test
    fun `dismissing details during play cancels the request`() = runTest {
        val download = sampleDownload(fileCount = 1)
        val gate = CompletableDeferred<Unit>()
        val provider = object : DebridProvider by FakeProvider(downloads = mutableListOf(download)) {
            override suspend fun getStreamUrl(downloadId: String, fileId: String) =
                getStreamUrl(app.trove.debrid.core.DownloadRef(download.kind, downloadId), fileId)

            override suspend fun getStreamUrl(
                ref: app.trove.debrid.core.DownloadRef,
                fileId: String,
            ): Result<app.trove.debrid.core.StreamUrl> {
                gate.await()
                return Result.success(app.trove.debrid.core.StreamUrl("https://example.com/play/late"))
            }
        }
        val repo = object : TroveRepository by FakeRepository() {
            override suspend fun loadConnection() = app.trove.debrid.data.SavedConnection(null, true, provider)
        }
        val vm = viewModel(repo)
        advanceUntilIdle()
        vm.openDownload(download)
        vm.playFile(download, "1")
        runCurrent()
        assertEquals(download.id, vm.state.value.resolvingDownload?.second)
        vm.dismissFilePicker()
        gate.complete(Unit)
        advanceUntilIdle()
        assertNull(vm.state.value.filePicker)
        assertNull(vm.state.value.playUrl)
        assertNull(vm.state.value.resolvingDownload)
    }

    @Test
    fun `cancelled playback clears the resolving state`() = runTest {
        val provider = FakeProvider(downloads = mutableListOf(sampleDownload(fileCount = 1)))
        provider.throwOnStreamUrl = CancellationException("playback cancelled")
        val vm = viewModel(FakeRepository(provider = provider))
        advanceUntilIdle()
        val download = vm.state.value.downloads.first()
        vm.playFile(download, "1")
        advanceUntilIdle()
        // Without the finally, the rethrown cancellation skipped the fold
        // and resolvingDownload/resolvingFileId stuck, disabling Play.
        assertNull(vm.state.value.resolvingDownload)
        assertNull(vm.state.value.resolvingFileId)
        assertNull(vm.state.value.playUrl)
    }

    @Test
    fun `failed play shows an error and can be retried`() = runTest {
        val provider = FakeProvider(downloads = mutableListOf(sampleDownload()))
        provider.playFailure = app.trove.debrid.core.DebridError.Provider("stream", "No stream link")
        val vm = viewModel(FakeRepository(provider = provider))
        advanceUntilIdle()
        vm.play(vm.state.value.downloads.first())
        advanceUntilIdle()
        assertEquals("No stream link", vm.state.value.error)
        assertNull(vm.state.value.playUrl)
        provider.playFailure = null
        vm.play(vm.state.value.downloads.first())
        advanceUntilIdle()
        assertNull(vm.state.value.error)
        assertEquals(provider.playUrl, vm.state.value.playUrl)
    }

    @Test
    fun `blank or malformed stream links show an error`() = runTest {
        for (url in listOf("", "not a url", "file:///tmp/video", "https://")) {
            val vm = viewModel(FakeRepository(provider = FakeProvider(playUrl = url)))
            advanceUntilIdle()
            vm.play(sampleDownload())
            advanceUntilIdle()
            assertNull(vm.state.value.playUrl)
            assertFalse(vm.state.value.error.isNullOrBlank())
        }
    }

    @Test
    fun `missing provider and thrown play failure show errors`() = runTest {
        val repo = FakeRepository(provider = FakeProvider())
        val vm = viewModel(repo)
        advanceUntilIdle()
        repo.provider!!.throwOnPlay = true
        vm.play(sampleDownload())
        advanceUntilIdle()
        assertFalse(vm.state.value.error.isNullOrBlank())
        vm.clearError()
        repo.provider = null
        vm.play(sampleDownload())
        advanceUntilIdle()
        assertFalse(vm.state.value.error.isNullOrBlank())
        assertNull(vm.state.value.playUrl)
    }

    @Test
    fun `player launch error is visible after consuming the url`() = runTest {
        val vm = viewModel(FakeRepository())
        advanceUntilIdle()
        vm.play(sampleDownload())
        advanceUntilIdle()
        vm.playbackError("Couldn't open the video player")
        vm.consumePlayUrl()
        assertEquals("Couldn't open the video player", vm.state.value.error)
        assertNull(vm.state.value.playUrl)
    }

    @Test
    fun `play with several files opens the file picker`() = runTest {
        val repo = FakeRepository(
            provider = FakeProvider(downloads = mutableListOf(sampleDownload(fileCount = 3))),
        )
        val vm = viewModel(repo)
        advanceUntilIdle()
        vm.play(vm.state.value.downloads.first())
        assertEquals("11", vm.state.value.filePicker?.id)
        assertNull(vm.state.value.playUrl)
        vm.playFile(vm.state.value.downloads.first(), "2")
        advanceUntilIdle()
        assertEquals("https://example.com/play/abc123", vm.state.value.playUrl)
        assertEquals("11", vm.state.value.filePicker?.id)
        vm.dismissFilePicker()
        assertNull(vm.state.value.filePicker)
    }

    @Test
    fun `play does nothing for a download that is not ready`() = runTest {
        val repo = FakeRepository(
            provider = FakeProvider(
                downloads = mutableListOf(sampleDownload(status = DownloadStatus.DOWNLOADING)),
            ),
        )
        val vm = viewModel(repo)
        advanceTimeBy(1_000)
        runCurrent()
        vm.play(vm.state.value.downloads.first())
        advanceTimeBy(1_000)
        runCurrent()
        assertNull(vm.state.value.playUrl)
        assertNull(vm.state.value.filePicker)
        // The poll loop never idles; stop it so runTest can finish.
        vm.viewModelScope.cancel()
    }

    @Test
    fun `delete asks first, then removes and refreshes`() = runTest {
        val fake = FakeProvider(
            downloads = mutableListOf(
                sampleDownload(id = "1"),
                sampleDownload(id = "2", name = "Other"),
            ),
        )
        val repo = FakeRepository(provider = fake)
        val vm = viewModel(repo)
        advanceUntilIdle()
        vm.requestDelete(vm.state.value.downloads.first())
        assertEquals("1", vm.state.value.deleteConfirm?.id)
        assertEquals(2, vm.state.value.downloads.size)
        vm.confirmDelete()
        advanceUntilIdle()
        assertNull(vm.state.value.deleteConfirm)
        assertEquals(1, vm.state.value.downloads.size)
        assertEquals(listOf("1"), fake.deletedIds)
    }

    @Test
    fun `account changes cannot play or delete an old row in the replacement account`() = runTest {
        val old = FakeProvider(downloads = mutableListOf(sampleDownload(id = "1", name = "Old account")))
        val replacement = FakeProvider(downloads = mutableListOf(sampleDownload(id = "1", name = "New account")))
        val repo = FakeRepository(provider = old)
        val vm = viewModel(repo)
        advanceUntilIdle()
        val row = vm.state.value.downloads.single()
        vm.requestDelete(row)
        repo.provider = replacement
        vm.confirmDelete()
        vm.play(row)
        advanceUntilIdle()
        assertTrue(replacement.deletedIds.isEmpty())
        assertTrue(replacement.playedFileIds.isEmpty())
        assertNull(vm.state.value.playUrl)
        vm.refresh()
        advanceUntilIdle()
        assertEquals("New account", vm.state.value.downloads.single().name)
        assertFalse(vm.isCurrentDownload(row))
    }

    @Test
    fun `closing details during file lookup leaves the sheet closed`() = runTest {
        val details = sampleDownload()
        val gate = CompletableDeferred<Unit>()
        val provider = object : app.trove.debrid.core.DebridProvider by FakeProvider() {
            override suspend fun getDownload(id: String): Result<app.trove.debrid.core.DebridDownload> {
                gate.await()
                return Result.success(details)
            }

            // The ViewModel looks downloads up by kind-aware reference;
            // without this the delegate's default forwards to the
            // ungated string lookup and the gate below is never awaited.
            override suspend fun getDownload(ref: app.trove.debrid.core.DownloadRef): Result<app.trove.debrid.core.DebridDownload> =
                getDownload(ref.id)
        }
        val repo = object : app.trove.debrid.data.TroveRepository by FakeRepository() {
            override suspend fun loadConnection() = app.trove.debrid.data.SavedConnection(null, true, provider)
        }
        val vm = viewModel(repo)
        advanceUntilIdle()
        vm.openDownload(details.copy(files = emptyList()))
        runCurrent()
        vm.dismissFilePicker()
        gate.complete(Unit)
        advanceUntilIdle()
        assertNull(vm.state.value.filePicker)
        assertNull(vm.state.value.resolvingDownload)
    }

    @Test
    fun `refresh of a loaded list keeps rows and uses the pull indicator`() = runTest {
        val repo = FakeRepository(
            provider = FakeProvider(
                downloads = mutableListOf(sampleDownload(id = "1")),
            ),
        )
        repo.savedKey = "key"
        val vm = viewModel(repo)
        advanceUntilIdle()
        assertFalse(vm.state.value.loading)
        assertEquals(1, vm.state.value.downloads.size)
        assertEquals("Essential", vm.state.value.accountLabel)

        vm.refresh()
        // Synchronous part: rows stay, no full-screen spinner.
        assertFalse(vm.state.value.loading)
        assertTrue(vm.state.value.refreshing)
        assertEquals(1, vm.state.value.downloads.size)
        advanceUntilIdle()
        assertFalse(vm.state.value.refreshing)
        assertEquals(1, vm.state.value.downloads.size)
    }
    @Test
    fun `card opens files without playing and preserves long press deletion`() = runTest {
        val vm = viewModel(FakeRepository())
        advanceUntilIdle()
        for (count in listOf(1, 3)) {
            val download = sampleDownload(fileCount = count)
            vm.openDownload(download)
            assertEquals(download, vm.state.value.filePicker)
            assertNull(vm.state.value.playUrl)
            vm.dismissFilePicker()
            assertNull(vm.state.value.filePicker)
            vm.requestDelete(download)
            assertEquals(download, vm.state.value.deleteConfirm)
            vm.dismissDelete()
        }
    }

    @Test
    fun `empty file list is refreshed before play instead of guessing file zero`() = runTest {
        val fresh = sampleDownload(fileCount = 3)
        val vm = viewModel(FakeRepository(provider = FakeProvider(downloads = mutableListOf(fresh))))
        advanceUntilIdle()
        vm.play(fresh.copy(files = emptyList()))
        advanceUntilIdle()
        assertEquals(fresh, vm.state.value.filePicker)
        assertNull(vm.state.value.playUrl)
    }

    @Test
    fun `card can show incomplete download but cannot play its files`() = runTest {
        val vm = viewModel(FakeRepository())
        advanceTimeBy(1_000)
        runCurrent()
        val download = sampleDownload(status = DownloadStatus.DOWNLOADING)
        vm.openDownload(download)
        assertEquals(download, vm.state.value.filePicker)
        vm.playFile(download, "1")
        advanceTimeBy(1_000)
        runCurrent()
        assertNull(vm.state.value.playUrl)
    }

    @Test
    fun `missing list files resolve to the real file ID or show no files`() = runTest {
        for (count in listOf(0, 1)) {
            val fresh = sampleDownload(fileCount = count).let { download ->
                download.copy(files = download.files.map { it.copy(id = "7") })
            }
            val provider = FakeProvider(downloads = mutableListOf(fresh))
            val vm = viewModel(FakeRepository(provider = provider))
            advanceUntilIdle()
            vm.play(fresh.copy(files = emptyList()))
            advanceUntilIdle()
            assertEquals(if (count == 1) listOf("7") else emptyList<String>(), provider.playedFileIds)
            if (count == 0) {
                assertTrue(vm.state.value.error!!.contains("No files"))
                assertNull(vm.state.value.playUrl)
            } else assertEquals(provider.playUrl, vm.state.value.playUrl)
        }
    }

    @Test
    fun `rejected playback key offers Settings and never emits a URL`() = runTest {
        val provider = FakeProvider()
        provider.playFailure = app.trove.debrid.core.DebridError.AuthInvalid()
        val vm = viewModel(FakeRepository(provider = provider))
        advanceUntilIdle()
        vm.play(sampleDownload())
        advanceUntilIdle()
        assertNull(vm.state.value.playUrl)
        assertTrue(vm.state.value.authenticationRequired)
        assertTrue(vm.state.value.error!!.contains("Settings"))
        assertTrue(vm.state.value.error!!.contains("re-enter"))
        vm.clearError()
        assertFalse(vm.state.value.authenticationRequired)
    }

    @Test
    fun `bearer playback link is transient and redacted from state diagnostics`() = runTest {
        val provider = FakeProvider()
        val link = "https://example.com/requestdl?token=secret"
        provider.playUrl = link
        val vm = viewModel(FakeRepository(provider = provider))
        advanceUntilIdle()
        vm.play(sampleDownload())
        advanceUntilIdle()
        assertEquals(link, vm.state.value.playUrl)
        assertFalse(vm.state.value.toString().contains(link))
        assertNull(vm.state.value.error)
        vm.consumePlayUrl()
        assertNull(vm.state.value.playUrl)
    }

    @Test
    fun `reset clears query, restores newest and persists it`() = runTest {
        val repo = FakeRepository(
            provider = FakeProvider(downloads = mutableListOf(sampleDownload(id = "1"))),
        )
        val vm = viewModel(repo)
        advanceUntilIdle()
        vm.setSort(DownloadSort.OLDEST)
        vm.setQuery("dune")
        advanceUntilIdle()
        assertEquals(DownloadSort.OLDEST, vm.state.value.sort)
        assertEquals(DownloadSort.OLDEST, repo.savedSort)

        vm.resetSearch()
        advanceUntilIdle()
        assertEquals("", vm.state.value.query)
        assertEquals(DownloadSort.NEWEST, vm.state.value.sort)
        assertEquals(DownloadSort.NEWEST, repo.savedSort)
    }

    @Test
    fun `reset is a no-op when search is already clean`() = runTest {
        val repo = FakeRepository()
        val vm = viewModel(repo)
        advanceUntilIdle()
        vm.resetSearch()
        advanceUntilIdle()
        assertEquals("", vm.state.value.query)
        assertEquals(DownloadSort.NEWEST, vm.state.value.sort)
        assertEquals(DownloadSort.NEWEST, repo.savedSort)
    }

    @Test
    fun `prefer words rank matching downloads first`() = runTest {
        val repo = FakeRepository(
            provider = FakeProvider(downloads = mutableListOf(
                sampleDownload(id = "1", name = "Dune Part Two 2024 1080p"),
                sampleDownload(id = "2", name = "Dune Part Two 2024 x265"),
            )),
        )
        val vm = viewModel(repo)
        advanceUntilIdle()
        assertEquals(defaultPreferWords, vm.state.value.preferWords)
        // Same date on both rows, so only the prefer word decides the order.
        assertEquals(listOf("2", "1"), vm.visibleDownloads(vm.state.value).map { it.id })
    }

    @Test
    fun `show clutter files loads into state and follows settings changes`() = runTest {
        val repo = FakeRepository()
        val vm = viewModel(repo)
        advanceUntilIdle()
        assertFalse(vm.state.value.showClutterFiles)

        repo.savedShowClutterFiles = true
        vm.refresh()
        advanceUntilIdle()
        assertTrue(vm.state.value.showClutterFiles)
    }

    @Test
    fun `play keeps details visible while resolving and suppresses duplicate taps`() = runTest {
        val provider = FakeProvider()
        val vm = viewModel(FakeRepository(provider = provider))
        advanceUntilIdle()
        val download = sampleDownload()
        vm.openDownload(download)
        vm.playFile(download, download.files.first().id)
        assertEquals(download.kind to download.id, vm.state.value.resolvingDownload)
        assertEquals(download, vm.state.value.filePicker)
        vm.playFile(download, download.files.first().id)
        advanceUntilIdle()
        assertEquals(1, provider.playedFileIds.size)
        assertNull(vm.state.value.resolvingDownload)
        assertEquals(download, vm.state.value.filePicker)
        assertEquals(download.files.first().name, vm.state.value.playFileName)
        vm.dismissFilePicker()
        vm.consumePlayUrl()
        assertNull(vm.state.value.playFileName)
    }

    @Test fun `details load has a synchronous busy guard`() = runTest {
        val fresh = sampleDownload()
        val vm = viewModel(FakeRepository(provider = FakeProvider(downloads = mutableListOf(fresh))))
        advanceUntilIdle()
        vm.openDownload(fresh.copy(files = emptyList()))
        assertEquals(fresh.kind to fresh.id, vm.state.value.resolvingDownload)
        vm.openDownload(sampleDownload(id = "different", fileCount = 2))
        assertEquals(fresh.id, vm.state.value.filePicker?.id)
        advanceUntilIdle()
        assertNull(vm.state.value.resolvingDownload)
        assertEquals(fresh, vm.state.value.filePicker)
    }

    @Test fun `sign out cannot be overwritten by a late refresh`() = runTest {
        val base = FakeRepository()
        val repo = object : TroveRepository by base {
            override suspend fun listDownloads(provider: DebridProvider, bypassCache: Boolean): Result<List<DebridDownload>> {
                withContext(NonCancellable) { delay(1000) }
                return Result.success(listOf(sampleDownload()))
            }
        }
        val vm = viewModel(repo)
        runCurrent()
        base.provider = null
        vm.refresh()
        advanceUntilIdle()
        assertTrue(vm.state.value.signedOut)
        assertTrue(vm.state.value.downloads.isEmpty())
    }

    @Test fun `download kind reaches the deletion repository boundary`() = runTest {
        var deleted: DebridDownload? = null
        val repo = object : TroveRepository by FakeRepository() {
            override suspend fun delete(provider: DebridProvider, download: DebridDownload): Result<Unit> {
                deleted = download
                return Result.success(Unit)
            }
        }
        val vm = viewModel(repo); advanceUntilIdle()
        val web = sampleDownload(kind = DownloadKind.WEB)
        vm.requestDelete(web); vm.confirmDelete(); advanceUntilIdle()
        assertEquals(web, deleted)
    }

    @Test fun `successful add refresh retains rows query and tab without pull indicator`() = runTest {
        val provider = FakeProvider(downloads = mutableListOf(sampleDownload()))
        val vm = viewModel(FakeRepository(provider = provider))
        advanceUntilIdle()
        vm.setQuery("Dune")
        val before = vm.state.value.downloads
        provider.downloads.add(sampleDownload(id = "new").copy(createdAtEpochMs = 2000))
        vm.onAdded(provider.downloads.last())
        assertEquals(listOf(provider.downloads.last()) + before, vm.state.value.downloads)
        assertFalse(vm.state.value.loading)
        assertFalse(vm.state.value.refreshing)
        assertEquals(DownloadKind.TORRENT, vm.state.value.addedConfirmation)
        advanceUntilIdle()
        assertEquals("new", vm.visibleDownloads(vm.state.value).first().id)
        assertEquals("Dune", vm.state.value.query)
        vm.consumeAddedConfirmation()
        assertNull(vm.state.value.addedConfirmation)
        vm.refresh()
        assertTrue(vm.state.value.refreshing)
        advanceUntilIdle()
    }
}
