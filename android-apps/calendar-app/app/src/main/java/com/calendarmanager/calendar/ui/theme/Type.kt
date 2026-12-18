package com.calendarmanager.calendar.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

/**
 * 할일관리 · 일정관리 · 메모관리 3앱이 함께 쓰는 글자 규격 (v1.0.20 — 2026-12-18 디자인 1차 정리).
 *
 * 세 앱이 같은 `Typography()` 기본값을 복사해 쓰고 있었다. 여기서 **한 벌**로 모아
 * 본문 계열 자간을 -0.02em, 줄 간격을 1.42em 으로 맞춘다(디자인 점검 보고서 "타입 스케일").
 * 일정관리(v1.2.15)·메모관리(v1.1.2)의 `ui/theme/Type.kt` 와 같은 값이다.
 */
private val Base = Typography()

val AppTypography: Typography = Base.copy(
    headlineMedium = Base.headlineMedium.copy(
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.3).sp,
    ),
    titleLarge = Base.titleLarge.copy(letterSpacing = (-0.02).em),
    titleMedium = Base.titleMedium.copy(letterSpacing = (-0.02).em),
    titleSmall = Base.titleSmall.copy(letterSpacing = (-0.02).em),
    bodyLarge = Base.bodyLarge.copy(letterSpacing = (-0.02).em, lineHeight = 1.42.em),
    bodyMedium = Base.bodyMedium.copy(letterSpacing = (-0.02).em, lineHeight = 1.42.em),
    bodySmall = Base.bodySmall.copy(letterSpacing = (-0.02).em, lineHeight = 1.42.em),
    labelLarge = Base.labelLarge.copy(letterSpacing = (-0.02).em),
    labelMedium = Base.labelMedium.copy(letterSpacing = (-0.01).em),
    labelSmall = Base.labelSmall.copy(letterSpacing = 0.sp),
)

/**
 * 숫자 고정폭(tabular numerals) — 날짜 · 개수 · 시간처럼 줄마다 자리가 같아야 하는 글자에 쓴다.
 *
 * 예: `style = MaterialTheme.typography.labelSmall.tnum()`
 * (Pretendard·나눔스퀘어라운드의 기본 숫자는 비례폭이라 "1"과 "8"의 폭이 달라 목록이 흔들린다.)
 */
fun TextStyle.tnum(): TextStyle = copy(fontFeatureSettings = "tnum")
