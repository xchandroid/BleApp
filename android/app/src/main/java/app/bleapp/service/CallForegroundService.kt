package app.bleapp.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import app.bleapp.MainActivity
import app.bleapp.R
import app.bleapp.ble.CallPhase
import app.bleapp.ble.CallState

class CallForegroundService : Service() {
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_HANGUP) {
            runCatching { hangUpHandler?.invoke() }
            stopSelfCleanly()
            return START_NOT_STICKY
        }

        val peerName = intent?.getStringExtra(EXTRA_PEER).orEmpty().ifEmpty { "好友" }
        val phase = intent?.getStringExtra(EXTRA_PHASE)?.let {
            runCatching { CallPhase.valueOf(it) }.getOrNull()
        } ?: CallPhase.ACTIVE
        val connectedAt = intent?.getLongExtra(EXTRA_CONNECTED_AT, 0L) ?: 0L

        ensureChannel()
        val notification = buildNotification(peerName, phase, connectedAt)
        val hasMic = ContextCompat.checkSelfPermission(this, android.Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        val hasBt = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            ContextCompat.checkSelfPermission(this, android.Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
        val sdkQ = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
        var type = 0
        if (sdkQ && hasMic) type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        if (sdkQ && hasBt) type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE

        val started = runCatching {
            ServiceCompat.startForeground(this, NOTIF_ID, notification, type)
            true
        }.onFailure { android.util.Log.w("CallFgs", "primary startForeground type=$type failed: ${it.javaClass.simpleName}: ${it.message}") }
            .getOrDefault(false)
        if (!started) {
            val specialFallback = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            } else {
                0
            }
            val fallbackOk = runCatching {
                ServiceCompat.startForeground(this, NOTIF_ID, notification, specialFallback)
            }.onFailure {
                android.util.Log.w("CallFgs", "fallback startForeground failed: ${it.javaClass.simpleName}: ${it.message}")
            }.isSuccess
            if (!fallbackOk) {
                stopSelfCleanly()
                stopSelf()
                return START_NOT_STICKY
            }
        }
        acquireWakeLock()
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        releaseWakeLock()
        stopSelfCleanly()
        super.onDestroy()
    }

    private fun stopSelfCleanly() {
        runCatching { ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE) }
    }

    private fun acquireWakeLock() {
        val current = wakeLock
        if (current != null && current.isHeld) return
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "bleapp:call").apply {
            setReferenceCounted(false)
            runCatching { acquire() }
        }
    }

    private fun releaseWakeLock() {
        wakeLock?.let { runCatching { if (it.isHeld) it.release() } }
        wakeLock = null
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(CHANNEL_ID, "语音通话", NotificationManager.IMPORTANCE_LOW).apply {
                        description = "后台持续语音通话与浮窗提示"
                        setShowBadge(false)
                    },
                )
            }
        }
    }

    private fun buildNotification(peerName: String, phase: CallPhase, connectedAt: Long): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
            putExtra(MainActivity.EXTRA_EXPAND_CALL, true)
        }
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val contentPi = PendingIntent.getActivity(this, 0, openIntent, flags)
        val hangupPi = PendingIntent.getService(
            this,
            1,
            Intent(this, CallForegroundService::class.java).setAction(ACTION_HANGUP),
            flags,
        )
        val title = if (phase == CallPhase.OUTGOING) "正在呼叫 $peerName…" else "与 $peerName 语音通话中"
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher)
            .setContentTitle(title)
            .setContentText("点击返回通话界面")
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(phase == CallPhase.ACTIVE && connectedAt > 0)
            .setWhen(if (connectedAt > 0) connectedAt else System.currentTimeMillis())
            .setUsesChronometer(phase == CallPhase.ACTIVE && connectedAt > 0)
            .setContentIntent(contentPi)
            .addAction(0, "挂断", hangupPi)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "call_foreground"
        private const val NOTIF_ID = 1007
        private const val ACTION_HANGUP = "app.bleapp.action.CALL_HANGUP"
        private const val EXTRA_PEER = "peer"
        private const val EXTRA_PHASE = "phase"
        private const val EXTRA_CONNECTED_AT = "connectedAt"

        @Volatile
        var hangUpHandler: (() -> Unit)? = null

        fun startOrUpdate(context: Context, peerName: String, call: CallState) {
            val intent = Intent(context, CallForegroundService::class.java).apply {
                putExtra(EXTRA_PEER, peerName)
                putExtra(EXTRA_PHASE, call.phase.name)
                putExtra(EXTRA_CONNECTED_AT, call.connectedAt ?: 0L)
            }
            runCatching { ContextCompat.startForegroundService(context, intent) }
        }

        fun stop(context: Context) {
            runCatching { context.stopService(Intent(context, CallForegroundService::class.java)) }
        }
    }
}
