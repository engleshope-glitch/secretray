package com.galaxycleaner.audio

import android.content.Context
import android.media.MediaPlayer
import android.net.Uri
import com.galaxycleaner.core.model.MediaFile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.Closeable

data class PreviewState(
    val fileId: String? = null,
    val playing: Boolean = false,
    val positionMs: Int = 0,
    val durationMs: Int = 0,
    val failed: Boolean = false,
) {
    val progress: Float
        get() = if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f

    fun positionLabel(): String = format(positionMs)

    fun durationLabel(): String = format(durationMs)

    private fun format(ms: Int): String {
        val totalSeconds = (ms.coerceAtLeast(0)) / 1000
        return "%d:%02d".format(totalSeconds / 60, totalSeconds % 60)
    }
}

/** 통화 녹음 미리 듣기(MediaPlayer). 화면이 바뀌어도 상태가 유지되도록 ViewModel 이 들고 있는다. */
class AudioPreviewPlayer(private val context: Context) : Closeable {

    private val _state = MutableStateFlow(PreviewState())
    val state: StateFlow<PreviewState> = _state.asStateFlow()

    private var player: MediaPlayer? = null
    private var progressJob: Job? = null
    private var scope: CoroutineScope? = null

    fun attach(scope: CoroutineScope) {
        this.scope = scope
    }

    /** 같은 파일이면 재생/일시정지 토글, 다른 파일이면 새로 재생. */
    fun toggle(file: MediaFile) {
        val current = player
        if (current != null && _state.value.fileId == file.id) {
            if (_state.value.playing) pause() else resume()
            return
        }
        releasePlayer()

        val created = MediaPlayer()
        try {
            val uri = Uri.parse(file.uri)
            if (uri.scheme == "content") {
                created.setDataSource(context, uri)
            } else {
                created.setDataSource(uri.path)
            }
            created.setOnCompletionListener {
                _state.value = _state.value.copy(
                    playing = false,
                    positionMs = _state.value.durationMs,
                )
            }
            created.setOnErrorListener { _, _, _ ->
                stop()
                _state.value = PreviewState(failed = true)
                true
            }
            created.prepare()
            created.start()

            player = created
            _state.value = PreviewState(
                fileId = file.id,
                playing = true,
                positionMs = 0,
                durationMs = created.duration.coerceAtLeast(0),
            )
            startProgressLoop()
        } catch (error: Exception) {
            runCatching { created.release() }
            player = null
            _state.value = PreviewState(failed = true)
        }
    }

    fun pause() {
        val current = player ?: return
        runCatching { current.pause() }
        _state.value = _state.value.copy(playing = false)
    }

    fun resume() {
        val current = player ?: return
        runCatching { current.start() }
        _state.value = _state.value.copy(playing = true)
        startProgressLoop()
    }

    fun stop() {
        progressJob?.cancel()
        releasePlayer()
        _state.value = PreviewState()
    }

    override fun close() = stop()

    private fun startProgressLoop() {
        progressJob?.cancel()
        val currentScope = scope ?: return
        progressJob = currentScope.launch {
            while (isActive) {
                val current = player ?: break
                val position = runCatching { current.currentPosition }.getOrDefault(0)
                if (_state.value.playing) {
                    _state.value = _state.value.copy(positionMs = position)
                }
                delay(200)
            }
        }
    }

    private fun releasePlayer() {
        val current = player ?: return
        runCatching { current.stop() }
        runCatching { current.release() }
        player = null
    }
}
