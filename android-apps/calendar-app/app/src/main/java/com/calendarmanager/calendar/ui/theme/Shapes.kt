package com.calendarmanager.calendar.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.dp

/**
 * 할일관리 · 일정관리 · 메모관리 3앱이 함께 쓰는 모양 규격 (v1.0.20 — 2026-12-18 디자인 1차 정리).
 *
 * 지금까지 화면마다 `RoundedCornerShape(14.dp)` 를 손으로 20번 넘게 적었다.
 * 여기 한 벌로 모아 두고(작은 10 · 보통 14 · 큰 20), 새 화면도 같은 값을 쓴다.
 * 일정관리(v1.2.15)·메모관리(v1.1.2)의 `ui/theme/Shapes.kt` 와 같은 값이다.
 */
val AppShapes: Shapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(26.dp),
)
