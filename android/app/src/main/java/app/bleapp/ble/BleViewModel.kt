package app.bleapp.ble

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import app.bleapp.core.data.LocalStore
import app.bleapp.core.model.DiscoveryFilter
import app.bleapp.core.model.Profile
import kotlinx.coroutines.flow.StateFlow

class BleViewModel(application: Application) : AndroidViewModel(application) {
    private val controller = BleController(application, LocalStore(application))

    val ui: StateFlow<UiState> = controller.ui
    val requiredPermissions: Array<String> get() = controller.requiredPermissions

    fun refreshEnvironment() = controller.refreshEnvironment()
    fun setInForeground(inForeground: Boolean) = controller.setInForeground(inForeground)
    fun setProfileVisible(visible: Boolean) = controller.setProfileVisible(visible)
    fun openProfile() = controller.openProfile()
    fun closeProfile() = controller.closeProfile()
    fun saveProfile(profile: Profile) = controller.saveProfile(profile)
    fun updateFilter(filter: DiscoveryFilter) = controller.updateFilter(filter)
    fun connectTo(peerId: String) = controller.connectTo(peerId)
    fun acceptIncomingConnection() = controller.acceptIncomingConnection()
    fun rejectIncomingConnection() = controller.rejectIncomingConnection()
    fun leaveChat() = controller.leaveChat()
    fun sendText(text: String) = controller.sendText(text)
    fun sendVoice(fileName: String, durationMs: Int) = controller.sendVoice(fileName, durationMs)
    fun resolveVoiceFile(fileName: String?) = controller.resolveVoiceFile(fileName)
    fun sendImage(uri: Uri) = controller.sendImage(uri)
    fun resolveImageFile(fileName: String?) = controller.resolveImageFile(fileName)
    fun startSpeedTest() = controller.startSpeedTest()
    fun startPingTest() = controller.startPingTest()
    fun resendMessage(localId: String) = controller.resendMessage(localId)
    fun clearNotice() = controller.clearNotice()
    fun startCall() = controller.startCall()
    fun acceptCall() = controller.acceptCall()
    fun rejectCall() = controller.rejectCall()
    fun endCall() = controller.endCall()
    fun setCallMuted(muted: Boolean) = controller.setCallMuted(muted)
    fun setCallSpeaker(on: Boolean) = controller.setCallSpeaker(on)

    override fun onCleared() {
        controller.shutdown()
        super.onCleared()
    }
}
