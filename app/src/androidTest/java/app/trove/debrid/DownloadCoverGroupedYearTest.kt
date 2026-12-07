package app.trove.debrid

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import app.trove.debrid.core.DebridDownload
import app.trove.debrid.core.DebridService
import app.trove.debrid.core.DownloadKind
import app.trove.debrid.core.DownloadStatus
import app.trove.debrid.ui.downloads.DownloadCover
import org.junit.Rule
import org.junit.Test

class DownloadCoverGroupedYearTest {
    @get:Rule val rule = createComposeRule()

    @Test fun coverRendersBraceWrappedYear() {
        val download = DebridDownload(
            id = "synthetic",
            service = DebridService.TORBOX,
            name = "Title {2020} 2021 1080p.mkv",
            sizeBytes = 100L,
            status = DownloadStatus.READY,
            progress = 1f,
            kind = DownloadKind.WEB,
        )

        rule.setContent { MaterialTheme { DownloadCover(download) } }

        rule.onNodeWithText("Title").assertExists()
        rule.onNodeWithText("2020 · 1080p").assertExists()
    }
}
