package hieu9779.automate.core.detection

import android.content.Context
import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import timber.log.Timber
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class TextRecognitionEngine(
    private val context: Context
) {
    private val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)

    suspend fun process(bitmap: Bitmap): Text = suspendCancellableCoroutine { cont ->
        // ML Kit only supports ARGB_8888. Some emulators/devices may return HARDWARE config
        // from createScaledBitmap or screen capture, which causes OCR to fail silently.
        val safeBitmap = ensureArgb8888(bitmap)
        val needsRecycle = safeBitmap !== bitmap
        
        Timber.i("OCR: Input bitmap ${bitmap.width}x${bitmap.height}, config=${bitmap.config}, safe config=${safeBitmap.config}")
        
        val image = InputImage.fromBitmap(safeBitmap, 0)
        
        recognizer.process(image)
            .addOnSuccessListener { text ->
                Timber.i("OCR: Found ${text.textBlocks.size} text blocks, total text length: ${text.text.length}")
                // Debug: Log actual text content found by OCR
                if (text.textBlocks.isNotEmpty()) {
                    text.textBlocks.forEachIndexed { index, block ->
                        Timber.d("OCR: Block[$index]: '${block.text.take(100)}${if (block.text.length > 100) "..." else ""}'")
                        block.lines.forEachIndexed { lineIndex, line ->
                            Timber.d("OCR:   Line[$lineIndex]: '${line.text}' (${line.elements.size} elements)")
                        }
                    }
                } else {
                    Timber.w("OCR: No text blocks found - screen may not contain readable text or text is rendered as image")
                }
                if (needsRecycle) safeBitmap.recycle()
                cont.resume(text)
            }
            .addOnFailureListener { e ->
                Timber.e(e, "OCR: Recognition failed")
                if (needsRecycle) safeBitmap.recycle()
                cont.resumeWithException(e)
            }
    }
    
    /**
     * Ensures bitmap is in ARGB_8888 format which ML Kit requires.
     * Some emulators return HARDWARE config bitmaps which ML Kit cannot process.
     * 
     * @return Original bitmap if already ARGB_8888, or a new converted bitmap
     */
    private fun ensureArgb8888(bitmap: Bitmap): Bitmap {
        return if (bitmap.config == Bitmap.Config.ARGB_8888) {
            bitmap
        } else {
            Timber.w("OCR: Converting bitmap from ${bitmap.config} to ARGB_8888 (required by ML Kit)")
            bitmap.copy(Bitmap.Config.ARGB_8888, false) ?: bitmap
        }
    }
}
