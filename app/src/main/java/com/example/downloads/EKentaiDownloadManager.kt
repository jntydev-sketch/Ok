package com.example.downloads

import android.content.Context
import android.util.Log
import com.example.network.EKentaiGalleryDetails
import com.example.network.EKentaiGalleryItem
import com.example.network.EKentaiScraper
import com.example.network.NetworkClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import com.example.network.await
import okhttp3.Call
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

object EKentaiDownloadStatus {
    const val QUEUED = "QUEUED"
    const val FETCHING_PAGES = "FETCHING_PAGES"
    const val DOWNLOADING = "DOWNLOADING"
    const val PAUSED = "PAUSED"
    const val COMPLETED = "COMPLETED"
    const val FAILED = "FAILED"

    fun isPendingOrActive(status: String): Boolean {
        return status == QUEUED || status == FETCHING_PAGES || status == DOWNLOADING
    }
}

data class EKentaiGalleryDownload(
    val id: String,
    val gid: String,
    val token: String,
    val title: String,
    val category: String,
    val uploader: String,
    val coverUrl: String,
    val galleryUrl: String,
    val status: String = EKentaiDownloadStatus.QUEUED,
    val totalPages: Int = 0,
    val downloadedPages: Int = 0,
    val downloadedBytes: Long = 0L,
    val localCoverPath: String = "",
    val localPagePaths: List<String> = emptyList(),
    val errorMessage: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val completedAt: Long = 0L
) {
    val progressFraction: Float
        get() = when {
            status == EKentaiDownloadStatus.COMPLETED -> 1f
            totalPages > 0 -> (downloadedPages.toFloat() / totalPages.toFloat()).coerceIn(0f, 1f)
            else -> 0f
        }

    fun toGalleryItem(): EKentaiGalleryItem = EKentaiGalleryItem(
        gid = gid,
        token = token,
        title = title,
        category = category,
        coverUrl = coverUrl,
        galleryUrl = galleryUrl,
        uploader = uploader,
        pages = totalPages.coerceAtLeast(localPagePaths.size)
    )
}

object EKentaiDownloadManager {
    private const val TAG = "EKentaiDownloadManager"
    private const val PREFS_NAME = "ekentai_downloads_manifest_v1"
    private const val KEY_MANIFEST = "ekentai_downloads_json"
    private const val OFFLINE_ROOT_DIR = "vault_offline_ekentai"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val manifestLock = Any()
    private val queueLock = Any()
    private val diskWriteLock = Any()
    private val initialized = AtomicBoolean(false)

    private var appContext: Context? = null
    private var activeQueueJob: Job? = null
    private val pausedIds = ConcurrentHashMap.newKeySet<String>()
    private val activeCalls = ConcurrentHashMap<String, Call>()

    private val _downloads = MutableStateFlow<List<EKentaiGalleryDownload>>(emptyList())
    val downloads: StateFlow<List<EKentaiGalleryDownload>> = _downloads.asStateFlow()

    private val _activeCount = MutableStateFlow(0)
    val activeCount: StateFlow<Int> = _activeCount.asStateFlow()

    fun initialize(context: Context) {
        val ctx = context.applicationContext
        appContext = ctx
        if (!initialized.compareAndSet(false, true)) return
        ensureOfflineRoot(ctx)
        val restored = loadManifest(ctx)
        val normalized = restored.map { entry ->
            if (EKentaiDownloadStatus.isPendingOrActive(entry.status)) {
                entry.copy(status = EKentaiDownloadStatus.PAUSED, updatedAt = System.currentTimeMillis())
            } else {
                entry
            }
        }
        synchronized(manifestLock) {
            _downloads.value = normalized
            _activeCount.value = countActive(normalized)
            if (normalized != restored) {
                saveManifestSync(ctx, normalized)
            }
        }
    }

    fun getCompletedLocalPages(gid: String, token: String): List<File>? {
        val key = EKentaiScraper.normalizeGalleryKey(gid, token)
        val entry = _downloads.value.firstOrNull { it.id == key } ?: return null
        if (entry.status != EKentaiDownloadStatus.COMPLETED || entry.localPagePaths.isEmpty()) return null
        val files = entry.localPagePaths.map { File(it) }
        return if (files.all { it.exists() && it.length() > 0L }) files else null
    }

    fun enqueueGallery(
        context: Context,
        item: EKentaiGalleryItem,
        details: EKentaiGalleryDetails? = null
    ): EKentaiGalleryDownload {
        initialize(context)
        val ctx = context.applicationContext
        val key = EKentaiScraper.normalizeGalleryKey(item)
        val now = System.currentTimeMillis()
        lateinit var result: EKentaiGalleryDownload

        synchronized(manifestLock) {
            pausedIds.remove(key)
            val current = _downloads.value.toMutableList()
            val idx = current.indexOfFirst { it.id == key }
            val existing = if (idx >= 0) current[idx] else null

            result = if (existing != null && existing.status == EKentaiDownloadStatus.COMPLETED) {
                existing
            } else if (existing != null) {
                existing.copy(
                    title = details?.title?.ifBlank { existing.title } ?: item.title.ifBlank { existing.title },
                    coverUrl = details?.coverUrl?.ifBlank { existing.coverUrl } ?: item.coverUrl.ifBlank { existing.coverUrl },
                    status = EKentaiDownloadStatus.QUEUED,
                    errorMessage = null,
                    updatedAt = now
                )
            } else {
                EKentaiGalleryDownload(
                    id = key,
                    gid = item.gid.trim(),
                    token = item.token.trim(),
                    title = details?.title?.ifBlank { item.title } ?: item.title,
                    category = details?.category?.ifBlank { item.category } ?: item.category,
                    uploader = details?.uploader?.ifBlank { item.uploader } ?: item.uploader,
                    coverUrl = details?.coverUrl?.ifBlank { item.coverUrl } ?: item.coverUrl,
                    galleryUrl = item.galleryUrl.ifBlank { EKentaiScraper.buildGalleryUrl(item.gid, item.token) },
                    status = EKentaiDownloadStatus.QUEUED,
                    totalPages = details?.totalPages?.takeIf { it > 0 } ?: item.pages,
                    createdAt = now,
                    updatedAt = now
                )
            }

            if (idx >= 0) current[idx] = result else current.add(0, result)
            _downloads.value = current
            _activeCount.value = countActive(current)
        }
        persistManifestAsync(ctx)

        if (result.status != EKentaiDownloadStatus.COMPLETED) {
            kickQueue(ctx)
        }
        return result
    }

    fun pauseGallery(context: Context, downloadId: String) {
        initialize(context)
        val ctx = context.applicationContext
        pausedIds.add(downloadId)
        activeCalls.remove(downloadId)?.cancel()
        synchronized(manifestLock) {
            val updated = _downloads.value.map { entry ->
                if (entry.id == downloadId && entry.status != EKentaiDownloadStatus.COMPLETED) {
                    entry.copy(status = EKentaiDownloadStatus.PAUSED, updatedAt = System.currentTimeMillis())
                } else {
                    entry
                }
            }
            _downloads.value = updated
            _activeCount.value = countActive(updated)
        }
        persistManifestAsync(ctx)
    }

    fun resumeOrRetryGallery(context: Context, downloadId: String) {
        initialize(context)
        val ctx = context.applicationContext
        pausedIds.remove(downloadId)
        synchronized(manifestLock) {
            val updated = _downloads.value.map { entry ->
                if (entry.id == downloadId && entry.status != EKentaiDownloadStatus.COMPLETED) {
                    entry.copy(
                        status = EKentaiDownloadStatus.QUEUED,
                        errorMessage = null,
                        updatedAt = System.currentTimeMillis()
                    )
                } else {
                    entry
                }
            }
            _downloads.value = updated
            _activeCount.value = countActive(updated)
        }
        persistManifestAsync(ctx)
        kickQueue(ctx)
    }

    fun deleteGallery(context: Context, downloadId: String) {
        initialize(context)
        val ctx = context.applicationContext
        pausedIds.add(downloadId)
        activeCalls.remove(downloadId)?.cancel()
        val target: EKentaiGalleryDownload?
        synchronized(manifestLock) {
            target = _downloads.value.firstOrNull { it.id == downloadId }
            val updated = _downloads.value.filterNot { it.id == downloadId }
            _downloads.value = updated
            _activeCount.value = countActive(updated)
        }
        scope.launch {
            persistLatestManifestSync(ctx)
            target?.let { deleteGalleryFiles(ctx, it) }
        }
    }

    fun clearCompleted(context: Context) {
        initialize(context)
        val ctx = context.applicationContext
        val completed: List<EKentaiGalleryDownload>
        synchronized(manifestLock) {
            completed = _downloads.value.filter { it.status == EKentaiDownloadStatus.COMPLETED }
            val updated = _downloads.value.filterNot { it.status == EKentaiDownloadStatus.COMPLETED }
            _downloads.value = updated
            _activeCount.value = countActive(updated)
        }
        scope.launch {
            persistLatestManifestSync(ctx)
            completed.forEach { deleteGalleryFiles(ctx, it) }
        }
    }

    @androidx.annotation.VisibleForTesting
    internal fun seedDownloadsForTesting(context: Context, entries: List<EKentaiGalleryDownload>) {
        initialize(context)
        synchronized(manifestLock) {
            _downloads.value = entries
            _activeCount.value = countActive(entries)
            saveManifestSync(context.applicationContext, entries)
        }
    }

    @androidx.annotation.VisibleForTesting
    internal fun clearAllForTesting(context: Context) {
        initialize(context)
        synchronized(manifestLock) {
            _downloads.value = emptyList()
            _activeCount.value = 0
            saveManifestSync(context.applicationContext, emptyList())
        }
    }

    private fun kickQueue(context: Context) {
        synchronized(queueLock) {
            if (activeQueueJob?.isActive == true) return
            activeQueueJob = scope.launch {
                while (isActive) {
                    val next = synchronized(queueLock) {
                        val candidate = synchronized(manifestLock) {
                            _downloads.value.firstOrNull {
                                it.status == EKentaiDownloadStatus.QUEUED && !pausedIds.contains(it.id)
                            }
                        }
                        if (candidate == null) {
                            activeQueueJob = null
                        }
                        candidate
                    } ?: break
                    processSingleGallery(context, next)
                }
            }
        }
    }

    private suspend fun processSingleGallery(context: Context, entry: EKentaiGalleryDownload) {
        val galleryDir = File(ensureOfflineRoot(context), entry.id.replace(Regex("[^a-zA-Z0-9_-]"), "_"))
        if (!galleryDir.exists()) galleryDir.mkdirs()

        updateEntry(context, entry.id) {
            it.copy(status = EKentaiDownloadStatus.FETCHING_PAGES, errorMessage = null, updatedAt = System.currentTimeMillis())
        }

        try {
            val item = entry.toGalleryItem()
            val details = EKentaiScraper.getGalleryDetails(item, thumbPage = 0, context = context)
            val allRefs = EKentaiScraper.getAllGalleryPageRefs(item, initialDetails = details, context = context)
            if (allRefs.isEmpty()) {
                throw IllegalStateException("No gallery pages found")
            }

            var localCoverPath = entry.localCoverPath
            val effectiveCoverUrl = details.coverUrl.ifBlank { entry.coverUrl }
            if (localCoverPath.isBlank() && effectiveCoverUrl.isNotBlank()) {
                val coverFile = File(galleryDir, "cover.jpg")
                if (downloadBinaryToFile(entry.id, effectiveCoverUrl, coverFile)) {
                    localCoverPath = coverFile.absolutePath
                }
            }

            val total = allRefs.size
            val savedPaths = MutableList(total) { "" }
            var totalBytes = 0L
            var doneCount = 0

            updateEntry(context, entry.id) {
                it.copy(
                    title = details.title.ifBlank { it.title },
                    coverUrl = effectiveCoverUrl,
                    localCoverPath = localCoverPath,
                    totalPages = total,
                    status = EKentaiDownloadStatus.DOWNLOADING,
                    updatedAt = System.currentTimeMillis()
                )
            }

            for ((index, ref) in allRefs.withIndex()) {
                if (pausedIds.contains(entry.id) || !existsInManifest(entry.id)) {
                    return
                }
                val pageNumStr = String.format("%04d", index + 1)
                val existingFile = galleryDir.listFiles()?.firstOrNull {
                    it.name.startsWith("page_$pageNumStr.") && it.length() > 0L
                }
                if (existingFile != null) {
                    savedPaths[index] = existingFile.absolutePath
                    totalBytes += existingFile.length()
                    doneCount++
                    updateEntry(context, entry.id) {
                        it.copy(downloadedPages = doneCount, downloadedBytes = totalBytes, updatedAt = System.currentTimeMillis())
                    }
                    continue
                }

                var resolved = EKentaiScraper.resolvePageImage(ref.pageUrl, context = context)
                var imageUrl = resolved.imageUrl
                if (imageUrl.isBlank() && !resolved.nlToken.isNullOrBlank()) {
                    resolved = EKentaiScraper.resolvePageImage(ref.pageUrl, nlParam = resolved.nlToken, forceRefresh = true, context = context)
                    imageUrl = resolved.imageUrl
                }
                if (imageUrl.isBlank()) {
                    throw IllegalStateException("Failed to resolve page ${index + 1}")
                }

                val ext = inferExt(imageUrl)
                var targetFile = File(galleryDir, "page_$pageNumStr.$ext")
                var downloaded = downloadBinaryToFile(entry.id, imageUrl, targetFile)
                if (pausedIds.contains(entry.id) || !existsInManifest(entry.id)) {
                    return
                }
                if (!downloaded && !resolved.nlToken.isNullOrBlank()) {
                    val fallback = EKentaiScraper.resolvePageImage(ref.pageUrl, nlParam = resolved.nlToken, forceRefresh = true, context = context)
                    if (fallback.imageUrl.isNotBlank()) {
                        val fallbackExt = inferExt(fallback.imageUrl)
                        targetFile = File(galleryDir, "page_$pageNumStr.$fallbackExt")
                        downloaded = downloadBinaryToFile(entry.id, fallback.imageUrl, targetFile)
                    }
                }
                if (pausedIds.contains(entry.id) || !existsInManifest(entry.id)) {
                    return
                }
                if (!downloaded || !targetFile.exists() || targetFile.length() <= 0L) {
                    throw IllegalStateException("Failed to download page ${index + 1}")
                }

                savedPaths[index] = targetFile.absolutePath
                totalBytes += targetFile.length()
                doneCount++
                updateEntry(context, entry.id) {
                    it.copy(
                        downloadedPages = doneCount,
                        downloadedBytes = totalBytes,
                        updatedAt = System.currentTimeMillis()
                    )
                }
            }

            if (pausedIds.contains(entry.id) || !existsInManifest(entry.id)) {
                return
            }

            val now = System.currentTimeMillis()
            updateEntry(context, entry.id) {
                it.copy(
                    status = EKentaiDownloadStatus.COMPLETED,
                    downloadedPages = total,
                    totalPages = total,
                    downloadedBytes = totalBytes,
                    localPagePaths = savedPaths,
                    errorMessage = null,
                    completedAt = now,
                    updatedAt = now
                )
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Log.e(TAG, "Gallery download failed (${entry.id}): ${t.message}", t)
            if (!pausedIds.contains(entry.id) && existsInManifest(entry.id)) {
                updateEntry(context, entry.id) {
                    it.copy(
                        status = EKentaiDownloadStatus.FAILED,
                        errorMessage = t.message ?: "Download failed",
                        updatedAt = System.currentTimeMillis()
                    )
                }
            }
        }
    }

    private suspend fun downloadBinaryToFile(downloadId: String, url: String, destFile: File): Boolean {
        val tmp = File(destFile.parentFile, "${destFile.name}.part")
        return try {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", EKentaiScraper.effectiveUserAgent())
                .header("Referer", "${EKentaiScraper.BASE_URL}/")
                .build()
            val call = NetworkClient.downloadClient.newCall(req)
            activeCalls[downloadId] = call
            try {
                call.await().use { resp ->
                    if (!resp.isSuccessful) return false
                    val body = resp.body ?: return false
                    FileOutputStream(tmp).use { out ->
                        body.byteStream().use { input ->
                            input.copyTo(out)
                        }
                    }
                }
            } finally {
                activeCalls.remove(downloadId, call)
            }
            if (pausedIds.contains(downloadId) || !existsInManifest(downloadId)) {
                tmp.delete()
                return false
            }
            if (tmp.exists() && tmp.length() > 0L) {
                if (destFile.exists()) destFile.delete()
                tmp.renameTo(destFile)
            } else {
                tmp.delete()
                false
            }
        } catch (ce: CancellationException) {
            tmp.delete()
            throw ce
        } catch (_: Throwable) {
            tmp.delete()
            false
        }
    }

    private fun inferExt(url: String): String {
        val clean = url.substringBefore('?').substringAfterLast('.', "").lowercase()
        return when (clean) {
            "png", "webp", "gif", "jpeg", "jpg" -> clean
            else -> "jpg"
        }
    }

    private fun existsInManifest(id: String): Boolean {
        synchronized(manifestLock) {
            return _downloads.value.any { it.id == id }
        }
    }

    private fun updateEntry(
        context: Context,
        id: String,
        transform: (EKentaiGalleryDownload) -> EKentaiGalleryDownload
    ) {
        val snapshot = synchronized(manifestLock) {
            val updated = _downloads.value.map { if (it.id == id) transform(it) else it }
            _downloads.value = updated
            _activeCount.value = countActive(updated)
            updated
        }
        saveManifestSync(context, snapshot)
    }

    private fun persistManifestAsync(context: Context) {
        scope.launch {
            persistLatestManifestSync(context)
        }
    }

    private fun persistLatestManifestSync(context: Context) {
        val snapshot = synchronized(manifestLock) { _downloads.value }
        saveManifestSync(context, snapshot)
    }

    private fun countActive(list: List<EKentaiGalleryDownload>): Int {
        return list.count { EKentaiDownloadStatus.isPendingOrActive(it.status) }
    }

    private fun ensureOfflineRoot(context: Context): File {
        val root = File(context.filesDir, OFFLINE_ROOT_DIR)
        if (!root.exists()) root.mkdirs()
        val nomedia = File(root, ".nomedia")
        if (!nomedia.exists()) runCatching { nomedia.createNewFile() }
        return root
    }

    private fun deleteGalleryFiles(context: Context, entry: EKentaiGalleryDownload) {
        runCatching {
            val dir = File(ensureOfflineRoot(context), entry.id.replace(Regex("[^a-zA-Z0-9_-]"), "_"))
            if (dir.exists()) dir.deleteRecursively()
        }
    }

    private fun saveManifestSync(context: Context, list: List<EKentaiGalleryDownload>) {
        synchronized(diskWriteLock) {
            runCatching {
            val arr = JSONArray()
            for (item in list) {
                arr.put(
                    JSONObject().apply {
                        put("id", item.id)
                        put("gid", item.gid)
                        put("token", item.token)
                        put("title", item.title)
                        put("category", item.category)
                        put("uploader", item.uploader)
                        put("coverUrl", item.coverUrl)
                        put("galleryUrl", item.galleryUrl)
                        put("status", item.status)
                        put("totalPages", item.totalPages)
                        put("downloadedPages", item.downloadedPages)
                        put("downloadedBytes", item.downloadedBytes)
                        put("localCoverPath", item.localCoverPath)
                        put("localPagePaths", JSONArray(item.localPagePaths))
                        put("errorMessage", item.errorMessage.orEmpty())
                        put("createdAt", item.createdAt)
                        put("updatedAt", item.updatedAt)
                        put("completedAt", item.completedAt)
                    }
                )
            }
                context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .edit()
                    .putString(KEY_MANIFEST, arr.toString())
                    .commit()
            }
        }
    }

    private fun loadManifest(context: Context): List<EKentaiGalleryDownload> {
        return runCatching {
            val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString(KEY_MANIFEST, null) ?: return emptyList()
            val arr = JSONArray(raw)
            val result = ArrayList<EKentaiGalleryDownload>(arr.length())
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val gid = obj.optString("gid", "").trim()
                val token = obj.optString("token", "").trim()
                if (gid.isEmpty() || token.isEmpty()) continue
                val pagesArr = obj.optJSONArray("localPagePaths") ?: JSONArray()
                val pagePaths = List(pagesArr.length()) { idx -> pagesArr.optString(idx) }.filter { it.isNotBlank() }
                result.add(
                    EKentaiGalleryDownload(
                        id = obj.optString("id", EKentaiScraper.normalizeGalleryKey(gid, token)),
                        gid = gid,
                        token = token,
                        title = obj.optString("title", ""),
                        category = obj.optString("category", ""),
                        uploader = obj.optString("uploader", ""),
                        coverUrl = obj.optString("coverUrl", ""),
                        galleryUrl = obj.optString("galleryUrl", EKentaiScraper.buildGalleryUrl(gid, token)),
                        status = obj.optString("status", EKentaiDownloadStatus.PAUSED),
                        totalPages = obj.optInt("totalPages", 0),
                        downloadedPages = obj.optInt("downloadedPages", 0),
                        downloadedBytes = obj.optLong("downloadedBytes", 0L),
                        localCoverPath = obj.optString("localCoverPath", ""),
                        localPagePaths = pagePaths,
                        errorMessage = obj.optString("errorMessage", "").takeIf { it.isNotBlank() },
                        createdAt = obj.optLong("createdAt", System.currentTimeMillis()),
                        updatedAt = obj.optLong("updatedAt", System.currentTimeMillis()),
                        completedAt = obj.optLong("completedAt", 0L)
                    )
                )
            }
            result
        }.getOrDefault(emptyList())
    }
}
