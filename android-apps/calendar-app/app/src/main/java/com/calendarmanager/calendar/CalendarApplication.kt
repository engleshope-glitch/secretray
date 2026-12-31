package com.calendarmanager.calendar

import android.app.Application
import androidx.work.WorkManager
import com.calendarmanager.calendar.alarm.AlarmNotifier
import com.calendarmanager.calendar.alarm.AlarmScheduler
import com.calendarmanager.calendar.data.CalendarPrefs
import com.calendarmanager.calendar.data.CalendarRepository
import com.calendarmanager.calendar.work.WidgetSyncWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * 앱 프로세스 하나에 저장소·동기화를 하나만 둔다.
 * (화면 회전이나 위젯 갱신 때 같은 문서를 두 곳에서 고치지 않도록)
 */
class CalendarApplication : Application() {

    val repository: CalendarRepository by lazy { CalendarRepository(this) }

    override fun onCreate() {
        super.onCreate()
        // 알람 알림 채널은 앱이 켜질 때 만들어 둔다(Android 8+).
        runCatching { AlarmNotifier.ensureChannel(this) }
        // 로그인해 있으면 30분마다 위젯용 동기화를 예약해 둔다(이미 있으면 갱신만).
        // 저장소(문서 읽기·반복 회차 채우기)를 메인 스레드에서 만들지 않도록 저장된 세션만 본다.
        runCatching {
            if (CalendarPrefs(this).loadSession() != null) WidgetSyncWorker.schedule(this)
        }
        // v1.2.20(잠금화면 배경)이 예약해 둔 매일 그리기 작업 정리 — v1.2.21에서 기능과 작업 클래스를 걷어냈으므로
        // v1.2.20에서 올라온 기기에 남은 예약을 앱이 열릴 때 한 번 취소한다(예약이 없으면 아무 일도 하지 않는다).
        runCatching {
            WorkManager.getInstance(this).cancelUniqueWork(LEGACY_LOCKSCREEN_WORK)
        }
        // 예정된 일정 알람을 지금 문서 기준으로 다시 건다.
        // (앱 업데이트·재부팅 뒤 BootReceiver 가 못 돈 경우까지 여기서 맞춘다.)
        // 문서 읽기가 메인 스레드를 막지 않도록 작업 스레드에 맡긴다.
        CoroutineScope(Dispatchers.IO).launch {
            runCatching { AlarmScheduler.reschedule(this@CalendarApplication) }
        }
    }

    private companion object {
        /** v1.2.20 `LockscreenWorker`의 고유 작업 이름 — 지금은 없는 작업이라 남은 예약만 취소한다. */
        const val LEGACY_LOCKSCREEN_WORK = "calendar-lockscreen-daily"
    }
}
