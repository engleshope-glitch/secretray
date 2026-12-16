package com.galaxycleaner.data

import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import android.util.LruCache
import android.util.Size
import com.galaxycleaner.core.logic.CameraGuard
import com.galaxycleaner.core.logic.EmptyFolderFinder
import com.galaxycleaner.core.logic.FileMerge
import com.galaxycleaner.core.logic.JunkRules
import com.galaxycleaner.core.logic.RecordingRules
import com.galaxycleaner.core.model.FileSource
import com.galaxycleaner.core.model.JunkCategory
import com.galaxycleaner.core.model.MediaFile
import com.galaxycleaner.core.model.ScanFolder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

/** 빈 폴더 한 건(저장소 상대 경로). */
data class EmptyFolder(val relativePath: String, val displayName: String)

data class JunkScanResult(
    val groups: Map<JunkCategory, List<MediaFile>> = emptyMap(),
    val emptyFolders: List<EmptyFolder> = emptyList(),
) {
    val allFiles: List<MediaFile> get() = groups.values.flatten()
    val totalBytes: Long get() = allFiles.sumOf { it.sizeBytes }
}

/**
 * 미디어(사진·오디오)는 MediaStore 로, 찌꺼기·빈 폴더는 (권한이 있을 때) 파일 시스템으로 찾는다.
 */
class StorageScanner(private val context: Context) {

    private val resolver get() = context.contentResolver

    private val usesRelativePath: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q

    // ---------------------------------------------------------------- 스크린샷

    suspend fun scanScreenshots(
        folders: Set<ScanFolder>,
        onProgress: (Float) -> Unit = {},
    ): List<MediaFile> = withContext(Dispatchers.IO) {
        if (folders.isEmpty()) return@withContext emptyList()

        onProgress(0.15f)
        val rows = queryRows(
            collection = MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            selection = folderSelection(folders.size),
            selectionArgs = folderSelectionArgs(folders),
        )
        onProgress(0.7f)

        val candidates = rows
            .filter { row -> folders.any { it.contains(row.path) } }
            .filterNot { CameraGuard.isProtected(it.path) }
            .map { it.toMediaFile() }
            .sortedByDescending { it.lastModified }

        onProgress(1f)
        candidates
    }

    // ---------------------------------------------------------------- 통화 녹음

    suspend fun scanRecordings(
        allowRecordingsRootFallback: Boolean = true,
        onProgress: (Float) -> Unit = {},
    ): List<MediaFile> = withContext(Dispatchers.IO) {
        onProgress(0.2f)
        val rows = queryRows(collection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI)
        onProgress(0.75f)

        val all = rows.map { it.toMediaFile() }.filter { it.isAudio }
        val callRecordings = all.filter { RecordingRules.isCallRecording(it) }

        val result = if (callRecordings.isEmpty() && allowRecordingsRootFallback) {
            // 통화 폴더 이름이 다른 기기(예: Recordings/ 아래 전부)를 위한 보조 규칙.
            all.filter { RecordingRules.isUnderRecordingsRoot(it.path) }
        } else {
            callRecordings
        }

        onProgress(1f)
        result.sortedByDescending { it.lastModified }
    }

    // ---------------------------------------------------------------- 찌꺼기

    suspend fun scanJunk(
        now: Long,
        allFilesAccess: Boolean,
        onProgress: (Float) -> Unit = {},
    ): JunkScanResult = withContext(Dispatchers.IO) {
        onProgress(0.1f)

        val mediaStoreFiles = queryRows(
            collection = MediaStore.Files.getContentUri("external"),
            selection = junkSelection(),
            selectionArgs = junkSelectionArgs(),
        ).map { it.toMediaFile() }

        var walked = FileSystemScanner.WalkResult()
        if (allFilesAccess) {
            onProgress(0.3f)
            walked = FileSystemScanner().walk(externalRootFile("Download"))
            onProgress(0.7f)
        }

        val merged = FileMerge.dedupe(mediaStoreFiles + walked.files)
        val groups = JunkRules.classifyAll(merged, now)

        val emptyFolders = if (allFilesAccess) {
            EmptyFolderFinder.findEmptyFolders(walked.dirs, walked.dirsWithFiles)
                .filterNot { it.equals("Download", ignoreCase = true) }
                .filterNot { CameraGuard.isProtected(it) }
                .map { path ->
                    EmptyFolder(
                        relativePath = path,
                        displayName = path.substringAfterLast('/'),
                    )
                }
        } else {
            emptyList()
        }

        onProgress(1f)
        JunkScanResult(
            groups = groups.mapValues { (_, files) -> files.sortedByDescending { it.lastModified } },
            emptyFolders = emptyFolders,
        )
    }

    // ---------------------------------------------------------------- 조회 유틸

    private data class Row(
        val id: Long,
        val displayName: String,
        val path: String,
        val sizeBytes: Long,
        val lastModified: Long,
        val mimeType: String?,
        val uri: Uri,
    ) {
        fun toMediaFile(): MediaFile = MediaFile(
            id = "ms:$id",
            uri = uri.toString(),
            displayName = displayName,
            path = path,
            sizeBytes = sizeBytes,
            lastModified = lastModified,
            mimeType = mimeType,
            source = FileSource.MEDIA_STORE,
        )
    }

    @Suppress("DEPRECATION")
    private fun queryRows(
        collection: Uri,
        selection: String? = null,
        selectionArgs: Array<String>? = null,
    ): List<Row> {
        val pathColumn = if (usesRelativePath) {
            MediaStore.MediaColumns.RELATIVE_PATH
        } else {
            MediaStore.MediaColumns.DATA
        }
        val projection = arrayOf(
            MediaStore.MediaColumns._ID,
            MediaStore.MediaColumns.DISPLAY_NAME,
            pathColumn,
            MediaStore.MediaColumns.SIZE,
            MediaStore.MediaColumns.DATE_MODIFIED,
            MediaStore.MediaColumns.MIME_TYPE,
        )

        // 휴지통으로 보낸 항목은 목록에서 숨긴다(Android 11+).
        val effectiveSelection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            if (selection.isNullOrBlank()) {
                "${MediaStore.MediaColumns.IS_TRASHED} = 0"
            } else {
                "($selection) AND ${MediaStore.MediaColumns.IS_TRASHED} = 0"
            }
        } else {
            selection
        }

        val rows = ArrayList<Row>()
        try {
            resolver.query(
                collection,
                projection,
                effectiveSelection,
                selectionArgs,
                "${MediaStore.MediaColumns.DATE_MODIFIED} DESC",
            )?.use { cursor ->
                val idIndex = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
                val nameIndex = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
                val pathIndex = cursor.getColumnIndex(pathColumn)
                val sizeIndex = cursor.getColumnIndex(MediaStore.MediaColumns.SIZE)
                val modifiedIndex = cursor.getColumnIndex(MediaStore.MediaColumns.DATE_MODIFIED)
                val mimeIndex = cursor.getColumnIndex(MediaStore.MediaColumns.MIME_TYPE)

                while (cursor.moveToNext() && rows.size < MAX_ROWS) {
                    val id = cursor.getLong(idIndex)
                    val displayName = cursor.getString(nameIndex) ?: continue
                    val rawPath = if (pathIndex >= 0) cursor.getString(pathIndex) ?: "" else ""

                    val relativePath = if (usesRelativePath) {
                        if (rawPath.isBlank()) {
                            displayName
                        } else {
                            rawPath.trimEnd('/') + "/" + displayName
                        }
                    } else {
                        CameraGuard.toRelativePath(rawPath).ifBlank { displayName }
                    }

                    val size = if (sizeIndex >= 0) cursor.getLong(sizeIndex) else 0L
                    val modifiedSeconds = if (modifiedIndex >= 0) cursor.getLong(modifiedIndex) else 0L
                    val mime = if (mimeIndex >= 0) cursor.getString(mimeIndex) else null

                    rows += Row(
                        id = id,
                        displayName = displayName,
                        path = relativePath,
                        sizeBytes = size,
                        lastModified = modifiedSeconds * 1000L,
                        mimeType = mime,
                        uri = ContentUris.withAppendedId(collection, id),
                    )
                }
            }
        } catch (security: SecurityException) {
            Log.w(TAG, "저장소 조회 권한이 없습니다.", security)
        } catch (error: Exception) {
            Log.w(TAG, "저장소 조회 실패: ${collection}", error)
        }
        return rows
    }

    @Suppress("DEPRECATION")
    private fun folderSelection(folderCount: Int): String {
        val column = if (usesRelativePath) {
            MediaStore.MediaColumns.RELATIVE_PATH
        } else {
            MediaStore.MediaColumns.DATA
        }
        return (0 until folderCount).joinToString(" OR ") { "$column LIKE ?" }
    }

    private fun folderSelectionArgs(folders: Set<ScanFolder>): Array<String> = folders.map { folder ->
        if (usesRelativePath) "${folder.relativePath}/%" else "%/${folder.relativePath}/%"
    }.toTypedArray()

    @Suppress("DEPRECATION")
    private fun junkSelection(): String {
        val column = if (usesRelativePath) {
            MediaStore.MediaColumns.RELATIVE_PATH
        } else {
            MediaStore.MediaColumns.DATA
        }
        return JunkRules.JUNK_ROOTS.joinToString(" OR ") { "$column LIKE ?" }
    }

    private fun junkSelectionArgs(): Array<String> = JunkRules.JUNK_ROOTS.map { root ->
        if (usesRelativePath) "$root/%" else "%/$root/%"
    }.toTypedArray()

    // ---------------------------------------------------------------- 썸네일

    suspend fun loadThumbnail(file: MediaFile, sizePx: Int): Bitmap? = withContext(Dispatchers.IO) {
        runCatching { thumbnail(file, sizePx) }.getOrNull()
    }

    @Suppress("DEPRECATION")
    private fun thumbnail(file: MediaFile, sizePx: Int): Bitmap? {
        val uri = Uri.parse(file.uri)
        if (uri.scheme == "content") {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                return resolver.loadThumbnail(uri, Size(sizePx, sizePx), null)
            }
            val id = ContentUris.parseId(uri)
            return MediaStore.Images.Thumbnails.getThumbnail(
                resolver,
                id,
                MediaStore.Images.Thumbnails.MINI_KIND,
                null,
            )
        }

        val path = uri.path ?: return null
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, options)
        val sample = if (options.outWidth > 0) {
            (options.outWidth / sizePx).coerceAtLeast(1)
        } else {
            1
        }
        val decodeOptions = BitmapFactory.Options().apply { inSampleSize = sample }
        return BitmapFactory.decodeFile(path, decodeOptions)
    }

    private fun externalRootFile(relative: String): File =
        File(Environment.getExternalStorageDirectory(), relative)

    companion object {
        private const val TAG = "StorageScanner"
        private const val MAX_ROWS = 30_000
    }
}

/** MediaStore 썸네일 캐시. 목록을 스크롤해도 다시 디코딩하지 않는다. */
class ThumbnailLoader(private val scanner: StorageScanner) {
    private val cache = object : LruCache<String, Bitmap>(48 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount / 1024
    }

    suspend fun load(file: MediaFile, sizePx: Int): Bitmap? {
        cache.get(file.id)?.let { return it }
        val bitmap = scanner.loadThumbnail(file, sizePx) ?: return null
        cache.put(file.id, bitmap)
        return bitmap
    }
}

/**
 * 전체 파일 접근 권한이 있을 때만 쓰는 보조 스캐너.
 * MediaStore 가 숨기는 파일(.tmp, .log, 점으로 시작하는 파일)과 빈 폴더를 찾는다.
 */
class FileSystemScanner {

    data class WalkResult(
        val files: List<MediaFile> = emptyList(),
        val dirs: List<String> = emptyList(),
        val dirsWithFiles: Set<String> = emptySet(),
    )

    fun walk(root: File, maxDepth: Int = 8): WalkResult {
        val files = ArrayList<MediaFile>()
        val dirs = ArrayList<String>()
        val dirsWithFiles = HashSet<String>()
        val visited = HashSet<String>()

        fun visit(dir: File, depth: Int) {
            val canonical = runCatching { dir.canonicalPath }.getOrElse { dir.absolutePath }
            if (!visited.add(canonical)) return

            val relativeDir = CameraGuard.toRelativePath(dir.absolutePath)
            if (relativeDir.isBlank()) return
            dirs += relativeDir

            val children = runCatching { dir.listFiles() }.getOrNull() ?: return
            var hasFile = false

            for (child in children) {
                when {
                    child.isFile -> {
                        hasFile = true
                        val relativePath = "$relativeDir/${child.name}"
                        files += MediaFile(
                            id = "fs:$relativePath",
                            uri = Uri.fromFile(child).toString(),
                            displayName = child.name,
                            path = relativePath,
                            sizeBytes = child.length(),
                            lastModified = child.lastModified(),
                            mimeType = null,
                            source = FileSource.FILE_SYSTEM,
                        )
                    }
                    child.isDirectory && depth < maxDepth -> visit(child, depth + 1)
                }
            }
            if (hasFile) dirsWithFiles += relativeDir
        }

        if (root.exists() && root.isDirectory) visit(root, 0)
        return WalkResult(files = files, dirs = dirs, dirsWithFiles = dirsWithFiles)
    }
}
