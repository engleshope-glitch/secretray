package com.gamelauncher.app.data

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.os.Build
import com.gamelauncher.app.core.game.GameSearch
import com.gamelauncher.app.core.game.InstalledGame

/**
 * 기기에 설치된 실행 가능 앱 목록. Android 11+ 에서는 매니페스트의 <queries> 로
 * MAIN/LAUNCHER 인텐트에 답하는 앱만 볼 수 있다.
 */
class AppCatalog(private val context: Context) {

    private val packageManager: PackageManager = context.packageManager

    /** (패키지, 이름) 목록. 중복 패키지는 하나로 합치고 자기 자신은 뺀다. */
    fun launchablePackages(): List<Pair<String, String>> {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolved: List<ResolveInfo> = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                packageManager.queryIntentActivities(
                    intent,
                    PackageManager.ResolveInfoFlags.of(0L),
                )
            } else {
                @Suppress("DEPRECATION")
                packageManager.queryIntentActivities(intent, 0)
            }
        } catch (e: Exception) {
            emptyList()
        }
        return resolved
            .asSequence()
            .mapNotNull { info ->
                val activity = info.activityInfo ?: return@mapNotNull null
                val packageName = activity.packageName ?: return@mapNotNull null
                val label = info.loadLabel(packageManager)?.toString()?.takeIf { it.isNotBlank() }
                    ?: packageName
                packageName to label
            }
            .filter { (pkg, _) -> pkg != context.packageName && !pkg.endsWith(".debug") }
            .distinctBy { it.first }
            .sortedBy { it.second.lowercase() }
            .toList()
    }

    /** 화면에 보여 줄 게임 목록(즐겨찾기·대상 표시 포함). */
    fun installedGames(favorites: Set<String>, targetPackage: String?): List<InstalledGame> {
        val games = launchablePackages().map { (pkg, label) ->
            InstalledGame(packageName = pkg, label = label, isFavorite = pkg in favorites)
        }
        return GameSearch.prioritize(games, targetPackage)
    }

    fun isInstalled(packageName: String): Boolean = try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            packageManager.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0L))
        } else {
            @Suppress("DEPRECATION")
            packageManager.getPackageInfo(packageName, 0)
        }
        true
    } catch (e: PackageManager.NameNotFoundException) {
        false
    } catch (e: Exception) {
        false
    }

    /**
     * 대상 게임 실행 인텐트. 없으면 null.
     * 안드로이드 15 에서는 앱이 "패키지 표시" 쿼리에 없을 수 있으므로 두 방법을 모두 시도한다.
     */
    fun launchIntent(packageName: String): Intent? {
        val launch = packageManager.getLaunchIntentForPackage(packageName)
        if (launch != null) return launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        // LEANBACK_LAUNCHER 만 있는 게임을 위한 보조 경로.
        val leanback = Intent(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER)
            .setPackage(packageName)
        val found: ResolveInfo? = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                packageManager.resolveActivity(
                    leanback,
                    PackageManager.ResolveInfoFlags.of(0L),
                )
            } else {
                @Suppress("DEPRECATION")
                packageManager.resolveActivity(leanback, 0)
            }
        } catch (e: Exception) {
            null
        }
        val activityInfo = found?.activityInfo ?: return null
        return Intent(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER)
            .setClassName(activityInfo.packageName, activityInfo.name)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}
