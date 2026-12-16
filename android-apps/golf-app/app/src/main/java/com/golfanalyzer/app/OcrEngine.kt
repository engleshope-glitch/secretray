package com.golfanalyzer.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Rect
import com.golfanalyzer.app.core.OcrLine
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.korean.KoreanTextRecognizerOptions

/**
 * 온디바이스 OCR (Google ML Kit 한국어 인식, 번들형).
 *
 * - `com.google.mlkit:text-recognition-korean` 은 인식 모델이 APK 안에 들어 있어
 *   **인터넷 없이** 동작합니다. 앱에 INTERNET 권한도 넣지 않았습니다.
 * - 한국어 인식기는 한글과 영문/숫자를 함께 읽으므로 `7 Iron`, `Ball : 083` 같은 표기도 잡힙니다.
 * - `recognize` 는 **백그라운드 스레드에서만** 부르세요(`Tasks.await` 사용).
 */
class OcrEngine(context: Context) {

    private val recognizer = try {
        TextRecognition.getClient(KoreanTextRecognizerOptions.Builder().build())
    } catch (t: Throwable) {
        null
    }

    val available: Boolean get() = recognizer != null

    fun recognize(bitmap: Bitmap): List<OcrLine> {
        val client = recognizer ?: return emptyList()
        val image = InputImage.fromBitmap(bitmap, 0)
        val result = Tasks.await(client.process(image), TIMEOUT_SEC, java.util.concurrent.TimeUnit.SECONDS)
        val lines = mutableListOf<OcrLine>()
        result.textBlocks.forEach { block ->
            block.lines.forEach { line ->
                val box: Rect? = line.boundingBox
                val text = line.text
                if (text.isBlank()) return@forEach
                if (box != null && box.width() > 0 && box.height() > 0) {
                    lines.add(OcrLine(text, box.left.toFloat(), box.top.toFloat(), box.right.toFloat(), box.bottom.toFloat()))
                } else {
                    // 위치를 못 받은 줄은 화면 맨 위에 몰아 두고 값 매칭에서 제외되게 합니다.
                    lines.add(OcrLine(text, 0f, 0f, 1f, 1f))
                }
            }
        }
        return lines
    }

    fun close() {
        try {
            recognizer?.close()
        } catch (t: Throwable) {
            // 이미 닫혔거나 엔진이 없으면 무시합니다.
        }
    }

    companion object {
        private const val TIMEOUT_SEC = 25L
        const val ENGINE_NAME = "mlkit-korean-bundled/16.0.1"
    }
}
