package app.trove.debrid.core.update

import org.junit.Assert.*
import org.junit.Test

class ReleaseManifestParserTest {
    private val hash = "a".repeat(64)
    private val hashLine = "SHA-256: $hash"

    private fun fixture(
        tag: String = "v0.2.0",
        code: String = "20",
        beta: Boolean = false,
        hashLines: String = "",
        sidecar: Boolean = true,
        digest: String? = "sha256:$hash",
    ): String {
        val apk = "Trove-$tag.apk"
        val url = "${UpdatePolicy.RELEASES}/download/$tag/$apk"
        val digestField = digest?.let { ""","digest":"$it"""" }.orEmpty()
        val checksumAsset = """,{"name":"$apk.sha256","state":"uploaded","size":${67 + apk.length},"browser_download_url":"$url.sha256"}"""
        return """{"tag_name":"$tag","name":"Trove $tag","body":"Notes\n\n${hashLines}Android-Version-Code: $code\n",
            "draft":false,"prerelease":$beta,"html_url":"${UpdatePolicy.RELEASES}/tag/$tag","assets":[
            {"name":"source.zip","state":"uploaded","size":1,"browser_download_url":"https://unused.invalid"},
            {"name":"$apk","state":"uploaded","size":3,"browser_download_url":"$url"$digestField}${if (sidecar) checksumAsset else ""}]}"""
    }

    @Test fun readsStrictReleaseAndStripsTrailer() {
        val release = ReleaseManifestParser.parse(fixture(), UpdateChannel.STABLE).single()
        assertEquals(20L, release.versionCode)
        assertEquals(3L, release.size)
        assertEquals("Notes", release.notes)
    }

    @Test fun parsesDigestAndOptionalSidecarIndependently() {
        for (hasDigest in listOf(false, true)) {
            for (hasSidecar in listOf(false, true)) {
                val body = fixture(digest = if (hasDigest) "sha256:$hash" else null, sidecar = hasSidecar)
                val release = ReleaseManifestParser.parse(body, UpdateChannel.STABLE).single()
                assertEquals(if (hasDigest) hash else "", release.sha256)
                assertEquals(if (hasSidecar) "${release.apkUrl}.sha256" else "", release.checksumUrl)
                assertEquals("Notes", release.notes)
            }
        }
    }

    @Test fun ignoresNotesHashesAndPreservesDisplayedText() {
        for (line in listOf(hashLine, "SHA-256: garbage", "$hashLine\\nMore notes\\n$hashLine")) {
            for (digest in listOf(null, "sha256:${"b".repeat(64)}")) {
                val release = ReleaseManifestParser.parse(
                    fixture(hashLines = "$line\\n", digest = digest), UpdateChannel.STABLE).single()
                assertEquals(digest?.removePrefix("sha256:").orEmpty(), release.sha256)
                assertEquals("Notes\n\n" + line.replace("\\n", "\n"), release.notes)
            }
        }
    }

    @Test fun rejectsMalformedDigestsEvenWithSidecar() {
        for (digest in listOf("sha512:$hash", "sha256:${hash.uppercase()}", "sha256:${hash.dropLast(1)}",
            "sha256:${hash}a", "sha256:$hash ", " sha256:$hash", "")) {
            val result = runCatching {
                ReleaseManifestParser.parse(fixture(digest = digest), UpdateChannel.STABLE)
            }
            assertTrue(digest, result.exceptionOrNull() is InvalidReleaseAssets)
        }
        for (value in listOf("null", "42", "true", "{}")) {
            val body = fixture().replace("\"digest\":\"sha256:$hash\"", "\"digest\":$value")
            assertTrue(runCatching { ReleaseManifestParser.parse(body, UpdateChannel.STABLE) }
                .exceptionOrNull() is InvalidReleaseAssets)
        }
    }

    @Test fun rejectsWrongSidecarSizeEvenWithDigest() {
        val size = 67 + "Trove-v0.2.0.apk".length
        val body = fixture().replace("\"size\":$size", "\"size\":${size - 1}")
        val result = runCatching { ReleaseManifestParser.parse(body, UpdateChannel.STABLE) }
        assertTrue(result.exceptionOrNull() is InvalidReleaseAssets)
    }

    @Test fun channelRulesApplyEvenWhenFlagsAreInconsistent() {
        val beta = fixture("v0.2.0-beta.1", "23")
        assertTrue(runCatching { ReleaseManifestParser.parse(beta, UpdateChannel.STABLE) }.isFailure)
        val feed = "[${fixture(beta = true)},$beta,${fixture().replace("\"draft\":false", "\"draft\":true")}]"
        assertEquals(listOf(20L, 23L), ReleaseManifestParser.parse(feed, UpdateChannel.BETA).map { it.versionCode })
        assertTrue(ReleaseManifestParser.parse("[]", UpdateChannel.BETA).isEmpty())
    }

    @Test fun rejectsMalformedMetadata() {
        for (code in listOf("0", "-1", "01", "20.1", "9223372036854775808", "20\\nSecond line",
            "20\\nAndroid-Version-Code: 21")) {
            assertTrue(code, runCatching { ReleaseManifestParser.parse(fixture(code = code), UpdateChannel.STABLE) }.isFailure)
        }
        for (body in listOf(fixture() + "{}", fixture().replace("\"draft\":false", "\"draft\":false,\"draft\":false"))) {
            assertTrue(runCatching { ReleaseManifestParser.parse(body, UpdateChannel.STABLE) }.isFailure)
        }
    }

    @Test fun rejectsMissingDuplicateAndInvalidAssets() {
        val manifest = fixture()
        val apk = manifest.substringAfter("https://unused.invalid\"},").substringBeforeLast("},") + "}"
        val duplicateSidecar = manifest.removeSuffix("]}") + "," + manifest.substringAfterLast("},")
        for (body in listOf(manifest.replace("\"assets\":[", "\"assets\":[$apk,"),
            manifest.replace("\"Trove-v0.2.0.apk\"", "\"missing.apk\""),
            duplicateSidecar, manifest.replace("\"size\":3", "\"size\":0"),
            fixture().replace("\"size\":3", "\"size\":999999999"),
            fixture().replace("/download/v0.2.0/", "/download/v0.3.0/"))) {
            assertTrue(runCatching { ReleaseManifestParser.parse(body, UpdateChannel.STABLE) }.exceptionOrNull() is InvalidReleaseAssets)
        }
    }
}
