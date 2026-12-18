package com.gamelauncher.app.core.profile

import com.gamelauncher.app.core.options.DndMode
import com.gamelauncher.app.core.options.FrameLimit
import com.gamelauncher.app.core.options.LaunchOptions
import com.gamelauncher.app.core.options.PerformanceMode
import com.gamelauncher.app.core.options.ResolutionMode
import com.gamelauncher.app.core.options.RotationMode

/** 저장 문자열을 읽은 결과. */
data class StoredProfiles(
    val profiles: List<GameProfile>,
    val activePackage: String?,
)

/**
 * 게임 프로필 목록을 SharedPreferences 문자열 하나로 바꾸고 되돌린다(순수 로직, 단위 테스트 대상).
 *
 * 형식:
 * ```
 * v1
 * active=젠레스존제로패키지
 * pkg|label|profileName|dnd(0/1)|dndMode|bright(0/1)|brightPct|vol(0/1)|volPct|rot(0/1)|rotationMode|clean(0/1)|restore(0/1)|resolution|frameLimit|performanceMode|showGuide(0/1)|updatedAt
 * ```
 * 값 안의 `%` `|` 줄바꿈은 이스케이프한다. 모르는 enum 이름은 기본값으로 바꾸고, 깨진 줄은 건너뛴다.
 */
object ProfileCodec {

    private const val VERSION = "v1"
    private const val ACTIVE_PREFIX = "active="
    private const val FIELD_COUNT = 18

    fun encode(profiles: List<GameProfile>, activePackage: String?): String = buildString {
        append(VERSION).append('\n')
        append(ACTIVE_PREFIX).append(escape(activePackage.orEmpty())).append('\n')
        profiles.forEach { raw ->
            val p = raw.normalized()
            val o = p.options
            append(
                listOf(
                    escape(p.packageName),
                    escape(p.label),
                    escape(p.profileName),
                    flag(o.dndEnabled),
                    o.dndMode.name,
                    flag(o.brightnessEnabled),
                    o.brightnessPercent.toString(),
                    flag(o.volumeEnabled),
                    o.volumePercent.toString(),
                    flag(o.rotationEnabled),
                    o.rotationMode.name,
                    flag(o.cleanBackgroundEnabled),
                    flag(o.restoreAfterGame),
                    o.resolution.name,
                    o.frameLimit.name,
                    o.performanceMode.name,
                    flag(o.showGuideOnLaunch),
                    p.updatedAtMillis.toString(),
                ).joinToString("|"),
            ).append('\n')
        }
    }

    fun decode(raw: String?): StoredProfiles {
        if (raw.isNullOrBlank()) return StoredProfiles(emptyList(), null)
        var active: String? = null
        val profiles = ArrayList<GameProfile>()
        raw.split('\n').forEach { line ->
            val trimmed = line.trim()
            when {
                trimmed.isEmpty() || trimmed == VERSION -> Unit
                trimmed.startsWith(ACTIVE_PREFIX) -> {
                    active = unescape(trimmed.removePrefix(ACTIVE_PREFIX)).takeIf { it.isNotEmpty() }
                }
                else -> decodeProfileLine(trimmed)?.let { profile ->
                    if (profiles.none { it.packageName == profile.packageName }) profiles += profile
                }
            }
        }
        val safeActive = active?.takeIf { pkg -> profiles.any { it.packageName == pkg } }
        return StoredProfiles(profiles = profiles, activePackage = safeActive)
    }

    private fun decodeProfileLine(line: String): GameProfile? {
        val parts = line.split('|')
        if (parts.size < FIELD_COUNT) return null
        val packageName = unescape(parts[0]).trim()
        if (packageName.isEmpty()) return null
        val label = unescape(parts[1]).trim().ifEmpty { packageName }
        val profileName = unescape(parts[2]).trim().ifEmpty { GameProfile.DEFAULT_PROFILE_NAME }
        val options = LaunchOptions(
            dndEnabled = parseFlag(parts[3]) ?: return null,
            dndMode = DndMode.fromName(parts[4]),
            brightnessEnabled = parseFlag(parts[5]) ?: return null,
            brightnessPercent = parts[6].toIntOrNull() ?: LaunchOptions.DEFAULT_BRIGHTNESS,
            volumeEnabled = parseFlag(parts[7]) ?: return null,
            volumePercent = parts[8].toIntOrNull() ?: LaunchOptions.DEFAULT_VOLUME,
            rotationEnabled = parseFlag(parts[9]) ?: return null,
            rotationMode = RotationMode.fromName(parts[10]),
            cleanBackgroundEnabled = parseFlag(parts[11]) ?: return null,
            restoreAfterGame = parseFlag(parts[12]) ?: return null,
            resolution = ResolutionMode.fromName(parts[13]),
            frameLimit = FrameLimit.fromName(parts[14]),
            performanceMode = PerformanceMode.fromName(parts[15]),
            showGuideOnLaunch = parseFlag(parts[16]) ?: return null,
        ).normalized()
        val updatedAt = parts[17].toLongOrNull() ?: 0L
        return GameProfile(
            packageName = packageName,
            label = label,
            profileName = profileName,
            options = options,
            updatedAtMillis = updatedAt.coerceAtLeast(0L),
        ).normalized()
    }

    private fun flag(value: Boolean): String = if (value) "1" else "0"

    private fun parseFlag(raw: String): Boolean? = when (raw.trim()) {
        "1", "true" -> true
        "0", "false" -> false
        else -> null
    }

    internal fun escape(value: String): String = buildString {
        for (ch in value) {
            when (ch) {
                '%' -> append("%25")
                '|' -> append("%7C")
                '\n' -> append("%0A")
                '\r' -> append("%0D")
                else -> append(ch)
            }
        }
    }

    internal fun unescape(value: String): String {
        val out = StringBuilder()
        var i = 0
        while (i < value.length) {
            val ch = value[i]
            if (ch == '%' && i + 2 < value.length) {
                val code = value.substring(i + 1, i + 3).toIntOrNull(16)
                if (code != null) {
                    out.append(code.toChar())
                    i += 3
                    continue
                }
            }
            out.append(ch)
            i++
        }
        return out.toString()
    }
}
