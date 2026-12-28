package com.pickle.workboardwidget.data

import android.content.Context

/**
 * 위젯 설정·선택 탭 저장소 — `SharedPreferences("workboard-widget-v1")`.
 * 설정 화면(MainActivity)이 저장하고, 위젯 Provider 가 그릴 때마다 읽는다.
 */
class WorkBoardSettingsStore(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences(WidgetSettings.PREFS_NAME, Context.MODE_PRIVATE)

    fun load(): WidgetSettings = WidgetSettings(
        fontScale = FontScale.fromKey(prefs.getString(WidgetSettings.KEY_FONT_SCALE, null)),
        rowMode = RowMode.fromKey(prefs.getString(WidgetSettings.KEY_ROW_MODE, null)),
        bgOpacityPct = WidgetSettings.resolveBgOpacity(
            savedPct = if (prefs.contains(WidgetSettings.KEY_BG_OPACITY_PCT)) {
                prefs.getInt(WidgetSettings.KEY_BG_OPACITY_PCT, WidgetSettings.DEFAULT_BG_OPACITY_PCT)
            } else {
                null
            },
            legacyAlpha = if (prefs.contains(WidgetSettings.KEY_BG_LEGACY_ALPHA)) {
                prefs.getInt(WidgetSettings.KEY_BG_LEGACY_ALPHA, 0)
            } else {
                null
            },
            legacyDepth = prefs.getString(WidgetSettings.KEY_BG_LEGACY_DEPTH, null),
        ),
        subLineMode = WidgetSettings.resolveSubLineMode(
            savedMode = prefs.getString(WidgetSettings.KEY_SUB_LINE_MODE, null),
            legacyShowSubLine = if (prefs.contains(WidgetSettings.KEY_SHOW_SUB_LINE)) {
                prefs.getBoolean(WidgetSettings.KEY_SHOW_SUB_LINE, true)
            } else {
                null
            },
        ),
        showKpi = prefs.getBoolean(WidgetSettings.KEY_SHOW_KPI, true),
        showRoutine = prefs.getBoolean(WidgetSettings.KEY_SHOW_ROUTINE, true),
        showBorder = prefs.getBoolean(WidgetSettings.KEY_SHOW_BORDER, true),
    )

    fun save(settings: WidgetSettings) {
        prefs.edit()
            .putString(WidgetSettings.KEY_FONT_SCALE, settings.fontScale.key)
            .putString(WidgetSettings.KEY_ROW_MODE, settings.rowMode.key)
            .putInt(WidgetSettings.KEY_BG_OPACITY_PCT, settings.bgOpacityPct)
            // 하위 호환(다운그레이드 대비) — 옛 키도 같은 뜻으로 맞춰 둔다.
            .putString(WidgetSettings.KEY_BG_LEGACY_DEPTH, settings.bgOpacityPct.toString())
            .putString(WidgetSettings.KEY_SUB_LINE_MODE, settings.subLineMode.key)
            .putBoolean(WidgetSettings.KEY_SHOW_SUB_LINE, settings.showSubLine)
            .putBoolean(WidgetSettings.KEY_SHOW_KPI, settings.showKpi)
            .putBoolean(WidgetSettings.KEY_SHOW_ROUTINE, settings.showRoutine)
            .putBoolean(WidgetSettings.KEY_SHOW_BORDER, settings.showBorder)
            .apply()
    }

    fun loadTab(): WidgetTab =
        WidgetTab.fromKey(prefs.getString(WidgetSettings.KEY_SELECTED_TAB, null))

    fun saveTab(tab: WidgetTab) {
        prefs.edit().putString(WidgetSettings.KEY_SELECTED_TAB, tab.key).apply()
    }
}
