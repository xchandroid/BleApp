package app.bleapp.core.media

import android.content.Context
import android.media.MediaRecorder
import android.os.Build
import java.io.File

class VoiceRecorder(private val context: Context) {
    private var recorder: MediaRecorder? = null
    private var outputFile: File? = null

    val isRecording: Boolean get() = recorder != null

    fun start(): File? {
        cancel()
        val dir = File(context.filesDir, VOICE_DIR).apply { mkdirs() }
        val file = File(dir, "rec_${System.currentTimeMillis()}.m4a")
        val r = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            MediaRecorder(context)
        } else {
            @Suppress("DEPRECATION")
            MediaRecorder()
        }
        return try {
            r.setAudioSource(MediaRecorder.AudioSource.MIC)
            r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            r.setAudioChannels(1)
            r.setAudioSamplingRate(16000)
            r.setAudioEncodingBitRate(16000)
            r.setOutputFile(file.absolutePath)
            r.prepare()
            r.start()
            recorder = r
            outputFile = file
            file
        } catch (_: Exception) {
            try {
                r.release()
            } catch (_: Exception) {
                // Ignore.
            }
            file.delete()
            recorder = null
            outputFile = null
            null
        }
    }

    fun stopAndSave(): File? {
        val r = recorder ?: return null
        val file = outputFile
        recorder = null
        outputFile = null
        var stopped = false
        try {
            r.stop()
            stopped = true
        } catch (_: Exception) {
            // Too-short recording may throw on stop.
        }
        try {
            r.release()
        } catch (_: Exception) {
            // Ignore.
        }
        if (!stopped || file == null || !file.exists() || file.length() == 0L) {
            file?.delete()
            return null
        }
        return file
    }

    fun cancel() {
        val r = recorder ?: return
        val file = outputFile
        recorder = null
        outputFile = null
        try {
            r.reset()
        } catch (_: Exception) {
            // Ignore.
        }
        try {
            r.release()
        } catch (_: Exception) {
            // Ignore.
        }
        file?.delete()
    }

    companion object {
        const val VOICE_DIR = "voice"
    }
}
