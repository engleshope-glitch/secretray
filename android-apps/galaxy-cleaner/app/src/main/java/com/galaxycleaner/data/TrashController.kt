package com.galaxycleaner.data

import android.content.Context
import android.content.IntentSender
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import com.galaxycleaner.core.logic.CameraGuard
import com.galaxycleaner.core.logic.ChunkOutcome
import com.galaxycleaner.core.model.MediaFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

data class DeleteResult(
    val deleted: List<MediaFile> = emptyList(),
    val failed: List<MediaFile> = emptyList(),
) {
    val freedBytes: Long get() = deleted.sumOf { it.sizeBytes }
    val hasFailure: Boolean get() = failed.isNotEmpty()
}

data class FolderDeleteResult(
    val deleted: List<String> = emptyList(),
    val failed: List<String> = emptyList(),
)

/**
 * 삭제/휴지통 이동 담당.
 *
 * 모든 무거운 작업은 [Dispatchers.IO] 에서 **청크(200개) 단위**로 처리한다.
 * 2만 개 URI 를 한 번에 MediaStore 에 넘기면 Binder 트랜잭션 한도를 넘어 ANR 이 나므로,
 * - `모든 파일 접근` 권한이 있으면 [deleteChunk] 로 파일을 직접 지우고 MediaStore 색인을 갱신하며,
 * - 없으면 [createRequest] 로 200개짜리 시스템 확인 요청을 순서대로 띄운다.
 */
class TrashController(private val context: Context) {

    private val resolver get() = context.contentResolver

    val canUseSystemTrash: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R

    // ---------------------------------------------------------------- 시스템 확인 요청

    /**
     * 청크 하나에 대한 시스템 확인 창(휴지통 이동/영구 삭제) 요청을 만든다.
     * content:// 항목이 하나도 없으면 null.
     */
    suspend fun createRequest(chunk: List<MediaFile>, trash: Boolean): IntentSender? =
        withContext(Dispatchers.IO) {
            if (!canUseSystemTrash) return@withContext null
            val uris: Collection<Uri> = chunk.mapNotNull(::contentUri)
            if (uris.isEmpty()) return@withContext null
            runCatching {
                if (trash) {
                    MediaStore.createTrashRequest(resolver, uris, true).intentSender
                } else {
                    MediaStore.createDeleteRequest(resolver, uris).intentSender
                }
            }.onFailure {
                Log.w(TAG, "시스템 확인 요청 생성 실패(청크 ${chunk.size}개)", it)
            }.getOrNull()
        }

    // ---------------------------------------------------------------- 직접 삭제 (전체 파일 접근)

    /**
     * 청크 하나를 백그라운드에서 직접 삭제한다.
     * 파일 경로로 지우고(전체 파일 접근 권한), 실패하면 content URI 로 지운 뒤,
     * 묶음마다 한 번씩 MediaScanner 에 알려 목록/용량 표시를 갱신한다.
     */
    suspend fun deleteChunk(files: List<MediaFile>): ChunkOutcome = withContext(Dispatchers.IO) {
        val safe = CameraGuard.filterDeletable(files)
        val succeeded = ArrayList<MediaFile>(safe.size)
        val failed = ArrayList<MediaFile>(safe.size)
        val changedPaths = ArrayList<String>(safe.size)

        for (file in safe) {
            val ok = runCatching { deleteOne(file) }.getOrDefault(false)
            if (ok) {
                succeeded += file
                absolutePath(file)?.let { changedPaths += it }
            } else {
                failed += file
            }
        }

        if (changedPaths.isNotEmpty()) notifyMediaScanner(changedPaths)
        ChunkOutcome(succeeded = succeeded, failed = failed)
    }

    /**
     * 파일 하나를 지운다.
     *
     * 1) 경로에 파일이 있으면 `File.delete()` 로 지운다(전체 파일 접근 권한).
     * 2) 없거나 실패하면 content URI 로 지운다(레거시 쓰기 권한·SD 카드 등).
     * 3) 그래도 남아 있으면 실패로 본다. 이미 없는 파일은 성공으로 센다.
     */
    private fun deleteOne(file: MediaFile): Boolean {
        val target = absoluteFile(file)
        if (target != null && target.exists()) {
            if (target.delete()) return true
            if (!target.exists()) return true
        }

        val uri = Uri.parse(file.uri)
        if (uri.scheme == "content") {
            val rows = runCatching { resolver.delete(uri, null, null) }.getOrDefault(0)
            if (rows > 0) return true
            return !exists(uri)
        }

        // file:// 항목: 경로에 파일이 남아 있지 않으면 지워진 것으로 본다.
        return target != null && !target.exists()
    }

    private fun absoluteFile(file: MediaFile): File? {
        if (file.path.isBlank() || CameraGuard.isProtected(file.path)) return null
        return File(Environment.getExternalStorageDirectory(), file.path)
    }

    private fun absolutePath(file: MediaFile): String? = absoluteFile(file)?.absolutePath

    private fun notifyMediaScanner(paths: List<String>) {
        runCatching {
            MediaScannerConnection.scanFile(context, paths.toTypedArray(), null, null)
        }.onFailure { Log.w(TAG, "미디어 스캔 반영 실패(${paths.size}개)", it) }
    }

    private fun exists(uri: Uri): Boolean = runCatching {
        resolver.openAssetFileDescriptor(uri, "r")?.use { true } ?: false
    }.getOrDefault(false)

    // ---------------------------------------------------------------- 빈 폴더

    /** 빈 폴더 삭제(백그라운드). 하위 폴더부터 지운다(전체 파일 접근 권한 필요). */
    suspend fun deleteEmptyFoldersAsync(relativePaths: List<String>): FolderDeleteResult =
        withContext(Dispatchers.IO) { deleteEmptyFolders(relativePaths) }

    fun deleteEmptyFolders(relativePaths: List<String>): FolderDeleteResult {
        val deleted = ArrayList<String>()
        val failed = ArrayList<String>()
        val root = Environment.getExternalStorageDirectory()

        relativePaths
            .map { CameraGuard.toRelativePath(it).trimEnd('/') }
            .filter { it.isNotEmpty() }
            .sortedByDescending { it.count { ch -> ch == '/' } }
            .forEach { path ->
                if (CameraGuard.isProtected(path)) return@forEach
                val folder = File(root, path)
                val ok = runCatching { !folder.exists() || folder.delete() }.getOrDefault(false)
                if (ok) deleted += path else failed += path
            }

        return FolderDeleteResult(deleted = deleted, failed = failed)
    }

    private fun contentUri(file: MediaFile): Uri? {
        val uri = Uri.parse(file.uri)
        return if (uri.scheme == "content") uri else null
    }

    companion object {
        private const val TAG = "TrashController"
    }
}
