package com.golfanalyzer.app

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.provider.OpenableColumns

/**
 * 사진 선택기가 돌려준 URI 를 갤러리(MediaStore) 항목 URI 로 바꾸는 도구.
 *
 * - Android 13+ 사진 선택기(`PickMultipleVisualMedia`)는 `content://media/picker/...` 모양의
 *   **읽기 전용** URI 를 줍니다. 이 URI 로는 바로 휴지통 이동 요청을 할 수 없어,
 *   안에 들어 있는 MediaStore `_ID` 를 꺼내 `content://media/external/images/media/<id>` 로 바꿉니다.
 * - `ACTION_OPEN_DOCUMENT` 로 고른 사진은 DocumentsProvider URI 라서 Android 10+ 에서
 *   `MediaStore.getMediaUri` 로 바꿀 수 있습니다.
 * - 그래도 못 찾으면 파일 이름·크기로 갤러리 항목을 한 번 더 찾아봅니다.
 */
object MediaUris {

    /** `content://media/picker/0/com.android.providers.media.photopicker/media/1000004877` → 1000004877 */
    fun mediaIdFromPickerPath(path: String?): Long? {
        if (path.isNullOrBlank()) return null
        val parts = path.split('/').filter { it.isNotEmpty() }
        if (parts.size < 2) return null
        if (!parts.contains("picker") && !parts.contains("photopicker")) return null
        val id = parts.last().toLongOrNull() ?: return null
        return if (id > 0L) id else null
    }

    /** 이미 갤러리 항목 URI 인지(`content://media/external/images/media/123`). */
    fun isMediaStoreItem(uri: Uri): Boolean {
        if (uri.scheme != "content" || uri.authority != MediaStore.AUTHORITY) return false
        val parts = uri.pathSegments
        if (parts.contains("picker")) return false
        val at = parts.indexOf("media")
        if (at < 1 || at != parts.size - 2) return false
        return parts.last().toLongOrNull() != null
    }

    /** 휴지통·삭제 요청에 쓸 수 있는 갤러리 항목 URI 로 바꿉니다. 못 바꾸면 null. */
    fun toMediaItemUri(context: Context, uri: Uri): Uri? {
        if (isMediaStoreItem(uri)) return uri

        if (uri.authority == MediaStore.AUTHORITY && uri.pathSegments.contains("picker")) {
            val id = mediaIdFromPickerPath(uri.path) ?: return null
            val candidate = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id)
            // ID 가 다른 사진을 가리키는 경우(다른 볼륨 등)에는 잘못 지우지 않도록 이름을 대조합니다.
            // 이름을 읽을 수 없으면(읽기 권한 없음) 피커가 준 ID 를 그대로 믿습니다.
            val same = sameDisplayName(context, uri, candidate)
            if (same == false) return lookupByContent(context, uri)
            return candidate
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && isDocumentsUri(uri)) {
            runCatching { MediaStore.getMediaUri(context, uri) }.getOrNull()?.let { return it }
        }

        return lookupByContent(context, uri)
    }

    private fun isDocumentsUri(uri: Uri): Boolean {
        val authority = uri.authority ?: return false
        return authority == "com.android.externalstorage.documents" ||
            authority == "com.android.providers.media.documents"
    }

    /** 두 URI 의 표시 이름이 같은지. 어느 한쪽 이름을 못 읽으면 null(판단 보류). */
    private fun sameDisplayName(context: Context, from: Uri, to: Uri): Boolean? {
        val a = displayName(context, from) ?: return null
        val b = displayName(context, to) ?: return null
        return a == b
    }

    private fun displayName(context: Context, uri: Uri): String? {
        var name: String? = null
        runCatching {
            context.contentResolver
                .query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst() && !cursor.isNull(0)) name = cursor.getString(0)
                }
        }
        return name
    }

    /** 파일 이름(+크기)으로 갤러리 항목을 찾는 마지막 수단. */
    private fun lookupByContent(context: Context, uri: Uri): Uri? {
        var name: String? = null
        var size = -1L
        runCatching {
            context.contentResolver
                .query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        if (!cursor.isNull(0)) name = cursor.getString(0)
                        if (!cursor.isNull(1)) size = cursor.getLong(1)
                    }
                }
        }
        val displayName = name ?: return null
        var selection = MediaStore.Images.Media.DISPLAY_NAME + "=?"
        val args = mutableListOf(displayName)
        if (size > 0) {
            selection += " AND " + MediaStore.Images.Media.SIZE + "=?"
            args.add(size.toString())
        }
        var found: Uri? = null
        runCatching {
            context.contentResolver.query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                arrayOf(MediaStore.Images.Media._ID),
                selection,
                args.toTypedArray(),
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    found = ContentUris.withAppendedId(
                        MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cursor.getLong(0),
                    )
                }
            }
        }
        return found
    }
}
