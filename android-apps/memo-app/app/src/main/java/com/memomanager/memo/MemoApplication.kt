package com.memomanager.memo

import android.app.Application
import com.memomanager.memo.data.MemoRepository

/**
 * 앱 프로세스 하나에 저장소·동기화를 하나만 둔다.
 * (화면 회전이나 위젯 갱신 때 같은 문서를 두 곳에서 고치지 않도록)
 */
class MemoApplication : Application() {

    val repository: MemoRepository by lazy { MemoRepository(this) }
}
