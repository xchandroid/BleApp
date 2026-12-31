package app.bleapp

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import app.bleapp.ble.BleViewModel
import app.bleapp.ble.CallPhase
import app.bleapp.service.CallForegroundService
import app.bleapp.service.CallOverlayBridge
import app.bleapp.service.CallOverlayController
import app.bleapp.ui.BleAppRoot
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val viewModel: BleViewModel by viewModels()
    private val activityStarted = MutableStateFlow(false)
    private val permissionRefreshTick = MutableStateFlow(0)
    private var notifPermissionRequested = false

    private val notifPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { permissionRefreshTick.value += 1 }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleIntentExtras(intent)
        CallForegroundService.hangUpHandler = { viewModel.endCall() }

        var lastFgsKey: String? = null
        lifecycleScope.launch {
            combine(
                viewModel.ui,
                activityStarted,
                CallOverlayBridge.minimized,
                permissionRefreshTick,
            ) { ui, started, minimized, _ ->
                OverlaySyncInput(
                    call = ui.chat?.call,
                    peerName = ui.chat?.peer?.nickname.orEmpty(),
                    appInForeground = started,
                    minimized = minimized,
                )
            }.collectLatest { input ->
                val call = input.call
                val fgsKey = if (call == null) null else "${call.id}|${call.phase}|${call.connectedAt}|${call.muted}|${input.peerName}"
                if (fgsKey != lastFgsKey) {
                    lastFgsKey = fgsKey
                    if (call != null) {
                        CallForegroundService.startOrUpdate(applicationContext, input.peerName, call)
                    } else {
                        CallForegroundService.stop(applicationContext)
                    }
                }
                if (call != null && !notifPermissionRequested && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                ) {
                    notifPermissionRequested = true
                    runCatching { notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) }
                }

                val showOverlay = call != null &&
                    call.phase != CallPhase.INCOMING &&
                    !input.appInForeground
                CallOverlayController.update(applicationContext, showOverlay, input.peerName, call)
            }
        }

        setContent {
            BleAppRoot(viewModel)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntentExtras(intent)
    }

    override fun onStart() {
        super.onStart()
        activityStarted.value = true
        permissionRefreshTick.value += 1
    }

    override fun onStop() {
        if (!isChangingConfigurations) activityStarted.value = false
        super.onStop()
    }

    override fun onDestroy() {
        CallForegroundService.hangUpHandler = null
        if (isFinishing) CallOverlayController.hide()
        super.onDestroy()
    }

    private fun handleIntentExtras(intent: Intent?) {
        if (intent?.getBooleanExtra(EXTRA_EXPAND_CALL, false) == true) {
            CallOverlayBridge.minimized.value = false
            intent.removeExtra(EXTRA_EXPAND_CALL)
        }
    }

    private data class OverlaySyncInput(
        val call: app.bleapp.ble.CallState?,
        val peerName: String,
        val appInForeground: Boolean,
        val minimized: Boolean,
    )

    companion object {
        const val EXTRA_EXPAND_CALL = "app.bleapp.extra.EXPAND_CALL"
    }
}
