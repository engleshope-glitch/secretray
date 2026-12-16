package com.galaxycleaner.data

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import androidx.core.content.ContextCompat

/** 현재 앱이 가진 저장소 접근 권한 상태. */
data class PermissionState(
    val readImages: Boolean = false,
    val readAudio: Boolean = false,
    val allFiles: Boolean = false,
    /** Android 14+ 에서 "일부 사진만 허용"을 고른 상태. */
    val partialImageAccess: Boolean = false,
    val sdkInt: Int = Build.VERSION.SDK_INT,
) {
    val canScanScreenshots: Boolean get() = readImages
    val canScanAudio: Boolean get() = readAudio

    /** 사진 권한을 다시 요청해야 하는가. */
    val needsImagePermission: Boolean get() = !readImages
    val needsAudioPermission: Boolean get() = !readAudio

    /** 미디어 스캔은 되지만 찌꺼기/빈 폴더까지는 못 보는 상태. */
    val mediaOnlyMode: Boolean get() = !allFiles
}

@SuppressLint("InlinedApi")
object PermissionHelper {

    fun imagePermissions(sdkInt: Int = Build.VERSION.SDK_INT): Array<String> = when {
        sdkInt >= 34 -> arrayOf(
            Manifest.permission.READ_MEDIA_IMAGES,
            Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED,
        )
        sdkInt >= 33 -> arrayOf(Manifest.permission.READ_MEDIA_IMAGES)
        sdkInt >= 29 -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        // Android 8~9 는 삭제를 위해 쓰기 권한도 필요하다.
        else -> arrayOf(
            Manifest.permission.READ_EXTERNAL_STORAGE,
            Manifest.permission.WRITE_EXTERNAL_STORAGE,
        )
    }

    fun audioPermissions(sdkInt: Int = Build.VERSION.SDK_INT): Array<String> = when {
        sdkInt >= 33 -> arrayOf(Manifest.permission.READ_MEDIA_AUDIO)
        sdkInt >= 29 -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        else -> arrayOf(
            Manifest.permission.READ_EXTERNAL_STORAGE,
            Manifest.permission.WRITE_EXTERNAL_STORAGE,
        )
    }

    fun allPermissions(sdkInt: Int = Build.VERSION.SDK_INT): Array<String> =
        (imagePermissions(sdkInt) + audioPermissions(sdkInt)).distinct().toTypedArray()

    fun current(context: Context): PermissionState {
        val sdk = Build.VERSION.SDK_INT
        val legacyStorage = sdk < 33 && granted(context, Manifest.permission.READ_EXTERNAL_STORAGE)
        val legacyWrite = sdk < 29 && granted(context, Manifest.permission.WRITE_EXTERNAL_STORAGE)
        val readMediaImages = sdk >= 33 && granted(context, Manifest.permission.READ_MEDIA_IMAGES)
        val visualSelected = sdk >= 34 &&
            granted(context, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)

        val readImages = legacyStorage || readMediaImages || visualSelected
        val readAudio = legacyStorage || (sdk >= 33 && granted(context, Manifest.permission.READ_MEDIA_AUDIO))

        return PermissionState(
            readImages = readImages,
            readAudio = readAudio,
            allFiles = hasAllFilesAccess(context, sdk) || legacyWrite,
            partialImageAccess = visualSelected && !readMediaImages && !legacyStorage,
            sdkInt = sdk,
        )
    }

    fun hasAllFilesAccess(context: Context, sdkInt: Int = Build.VERSION.SDK_INT): Boolean {
        if (sdkInt >= 30 && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            return runCatching { Environment.isExternalStorageManager() }.getOrDefault(false)
        }
        return sdkInt < 30 && granted(context, Manifest.permission.WRITE_EXTERNAL_STORAGE)
    }

    private fun granted(context: Context, permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
}
