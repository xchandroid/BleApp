package app.bleapp.core.media

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaRecorder
import java.nio.ByteBuffer
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.atomic.AtomicBoolean

class CallAudioEngine(
    private val context: Context,
    private val onEncodedFrame: (ByteArray) -> Unit,
) {
    private val running = AtomicBoolean(false)

    @Volatile
    var muted: Boolean = false

    @Volatile
    var speakerOn: Boolean = true
        private set

    @Volatile
    var bluetoothHeadsetOn: Boolean = false
        private set

    private var useBtHeadset = false

    private var audioManager: AudioManager? = null
    private var previousAudioMode: Int? = null
    private var audioRecord: AudioRecord? = null
    private var audioTrack: AudioTrack? = null
    private var recordThread: Thread? = null
    private var playThread: Thread? = null
    private val pcmQueue = ArrayBlockingQueue<ShortArray>(PCM_QUEUE_CAPACITY)

    private val codecLock = Any()
    private var encoder: MediaCodec? = null
    private var decoder: MediaCodec? = null
    private var encoderPtsUs = 0L
    private var decoderPtsUs = 0L

    @SuppressLint("MissingPermission")
    fun start(): Boolean {
        if (running.get()) return true
        return try {
            val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            audioManager = am
            previousAudioMode = am.mode
            am.mode = AudioManager.MODE_IN_COMMUNICATION
            useBtHeadset = hasBluetoothHeadset(am)
            applyAudioRoute(am)

            val enc = createOpusEncoder()
            synchronized(codecLock) {
                encoder = enc
                decoder = null
                encoderPtsUs = 0L
                decoderPtsUs = 0L
            }

            val track = buildAudioTrack()
            val record = buildAudioRecord()
            audioTrack = track
            audioRecord = record
            pcmQueue.clear()

            track.play()
            record.startRecording()
            running.set(true)

            recordThread = Thread({ captureLoop(record) }, "CallAudioCapture").apply { start() }
            playThread = Thread({ playbackLoop(track) }, "CallAudioPlayback").apply { start() }
            true
        } catch (_: Throwable) {
            stop()
            false
        }
    }

    fun feedOpus(packet: ByteArray) {
        if (!running.get() || packet.isEmpty() || packet.size > 2048) return
        synchronized(codecLock) {
            val dec = decoder ?: return
            try {
                val inIdx = dec.dequeueInputBuffer(0)
                if (inIdx < 0) return
                val inBuf = dec.getInputBuffer(inIdx) ?: return
                inBuf.clear()
                inBuf.put(packet)
                dec.queueInputBuffer(inIdx, 0, packet.size, decoderPtsUs, 0)
                decoderPtsUs += OpusPcm.FRAME_DURATION_US

                val info = MediaCodec.BufferInfo()
                while (true) {
                    val outIdx = dec.dequeueOutputBuffer(info, 0)
                    if (outIdx < 0) break
                    if ((info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0 || info.size <= 0) {
                        runCatching { dec.releaseOutputBuffer(outIdx, false) }
                        continue
                    }
                    val outBuf = dec.getOutputBuffer(outIdx)
                    val outFmt = runCatching { dec.getOutputFormat(outIdx) }.getOrNull()
                    if (outBuf != null) {
                        val dup: ByteBuffer = outBuf.duplicate()
                        dup.position(info.offset)
                        dup.limit(info.offset + info.size)
                        val raw = ByteArray(info.size)
                        dup.get(raw)
                        runCatching { dec.releaseOutputBuffer(outIdx, false) }
                        val sampleRate = outFmt?.getInteger(MediaFormat.KEY_SAMPLE_RATE) ?: OpusPcm.SAMPLE_RATE
                        val channels = outFmt?.let { runCatching { it.getInteger(MediaFormat.KEY_CHANNEL_COUNT) }.getOrDefault(1) } ?: 1
                        val pcm = OpusPcm.decodePcmMono(raw, raw.size, sampleRate, channels)
                        if (pcm.isNotEmpty()) {
                            while (pcmQueue.size >= MAX_PCM_QUEUE_FRAMES) {
                                pcmQueue.poll()
                            }
                            pcmQueue.offer(pcm)
                        }
                    } else {
                        runCatching { dec.releaseOutputBuffer(outIdx, false) }
                    }
                }
            } catch (_: Throwable) {
            }
        }
    }

    fun setSpeaker(on: Boolean) {
        speakerOn = on
        useBtHeadset = !on
        audioManager?.let { am -> applyAudioRoute(am) }
    }

    private fun hasBluetoothHeadset(am: AudioManager): Boolean {
        return runCatching {
            am.availableCommunicationDevices.any {
                it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO || it.type == AudioDeviceInfo.TYPE_BLE_HEADSET
            }
        }.getOrDefault(false)
    }

    private fun applyAudioRoute(am: AudioManager) {
        runCatching {
            val btAvailable = hasBluetoothHeadset(am)
            bluetoothHeadsetOn = useBtHeadset && btAvailable
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
                val devices = runCatching { am.availableCommunicationDevices }.getOrDefault(emptyList())
                val target: AudioDeviceInfo? = when {
                    bluetoothHeadsetOn -> devices.firstOrNull {
                        it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO || it.type == AudioDeviceInfo.TYPE_BLE_HEADSET
                    }
                    speakerOn -> devices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
                    else -> devices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_EARPIECE }
                }
                if (target != null) {
                    am.setCommunicationDevice(target)
                } else {
                    am.clearCommunicationDevice()
                }
            } else {
                @Suppress("DEPRECATION")
                am.isSpeakerphoneOn = speakerOn
            }
            if (bluetoothHeadsetOn) speakerOn = false
        }
    }

    fun stop() {
        running.set(false)
        val rec = audioRecord
        val trk = audioTrack
        runCatching { if (rec?.recordingState == AudioRecord.RECORDSTATE_RECORDING) rec.stop() }
        runCatching { if (trk?.playState == AudioTrack.PLAYSTATE_PLAYING) trk.stop() }
        recordThread?.let { t -> t.interrupt(); runCatching { t.join(400) } }
        playThread?.let { t -> t.interrupt(); runCatching { t.join(400) } }
        runCatching { rec?.release() }
        runCatching { trk?.release() }
        audioRecord = null
        audioTrack = null
        recordThread = null
        playThread = null
        pcmQueue.clear()
        synchronized(codecLock) {
            runCatching { encoder?.stop() }
            runCatching { encoder?.release() }
            runCatching { decoder?.stop() }
            runCatching { decoder?.release() }
            encoder = null
            decoder = null
        }
        audioManager?.let { am ->
            runCatching {
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
                    am.clearCommunicationDevice()
                }
                @Suppress("DEPRECATION")
                am.isSpeakerphoneOn = false
            }
            previousAudioMode?.let { mode -> runCatching { am.mode = mode } }
        }
        bluetoothHeadsetOn = false
        useBtHeadset = false
        previousAudioMode = null
        audioManager = null
    }

    private fun createOpusEncoder(): MediaCodec {
        val modes = intArrayOf(MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_CBR, -1)
        for (mode in modes) {
            val codec = runCatching { MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_OPUS) }.getOrNull() ?: continue
            val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_OPUS, OpusPcm.SAMPLE_RATE, 1).apply {
                setInteger(MediaFormat.KEY_BIT_RATE, OpusPcm.BIT_RATE)
                setInteger("frame-duration-us", OpusPcm.FRAME_DURATION_US)
                if (mode >= 0) setInteger(MediaFormat.KEY_BITRATE_MODE, mode)
            }
            val ok = runCatching {
                codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                codec.start()
                true
            }.getOrDefault(false)
            if (ok) {
                return codec
            }
            runCatching { codec.stop() }
            runCatching { codec.release() }
        }
        throw IllegalStateException("Opus encoder init failed")
    }

    private fun ensureOpusDecoderLocked(enc: MediaCodec) {
        if (decoder != null) return
        val csdBuf = runCatching { enc.outputFormat.getByteBuffer("csd-0") }.getOrNull() ?: return
        val dup = csdBuf.duplicate()
        if (dup.remaining() <= 0) return
        val csd = ByteArray(dup.remaining())
        dup.get(csd)
        val codec = MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_AUDIO_OPUS)
        try {
            val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_OPUS, OpusPcm.SAMPLE_RATE, 1).apply {
                setByteBuffer("csd-0", ByteBuffer.wrap(csd))
            }
            codec.configure(format, null, null, 0)
            codec.start()
            decoder = codec
        } catch (t: Throwable) {
            runCatching { codec.release() }
            throw t
        }
    }

    private fun captureLoop(record: AudioRecord) {
        val buffer = ShortArray(OpusPcm.FRAME_SAMPLES)
        val pcmBytes = ByteArray(OpusPcm.FRAME_PCM_BYTES)
        val info = MediaCodec.BufferInfo()
        while (running.get()) {
            var offset = 0
            var failed = false
            while (running.get() && offset < OpusPcm.FRAME_SAMPLES) {
                val n = try {
                    record.read(buffer, offset, OpusPcm.FRAME_SAMPLES - offset)
                } catch (_: Throwable) {
                    -1
                }
                if (n < 0) {
                    failed = true
                    break
                }
                offset += n
            }
            if (failed || !running.get()) break

            if (!muted) {
                OpusPcm.pcm16ShortsToBytes(buffer, pcmBytes)
                synchronized(codecLock) {
                    val enc = encoder
                    if (enc != null) {
                        try {
                            val inIdx = enc.dequeueInputBuffer(0)
                            if (inIdx >= 0) {
                                val inBuf = enc.getInputBuffer(inIdx)
                                if (inBuf != null) {
                                    inBuf.clear()
                                    inBuf.put(pcmBytes)
                                    val pts = encoderPtsUs
                                    encoderPtsUs += OpusPcm.FRAME_DURATION_US
                                    enc.queueInputBuffer(inIdx, 0, pcmBytes.size, pts, 0)
                                }
                            }
                            var first = true
                            while (true) {
                                val outIdx = enc.dequeueOutputBuffer(info, if (first) 3_000L else 0L)
                                first = false
                                if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                                    ensureOpusDecoderLocked(enc)
                                    continue
                                }
                                if (outIdx < 0) break
                                ensureOpusDecoderLocked(enc)
                                if ((info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && info.size > 0) {
                                    val outBuf = enc.getOutputBuffer(outIdx)
                                    if (outBuf != null) {
                                        val dup = outBuf.duplicate()
                                        dup.position(info.offset)
                                        dup.limit(info.offset + info.size)
                                        val packet = ByteArray(info.size)
                                        dup.get(packet)
                                        onEncodedFrame(packet)
                                    }
                                }
                                runCatching { enc.releaseOutputBuffer(outIdx, false) }
                            }
                        } catch (_: Throwable) {
                        }
                    }
                }
            }
        }
    }

    private fun playbackLoop(track: AudioTrack) {
        val silence = ShortArray(OpusPcm.FRAME_SAMPLES)
        val frameNs = 20_000_000L
        var nextTick = System.nanoTime()
        while (running.get()) {
            try {
                if (System.nanoTime() - nextTick > frameNs * 5) {
                    nextTick = System.nanoTime()
                }
                val buf = pcmQueue.poll() ?: silence
                val written = track.write(buf, 0, buf.size, AudioTrack.WRITE_NON_BLOCKING)
                if (written < 0) break
                if (written < buf.size) {
                    var off = written
                    val deadline = nextTick + frameNs
                    while (off < buf.size && running.get() && System.nanoTime() < deadline) {
                        val w2 = track.write(buf, off, buf.size - off, AudioTrack.WRITE_NON_BLOCKING)
                        if (w2 <= 0) break
                        off += w2
                    }
                }

                nextTick += frameNs
                val sleepNs = nextTick - System.nanoTime()
                if (sleepNs > 0) {
                    Thread.sleep(sleepNs / 1_000_000L, (sleepNs % 1_000_000L).toInt())
                }
            } catch (_: InterruptedException) {
                if (!running.get()) break
            } catch (_: Throwable) {
                break
            }
        }
    }

    private fun buildAudioTrack(): AudioTrack {
        val minBytes = AudioTrack.getMinBufferSize(
            OpusPcm.SAMPLE_RATE,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        ).coerceAtLeast(OpusPcm.FRAME_PCM_BYTES)
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
        val format = AudioFormat.Builder()
            .setSampleRate(OpusPcm.SAMPLE_RATE)
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
            .build()
        val buf200ms = OpusPcm.SAMPLE_RATE / 5 * 2
        val buf320ms = OpusPcm.SAMPLE_RATE * 32 / 100 * 2
        for (sizeBytes in intArrayOf(buf200ms, buf320ms, minBytes)) {
            val track = try {
                AudioTrack.Builder()
                    .setAudioAttributes(attrs)
                    .setAudioFormat(format)
                    .setBufferSizeInBytes(sizeBytes)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build()
            } catch (_: Throwable) {
                null
            }
            if (track != null && track.state == AudioTrack.STATE_INITIALIZED) {
                return track
            }
            runCatching { track?.release() }
        }
        throw IllegalStateException("AudioTrack init failed")
    }

    @SuppressLint("MissingPermission")
    private fun buildAudioRecord(): AudioRecord {
        val minBytes = AudioRecord.getMinBufferSize(
            OpusPcm.SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        ).coerceAtLeast(OpusPcm.FRAME_PCM_BYTES)
        val format = AudioFormat.Builder()
            .setSampleRate(OpusPcm.SAMPLE_RATE)
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
            .build()
        for (source in intArrayOf(MediaRecorder.AudioSource.VOICE_COMMUNICATION, MediaRecorder.AudioSource.MIC)) {
            val rec = try {
                AudioRecord.Builder()
                    .setAudioSource(source)
                    .setAudioFormat(format)
                    .setBufferSizeInBytes(minBytes * 2)
                    .build()
            } catch (_: Throwable) {
                null
            }
            if (rec != null && rec.state == AudioRecord.STATE_INITIALIZED) {
                return rec
            }
            runCatching { rec?.release() }
        }
        throw IllegalStateException("AudioRecord init failed")
    }

    private companion object {
        const val PCM_QUEUE_CAPACITY = 6
        const val MAX_PCM_QUEUE_FRAMES = 4
    }
}
