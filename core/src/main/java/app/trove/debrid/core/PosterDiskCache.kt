package app.trove.debrid.core

import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.CancellationException

/** Encoded public poster bytes only. Call from a background dispatcher, including construction. */
class PosterDiskCache(
    private val directory: File,
    private val maxBytes: Long = 32L * 1024 * 1024,
    private val now: () -> Long = System::currentTimeMillis,
) {
    companion object {
        const val MAX_ENTRY_BYTES = 4 * 1024 * 1024
        private const val HEX = "0123456789abcdef"
        private val keyPattern = Regex("[0-9a-f]{64}")
    }

    private var lastAccess = runCatching {
        directory.listFiles()?.maxOfOrNull { it.lastModified() } ?: 0L
    }.getOrDefault(0L)

    private fun file(url: String): File? = publicPosterUrl(url)?.let {
        val hash = MessageDigest.getInstance("SHA-256").digest(it.toByteArray(Charsets.UTF_8))
        val key = buildString(64) {
            for (byte in hash) {
                append(HEX[(byte.toInt() ushr 4) and 15])
                append(HEX[byte.toInt() and 15])
            }
        }
        File(directory, key)
    }

    private fun touch(file: File) {
        lastAccess = maxOf(now(), lastAccess + 1, file.lastModified() + 1)
        file.setLastModified(lastAccess)
    }

    @Synchronized
    fun get(url: String): ByteArray? = runCatching {
        val file = file(url) ?: return null
        if (!file.isFile) return null
        val size = file.length()
        if (size !in 1..minOf(MAX_ENTRY_BYTES.toLong(), maxBytes)) {
            file.delete()
            return null
        }
        // One bounded buffer; reject truncation/growth rather than allocating unbounded bytes.
        val bytes = ByteArray(size.toInt())
        val complete = file.inputStream().use { input ->
            var offset = 0
            while (offset < bytes.size) {
                val count = input.read(bytes, offset, bytes.size - offset)
                if (count < 0) break
                offset += count
            }
            offset == bytes.size && input.read() == -1
        }
        if (!complete) {
            file.delete()
            return null
        }
        touch(file)
        bytes
    }.getOrNull()

    @Synchronized
    fun put(url: String, bytes: ByteArray) {
        runCatching {
            val target = file(url) ?: return
            if (bytes.isEmpty() || bytes.size > MAX_ENTRY_BYTES || bytes.size > maxBytes) return
            if (!directory.isDirectory && !directory.mkdirs()) return
            // Remove abandoned writes and evict before allocating the temporary file.
            if (target.exists() && !target.delete()) return
            val entries = directory.listFiles()?.filter {
                if (it.name.endsWith(".tmp")) it.delete()
                keyPattern.matches(it.name) && it.isFile
            } ?: return
            var total = entries.sumOf { it.length() }
            // Only read mtimes under pressure, once per entry, not once per comparison.
            if (total + bytes.size > maxBytes) {
                val oldestFirst = entries.map { it to it.lastModified() }.sortedBy { it.second }
                for ((entry, _) in oldestFirst) {
                    if (total + bytes.size <= maxBytes) break
                    val size = entry.length()
                    if (entry.delete()) total -= size
                }
            }
            if (total + bytes.size > maxBytes) return
            val temp = File.createTempFile(target.name, ".tmp", directory)
            try {
                temp.writeBytes(bytes)
                if (temp.renameTo(target)) touch(target)
            } finally {
                temp.delete()
            }
        }
    }

    @Synchronized
    internal fun move(from: String, to: String) {
        runCatching {
            val source = file(from) ?: return
            val target = file(to) ?: return
            if (!target.isFile) source.renameTo(target)
        }
    }

    @Synchronized
    fun remove(url: String) { runCatching { file(url)?.delete() } }
}

/**
 * These renditions identify the same TMDB poster. Retain the requested URL
 * for fetching and accept cached bytes at any of the three sizes.
 */
fun posterCacheKey(url: String): String = tmdbPosterRendition.replace(url, "$1w185$2")

/** Only upgrade known TMDB paths; all other public hosts keep their original URL. */
fun detailPosterUrl(url: String): String = tmdbPosterRendition.replace(url, "$1w500$2")

private val tmdbPosterRendition =
    Regex("^(https://image\\.tmdb\\.org/t/p/)(?:w185|w342|w500)(/[^/?#]+)$")

/** Decode is injected so corrupt-image fallback is tested on the JVM without Android. */
class PosterSource<T : Any>(
    private val disk: PosterDiskCache?,
    private val fetch: suspend (String) -> ByteArray,
    private val decode: (ByteArray) -> T?,
) {
    suspend fun load(url: String, detail: Boolean = false): T? {
        if (publicPosterUrl(url) == null) return null
        val request = if (detail) detailPosterUrl(url) else url
        val key = if (detail) request else posterCacheKey(url)
        val candidates = if (!detail && tmdbPosterRendition.matches(url)) {
            listOf(key, key.replace("/t/p/w185/", "/t/p/w342/"), key.replace("/t/p/w185/", "/t/p/w500/"))
        } else listOf(key)
        for (candidate in candidates) {
            val bytes = disk?.get(candidate) ?: continue
            val value = try { decode(bytes) }
                catch (e: CancellationException) { throw e }
                catch (_: Exception) { null }
            if (value != null) {
                // A row may reuse a full-size poster but must not consume its disk entry.
                if (candidate != key && candidate != detailPosterUrl(url)) disk?.move(candidate, key)
                return value
            }
            disk?.remove(candidate)
        }
        val bytes = try {
            fetch(request)
        } catch (error: DebridError.Provider) {
            // A missing thumbnail does not mean the larger rendition is missing too.
            if (!detail && request != detailPosterUrl(url) && error.code == "http404") {
                return load(url, detail = true)
            }
            throw error
        }
        if (bytes.size > PosterDiskCache.MAX_ENTRY_BYTES) return null
        val value = decode(bytes) ?: return null
        disk?.put(if (request == detailPosterUrl(url)) request else key, bytes)
        return value
    }
}
