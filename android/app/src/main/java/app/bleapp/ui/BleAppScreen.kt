@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package app.bleapp.ui


import android.Manifest
import android.net.Uri
import android.os.Build
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.MediaPlayer
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.tooling.preview.Preview
import app.bleapp.R
import app.bleapp.ble.AppScreen
import app.bleapp.ble.BleAvailability
import app.bleapp.ble.BleConstants
import app.bleapp.ble.BleViewModel
import app.bleapp.ble.CallPhase
import app.bleapp.ble.ChatState
import app.bleapp.ble.CallState
import app.bleapp.ble.LinkState
import app.bleapp.ble.SpeedTestStatus
import app.bleapp.ble.UiState
import app.bleapp.core.media.ImageTools
import app.bleapp.core.media.VoiceRecorder
import app.bleapp.core.model.CallOutcome
import app.bleapp.core.model.CallRecords
import app.bleapp.core.model.ChatMessage
import app.bleapp.core.model.DiscoveryFilter
import app.bleapp.core.model.Gender
import app.bleapp.core.model.MessageDirection
import app.bleapp.core.model.MessageKind
import app.bleapp.core.model.MessageStatus
import app.bleapp.core.model.NearbyPeer
import app.bleapp.core.model.Profile
import app.bleapp.core.model.ProfileTags
import app.bleapp.core.model.SpeedMetrics
import app.bleapp.service.CallOverlayBridge
import app.bleapp.service.CallOverlayController
import app.bleapp.ui.theme.BleAppTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

@Composable
fun BleAppRoot(viewModel: BleViewModel) {
    val ui by viewModel.ui.collectAsStateWithLifecycle()
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> viewModel.setInForeground(true)
                Lifecycle.Event.ON_STOP -> viewModel.setInForeground(false)
                Lifecycle.Event.ON_RESUME -> viewModel.refreshEnvironment()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(Unit) { viewModel.refreshEnvironment() }
    val context = LocalContext.current
    val callMinimized by CallOverlayBridge.minimized.collectAsStateWithLifecycle()
    var showOverlayPrompt by remember { mutableStateOf(false) }
    var lastCallId by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(ui.chat?.call?.id) {
        val currentId = ui.chat?.call?.id
        if (lastCallId != currentId) {
            if (lastCallId != null || currentId != null) CallOverlayBridge.minimized.value = false
            lastCallId = currentId
        }
    }
    BleAppTheme {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Box(modifier = Modifier.fillMaxSize()) {
                when (ui.screen) {
                    AppScreen.DISCOVERY -> DiscoveryScreen(ui, viewModel)
                    AppScreen.PROFILE -> ProfileEditScreen(
                        initial = ui.profile,
                        onBack = viewModel::closeProfile,
                        onSave = viewModel::saveProfile,
                    )
                    AppScreen.CHAT -> ChatScreen(
                        ui = ui,
                        viewModel = viewModel,
                        callMinimized = callMinimized,
                        onCallMinimizeChange = { min ->
                            CallOverlayBridge.minimized.value = min
                            if (min && !CallOverlayController.canDraw(context) && !overlayPromptDismissed) {
                                showOverlayPrompt = true
                            }
                        },
                    )
                }
                val chat = ui.chat
                val call = chat?.call
                if (chat != null && call != null && callMinimized && call.phase != CallPhase.INCOMING) {
                    CallFloatingBubble(
                        peer = chat.peer,
                        call = call,
                        onExpand = { CallOverlayBridge.minimized.value = false },
                    )
                }
            }
            val incomingConnectProfile = ui.incomingConnectRequest
            if (incomingConnectProfile != null) {
                IncomingConnectRequestDialog(
                    peer = incomingConnectProfile,
                    onAccept = viewModel::acceptIncomingConnection,
                    onReject = viewModel::rejectIncomingConnection,
                )
            }
            if (showOverlayPrompt) {
                AlertDialog(
                    onDismissRequest = {
                        overlayPromptDismissed = true
                        showOverlayPrompt = false
                    },
                    title = { Text("开启全局通话浮窗？") },
                    text = {
                        Text("开启“显示在其他应用上层”权限后，切到桌面或其他 App 时通话浮窗也会一直悬浮在屏幕上，点浮窗即可回到通话界面。不开启也可正常后台通话，仅能通过通知返回。")
                    },
                    confirmButton = {
                        TextButton(onClick = {
                            overlayPromptDismissed = true
                            showOverlayPrompt = false
                            runCatching {
                                context.startActivity(
                                    Intent(
                                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                        Uri.parse("package:${context.packageName}"),
                                    ),
                                )
                            }
                        }) { Text("去开启") }
                    },
                    dismissButton = {
                        TextButton(onClick = {
                            overlayPromptDismissed = true
                            showOverlayPrompt = false
                        }) { Text("暂不开启") }
                    },
                )
            }
        }
    }
}

private var overlayPromptDismissed: Boolean = false

@Composable
internal fun CallFloatingBubble(
    peer: Profile,
    call: CallState,
    onExpand: () -> Unit,
) {
    var nowMs by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(call.phase, call.connectedAt) {
        while (isActive && call.phase == CallPhase.ACTIVE) {
            nowMs = System.currentTimeMillis()
            delay(500)
        }
    }

    var containerSize by remember { mutableStateOf(IntSize.Zero) }
    var positionInitialized by remember(call.id) { mutableStateOf(false) }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { containerSize = it }
    ) {
        val density = LocalDensity.current
        val scope = rememberCoroutineScope()
        val containerWidth = containerSize.width.toFloat()
        val containerHeight = containerSize.height.toFloat()
        val bubbleWidth = with(density) { 116.dp.toPx() }
        val bubbleHeight = with(density) { 52.dp.toPx() }
        val edgeMargin = with(density) { 10.dp.toPx() }
        val minX = edgeMargin
        val maxX = (containerWidth - bubbleWidth - edgeMargin).coerceAtLeast(minX)
        val minY = WindowInsets.statusBars.getTop(density).toFloat() + edgeMargin
        val maxY = (
            containerHeight - WindowInsets.navigationBars.getBottom(density).toFloat() - bubbleHeight - edgeMargin
            ).coerceAtLeast(minY)
        val posX = remember(call.id) { Animatable(maxX) }
        val posY = remember(call.id) { Animatable((containerHeight * 0.26f).coerceIn(minY, maxY)) }

        LaunchedEffect(minX, maxX, minY, maxY, containerWidth, containerHeight) {
            if (containerWidth <= 0f || containerHeight <= 0f) return@LaunchedEffect
            if (!positionInitialized) {
                posX.snapTo(maxX)
                posY.snapTo((containerHeight * 0.26f).coerceIn(minY, maxY))
                positionInitialized = true
            } else {
                if (posX.value !in minX..maxX) posX.snapTo(posX.value.coerceIn(minX, maxX))
                if (posY.value !in minY..maxY) posY.snapTo(posY.value.coerceIn(minY, maxY))
            }
        }

        val timerText = when (call.phase) {
            CallPhase.ACTIVE -> {
                val seconds = (((call.connectedAt ?: nowMs).let { nowMs - it }) / 1000).coerceAtLeast(0)
                "%02d:%02d".format(seconds / 60, seconds % 60)
            }
            CallPhase.OUTGOING -> "呼叫中"
            CallPhase.INCOMING -> "来电中"
        }
        val subText = when {
            call.muted -> "已静音"
            call.phase == CallPhase.ACTIVE -> "通话中"
            else -> "语音通话"
        }

        Surface(
            modifier = Modifier
                .offset { IntOffset(posX.value.roundToInt(), posY.value.roundToInt()) }
                .graphicsLayer { alpha = if (positionInitialized) 1f else 0f }
                .size(width = 116.dp, height = 52.dp)
                .pointerInput(containerWidth, containerHeight) {
                    detectDragGestures(
                        onDrag = { change, dragAmount ->
                            change.consume()
                            scope.launch {
                                posX.snapTo((posX.value + dragAmount.x).coerceIn(minX, maxX))
                                posY.snapTo((posY.value + dragAmount.y).coerceIn(minY, maxY))
                            }
                        },
                        onDragEnd = {
                            val dockLeft = (posX.value + bubbleWidth / 2f) < (containerWidth / 2f)
                            val targetX = if (dockLeft) minX else maxX
                            scope.launch {
                                posX.animateTo(targetX, spring(stiffness = Spring.StiffnessMediumLow))
                            }
                        },
                    )
                }
                .clickable(onClick = onExpand)
                .semantics(mergeDescendants = true) {
                    contentDescription = "展开通话"
                    role = Role.Button
                },
            shape = RoundedCornerShape(26.dp),
            color = Color(0xFF14294B),
            border = BorderStroke(1.dp, Color(0xFF60A5FA).copy(alpha = 0.45f)),
            shadowElevation = 10.dp,
        ) {
            Row(
                modifier = Modifier.fillMaxSize().padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Avatar(peer.avatarId, 30.dp)
                Spacer(Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        timerText,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White,
                        maxLines = 1,
                    )
                    Text(
                        subText,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (call.muted) Color(0xFFFBBF24) else Color(0xFF93C5FD),
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

private val AnimeAvatarDrawables = listOf(
    R.drawable.avatar_0, R.drawable.avatar_1, R.drawable.avatar_2, R.drawable.avatar_3,
    R.drawable.avatar_4, R.drawable.avatar_5, R.drawable.avatar_6, R.drawable.avatar_7,
    R.drawable.avatar_8, R.drawable.avatar_9, R.drawable.avatar_10, R.drawable.avatar_11,
    R.drawable.avatar_12, R.drawable.avatar_13, R.drawable.avatar_14, R.drawable.avatar_15,
)

@Composable
private fun Avatar(
    avatarId: Int,
    size: Dp,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
) {
    val drawableId = AnimeAvatarDrawables[Math.floorMod(avatarId, AnimeAvatarDrawables.size)]
    Image(
        painter = painterResource(id = drawableId),
        contentDescription = contentDescription,
        modifier = modifier
            .size(size)
            .clip(CircleShape),
        contentScale = ContentScale.Crop,
    )
}

@Composable
private fun MiniTag(
    text: String,
    container: Color = MaterialTheme.colorScheme.secondaryContainer,
    content: Color = MaterialTheme.colorScheme.onSecondaryContainer,
) {
    Surface(shape = RoundedCornerShape(50), color = container) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            style = MaterialTheme.typography.labelSmall,
            color = content,
        )
    }
}

private fun genderTagColors(gender: Gender): Pair<Color, Color> = when (gender) {
    Gender.MALE -> Color(0xFFDBEAFE) to Color(0xFF1D4ED8)
    Gender.FEMALE -> Color(0xFFFCE7F3) to Color(0xFFBE185D)
    Gender.OTHER -> Color(0xFFEDE9FE) to Color(0xFF6D28D9)
    Gender.SECRET -> Color(0xFFE5E7EB) to Color(0xFF374151)
}

private fun ageLabel(age: Int, ageVisible: Boolean): String =
    if (ageVisible) "${age}岁" else "年龄保密"

@Composable
internal fun IncomingConnectRequestDialog(
    peer: Profile,
    onAccept: () -> Unit,
    onReject: () -> Unit,
) {
    Dialog(
        onDismissRequest = onReject,
        properties = DialogProperties(
            dismissOnBackPress = true,
            dismissOnClickOutside = false,
            usePlatformDefaultWidth = false,
        ),
    ) {
        val genderColors = genderTagColors(peer.gender)
        val intents = ProfileTags.labelsFor(peer.intentMask, ProfileTags.intents)
        val interests = ProfileTags.labelsFor(peer.interestsMask, ProfileTags.interests)
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 28.dp),
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surface,
            shadowElevation = 12.dp,
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 22.dp, vertical = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                MiniTag(
                    text = "蓝牙连接请求",
                    container = MaterialTheme.colorScheme.primaryContainer,
                    content = MaterialTheme.colorScheme.onPrimaryContainer,
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    "收到新的连接请求",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "对方希望与你建立蓝牙聊天",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(18.dp))
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Avatar(peer.avatarId, 58.dp)
                            Spacer(Modifier.width(14.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    peer.nickname,
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Spacer(Modifier.height(6.dp))
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    MiniTag(peer.gender.label, genderColors.first, genderColors.second)
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        ageLabel(peer.age, peer.ageVisible),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                        if (intents.isNotEmpty() || interests.isNotEmpty()) {
                            Spacer(Modifier.height(12.dp))
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                intents.forEach { label ->
                                    MiniTag(
                                        text = label,
                                        container = MaterialTheme.colorScheme.primaryContainer,
                                        content = MaterialTheme.colorScheme.onPrimaryContainer,
                                    )
                                }
                                interests.forEach { label ->
                                    MiniTag(
                                        text = label,
                                        container = MaterialTheme.colorScheme.surface,
                                        content = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(14.dp))
                Text(
                    "同意后双方进入聊天页；30 秒内未操作将自动关闭",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(20.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    OutlinedButton(
                        onClick = onReject,
                        modifier = Modifier.weight(1f).height(48.dp),
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    ) {
                        Text(
                            "拒绝",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    Button(
                        onClick = onAccept,
                        modifier = Modifier.weight(1f).height(48.dp),
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        Text("同意", fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

@Composable
private fun DiscoveryScreen(ui: UiState, viewModel: BleViewModel) {
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val noticeScope = rememberCoroutineScope()
    var askedPermissions by rememberSaveable { mutableStateOf(false) }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { viewModel.refreshEnvironment() }
    val enableBluetoothLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { viewModel.refreshEnvironment() }

    LaunchedEffect(ui.availability) {
        if (ui.availability == BleAvailability.NEEDS_PERMISSION && !askedPermissions) {
            askedPermissions = true
            permissionLauncher.launch(viewModel.requiredPermissions)
        }
    }
    LaunchedEffect(ui.notice) {
        val notice = ui.notice ?: return@LaunchedEffect
        viewModel.clearNotice()
        noticeScope.launch {
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarHostState.showSnackbar(notice)
        }
    }

    val filtered = remember(ui.nearby, ui.filter) { ui.nearby.filter(ui.filter::matches) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("附近", fontWeight = FontWeight.Bold)
                        Text(
                            "蓝牙直连 · 无需联网",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                actions = {
                    TextButton(
                        onClick = viewModel::openProfile,
                        enabled = ui.connectingPeerId == null,
                    ) {
                        Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("编辑名片")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    scrolledContainerColor = MaterialTheme.colorScheme.background,
                ),
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = padding.calculateTopPadding() + 4.dp,
                bottom = padding.calculateBottomPadding() + 24.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item { MyProfileCard(ui, viewModel) }
            if (ui.availability != BleAvailability.READY) {
                item {
                    AvailabilityBanner(
                        availability = ui.availability,
                        onRequestPermission = { permissionLauncher.launch(viewModel.requiredPermissions) },
                        onEnableBluetooth = {
                            val adapter = (context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter
                            if (adapter == null) {
                                viewModel.refreshEnvironment()
                            } else {
                                try {
                                    enableBluetoothLauncher.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
                                } catch (_: Exception) {
                                    viewModel.refreshEnvironment()
                                }
                            }
                        },
                        onRetry = viewModel::refreshEnvironment,
                    )
                }
            }
            item { FilterRow(ui.filter, viewModel::updateFilter) }
            item {
                RadarScanCard(
                    ui = ui,
                    peers = filtered,
                    onPeerClick = { viewModel.connectTo(it.id) },
                )
            }
            if (filtered.isNotEmpty()) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("附近的人", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "${filtered.size} 人",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                items(filtered, key = { it.id }) { peer ->
                    PeerCard(
                        peer = peer,
                        connecting = ui.connectingPeerId == peer.id,
                        awaitingConfirm = ui.awaitingPeerConfirm,
                        enabled = ui.connectingPeerId == null && ui.availability == BleAvailability.READY,
                        onConnect = { viewModel.connectTo(peer.id) },
                    )
                }
            }
        }
    }
}

@Composable
private fun MyProfileCard(ui: UiState, viewModel: BleViewModel) {
    val profile = ui.profile
    val intents = ProfileTags.labelsFor(profile.intentMask, ProfileTags.intents)
    val interests = ProfileTags.labelsFor(profile.interestsMask, ProfileTags.interests)
    val labels = (intents + interests).take(4)
    val moreCount = (intents.size + interests.size) - labels.size
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(
                Brush.linearGradient(
                    listOf(Color(0xFF2563EB), Color(0xFF0D9488)),
                ),
            )
            .padding(18.dp),
    ) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Avatar(
                    avatarId = profile.avatarId,
                    size = 58.dp,
                    modifier = Modifier.border(2.dp, Color.White.copy(alpha = 0.85f), CircleShape).padding(2.dp),
                )
                Spacer(Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "我的名片",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.78f),
                    )
                    Text(
                        profile.nickname,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        "${profile.gender.label} · ${ageLabel(profile.age, profile.ageVisible)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.88f),
                    )
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Switch(
                        checked = ui.profileVisible,
                        onCheckedChange = viewModel::setProfileVisible,
                        enabled = ui.connectingPeerId == null,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color(0xFF2563EB),
                            checkedTrackColor = Color.White,
                            checkedBorderColor = Color.Transparent,
                            uncheckedThumbColor = Color.White,
                            uncheckedTrackColor = Color.White.copy(alpha = 0.28f),
                            uncheckedBorderColor = Color.White.copy(alpha = 0.65f),
                        ),
                    )
                    Text(
                        if (ui.profileVisible) "附近可见" else "已隐藏",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White,
                    )
                }
            }
            if (labels.isNotEmpty()) {
                Spacer(Modifier.height(12.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    labels.forEach { label ->
                        Surface(shape = RoundedCornerShape(50), color = Color.White.copy(alpha = 0.18f)) {
                            Text(
                                label,
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White,
                            )
                        }
                    }
                    if (moreCount > 0) {
                        Surface(shape = RoundedCornerShape(50), color = Color.White.copy(alpha = 0.18f)) {
                            Text(
                                "+$moreCount",
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AvailabilityBanner(
    availability: BleAvailability,
    onRequestPermission: () -> Unit,
    onEnableBluetooth: () -> Unit,
    onRetry: () -> Unit,
) {
    data class BannerAction(val title: String, val body: String, val button: String?, val onClick: () -> Unit)

    val banner = when (availability) {
        BleAvailability.NEEDS_PERMISSION -> BannerAction(
            title = "需要蓝牙权限",
            body = "允许“附近设备”权限后，才能发现附近的人并被对方发现。",
            button = "授予权限",
            onClick = onRequestPermission,
        )
        BleAvailability.BLUETOOTH_OFF -> BannerAction(
            title = "蓝牙未开启",
            body = "请开启蓝牙，应用会自动继续发现附近的人。",
            button = "开启蓝牙",
            onClick = onEnableBluetooth,
        )
        BleAvailability.LOCATION_OFF -> BannerAction(
            title = "需要开启定位服务",
            body = "Android 11 及以下系统扫描低功耗蓝牙设备需要系统定位开关。",
            button = "重新检查",
            onClick = onRetry,
        )
        BleAvailability.UNSUPPORTED -> BannerAction(
            title = "设备不支持",
            body = "当前设备不支持低功耗蓝牙（BLE），无法使用 BleApp。",
            button = null,
            onClick = {},
        )
        BleAvailability.CHECKING -> BannerAction(
            title = "正在检查蓝牙…",
            body = "正在确认蓝牙与权限状态。",
            button = null,
            onClick = {},
        )
        BleAvailability.READY -> return
    }

    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
    ) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Default.Info,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(20.dp),
                    )
                }
                Spacer(Modifier.width(10.dp))
                Text(banner.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            }
            Spacer(Modifier.height(6.dp))
            Text(
                banner.body,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (banner.button != null) {
                Spacer(Modifier.height(10.dp))
                Button(onClick = banner.onClick, shape = RoundedCornerShape(12.dp)) {
                    Text(banner.button)
                }
            }
        }
    }
}

@Composable
private fun FilterRow(filter: DiscoveryFilter, onUpdate: (DiscoveryFilter) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilterChip(
                selected = filter.gender == null,
                onClick = { onUpdate(filter.copy(gender = null)) },
                label = { Text("全部") },
                leadingIcon = if (filter.gender == null) {
                    { Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp)) }
                } else {
                    null
                },
            )
            Gender.entries.forEach { gender ->
                val selected = filter.gender == gender
                FilterChip(
                    selected = selected,
                    onClick = { onUpdate(filter.copy(gender = if (selected) null else gender)) },
                    label = { Text(gender.label) },
                    leadingIcon = if (selected) {
                        { Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp)) }
                    } else {
                        null
                    },
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilterChip(
                selected = filter.onlyWithAge,
                onClick = { onUpdate(filter.copy(onlyWithAge = !filter.onlyWithAge)) },
                label = { Text("只看公开年龄") },
                leadingIcon = if (filter.onlyWithAge) {
                    { Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp)) }
                } else {
                    null
                },
            )
        }
    }
}

@Composable
private fun RadarScanCard(
    ui: UiState,
    peers: List<NearbyPeer>,
    onPeerClick: (NearbyPeer) -> Unit,
) {
    RadarPanel(
        profile = ui.profile,
        peers = peers,
        isScanning = ui.availability == BleAvailability.READY && ui.scanning,
        isReady = ui.availability == BleAvailability.READY,
        profileVisible = ui.profileVisible,
        connectingPeerId = ui.connectingPeerId,
        onPeerClick = onPeerClick,
    )
}

@Composable
private fun RadarPanel(
    profile: Profile,
    peers: List<NearbyPeer>,
    isScanning: Boolean,
    isReady: Boolean,
    profileVisible: Boolean,
    connectingPeerId: String?,
    onPeerClick: (NearbyPeer) -> Unit,
) {
    val transition = rememberInfiniteTransition(label = "radar")
    val sweepAngle by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(animation = tween(durationMillis = 3200, easing = LinearEasing)),
        label = "sweepAngle",
    )
    val rippleProgress by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(animation = tween(durationMillis = 2600, easing = LinearEasing)),
        label = "rippleProgress",
    )
    val dotAlpha by transition.animateFloat(
        initialValue = 0.35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(animation = tween(durationMillis = 900, easing = LinearEasing)),
        label = "dotAlpha",
    )

    val shownBlips = remember(peers) {
        val sorted = peers.sortedWith(compareByDescending<NearbyPeer> { it.rssi }.thenBy { it.id }).take(12)
        val used = BooleanArray(radarSlots.size)
        val result = ArrayList<Triple<NearbyPeer, Float, Float>>(sorted.size)
        sorted.forEachIndexed { index, peer ->
            val range = when (index) {
                in 0..2 -> 0..2
                in 3..6 -> 3..6
                else -> 7..10
            }
            val hash = peer.id.hashCode()
            val mixed = (hash * 0x9E3779B1.toInt()) xor (hash ushr 16)
            val prefAngle = ((mixed.toLong() and 0xFFFFFFFFL) % 3600L).toFloat() / 10f
            var bestSlot = -1
            var bestDiff = 999f
            for (i in range) {
                if (used[i]) continue
                val diff = kotlin.math.abs(((prefAngle - radarSlots[i].second + 540f) % 360f) - 180f)
                if (diff < bestDiff) {
                    bestDiff = diff
                    bestSlot = i
                }
            }
            used[bestSlot] = true
            result.add(Triple(peer, radarSlots[bestSlot].second, radarSlots[bestSlot].first))
        }
        result
    }

    Card(
        shape = RoundedCornerShape(28.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF0A1C33)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(Brush.linearGradient(listOf(Color(0xFF0C203B), Color(0xFF0E3642), Color(0xFF0A1B31))))
                .padding(horizontal = 16.dp, vertical = 14.dp),
        ) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(
                            if (isScanning) Color(0xFF34D399).copy(alpha = dotAlpha)
                            else Color(0xFFFBBF24),
                        ),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    if (isScanning) {
                        "雷达扫描中" + if (profileVisible) "" else " · 名片已隐藏"
                    } else {
                        "雷达已暂停"
                    },
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                )
                Spacer(Modifier.weight(1f))
                Surface(shape = RoundedCornerShape(50), color = Color.White.copy(alpha = 0.12f)) {
                    Text(
                        "附近 ${peers.size} 人",
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        style = MaterialTheme.typography.labelSmall,
                        color = Color(0xFF99F6E4),
                    )
                }
            }

            Spacer(Modifier.height(8.dp))
            Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                var radarSizePx by remember { mutableStateOf(0) }
                val density = LocalDensity.current
                val blipBoxSize = 36.dp
                val blipBoxHalfPx = with(density) { (blipBoxSize / 2).toPx() }

                Box(
                    modifier = Modifier
                        .widthIn(max = 288.dp)
                        .fillMaxWidth()
                        .aspectRatio(1f)
                        .onSizeChanged { radarSizePx = it.width },
                    contentAlignment = Alignment.Center,
                ) {
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val center = Offset(size.width / 2f, size.height / 2f)
                            val maxR = size.minDimension / 2f - 8.dp.toPx()

                            drawCircle(
                                brush = Brush.radialGradient(
                                    colors = listOf(Color(0xFF155263), Color(0xFF0D2B45), Color(0xFF091B30)),
                                    center = center,
                                    radius = maxR,
                                ),
                                radius = maxR,
                                center = center,
                            )

                            val ringColor = Color(0xFF5EEAD4)
                            listOf(0.25f, 0.5f, 0.75f, 1.0f).forEach { fraction ->
                                drawCircle(
                                    color = ringColor.copy(alpha = if (fraction == 1f) 0.38f else 0.16f),
                                    radius = maxR * fraction,
                                    center = center,
                                    style = Stroke(width = 1.dp.toPx()),
                                )
                            }
                            drawCircle(
                                color = ringColor.copy(alpha = 0.22f),
                                radius = maxR + 3.dp.toPx(),
                                center = center,
                                style = Stroke(
                                    width = 1.dp.toPx(),
                                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 10f)),
                                ),
                            )

                            for (deg in 0 until 360 step 45) {
                                val rad = Math.toRadians(deg.toDouble())
                                drawLine(
                                    color = ringColor.copy(alpha = 0.1f),
                                    start = Offset(
                                        center.x + cos(rad).toFloat() * maxR * 0.2f,
                                        center.y + sin(rad).toFloat() * maxR * 0.2f,
                                    ),
                                    end = Offset(
                                        center.x + cos(rad).toFloat() * maxR,
                                        center.y + sin(rad).toFloat() * maxR,
                                    ),
                                    strokeWidth = 1.dp.toPx(),
                                )
                            }
                            for (deg in 0 until 360 step 10) {
                                val rad = Math.toRadians(deg.toDouble())
                                val rStart = maxR * if (deg % 30 == 0) 0.93f else 0.965f
                                drawLine(
                                    color = ringColor.copy(alpha = 0.28f),
                                    start = Offset(
                                        center.x + cos(rad).toFloat() * rStart,
                                        center.y + sin(rad).toFloat() * rStart,
                                    ),
                                    end = Offset(
                                        center.x + cos(rad).toFloat() * maxR,
                                        center.y + sin(rad).toFloat() * maxR,
                                    ),
                                    strokeWidth = 1.dp.toPx(),
                                )
                            }

                            if (isScanning) {
                                drawCircle(
                                    color = Color(0xFF34D399).copy(alpha = (1f - rippleProgress) * 0.32f),
                                    radius = maxR * rippleProgress.coerceAtLeast(0.02f),
                                    center = center,
                                    style = Stroke(width = 2.dp.toPx()),
                                )
                                rotate(degrees = sweepAngle, pivot = center) {
                                    drawCircle(
                                        brush = Brush.sweepGradient(
                                            0.74f to Color.Transparent,
                                            1.0f to Color(0x6634D399),
                                            center = center,
                                        ),
                                        radius = maxR,
                                        center = center,
                                    )
                                    drawLine(
                                        color = Color(0xCC6EE7B7),
                                        start = center,
                                        end = Offset(center.x + maxR, center.y),
                                        strokeWidth = 2.dp.toPx(),
                                    )
                                }

                                shownBlips.forEach { (peer, angle, distFrac) ->
                                    val lag = ((sweepAngle - angle) % 360f + 360f) % 360f
                                    if (lag < 70f) {
                                        val intensity = 1f - lag / 70f
                                        val rad = Math.toRadians(angle.toDouble())
                                        val orbitR = maxR * distFrac
                                        val pos = Offset(
                                            center.x + cos(rad).toFloat() * orbitR,
                                            center.y + sin(rad).toFloat() * orbitR,
                                        )
                                        val accent = radarGenderAccent(peer.advertised.gender)
                                        drawCircle(
                                            color = accent.copy(alpha = 0.26f * intensity),
                                            radius = blipBoxHalfPx * (0.95f + 0.35f * intensity),
                                            center = pos,
                                        )
                                        drawCircle(
                                            color = accent.copy(alpha = 0.85f * intensity),
                                            radius = blipBoxHalfPx * 0.94f,
                                            center = pos,
                                            style = Stroke(width = 2.dp.toPx()),
                                        )
                                    }
                                }
                            }

                            drawCircle(
                                color = Color(0xFF34D399).copy(alpha = 0.2f),
                                radius = blipBoxHalfPx * 1.35f,
                                center = center,
                            )
                        }

                        val centerPx = radarSizePx / 2f
                        val maxOrbitPx = centerPx - with(density) { 8.dp.toPx() }
                        shownBlips.forEach { (peer, angle, distFrac) ->
                            val rad = Math.toRadians(angle.toDouble())
                            val orbitPx = maxOrbitPx * distFrac
                            val x = centerPx + cos(rad).toFloat() * orbitPx - blipBoxHalfPx
                            val y = centerPx + sin(rad).toFloat() * orbitPx - blipBoxHalfPx
                            val connecting = connectingPeerId == peer.id
                            val canConnect = isReady && connectingPeerId == null
                            Box(
                                modifier = Modifier
                                    .offset { IntOffset(x.roundToInt(), y.roundToInt()) }
                                    .size(blipBoxSize)
                                    .clip(CircleShape)
                                    .semantics { contentDescription = "${peer.advertised.nickname.ifBlank { "附近用户" }} 连接" }
                                    .clickable(enabled = canConnect, role = Role.Button) { onPeerClick(peer) },
                                contentAlignment = Alignment.Center,
                            ) {
                                Avatar(
                                    avatarId = peer.advertised.avatarId,
                                    size = 28.dp,
                                    modifier = Modifier.border(
                                        2.dp,
                                        radarGenderAccent(peer.advertised.gender),
                                        CircleShape,
                                    ),
                                )
                                if (connecting) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(36.dp),
                                        strokeWidth = 2.dp,
                                        color = Color(0xFF34D399),
                                    )
                                }
                            }
                        }

                        Avatar(
                            avatarId = profile.avatarId,
                            size = 44.dp,
                            modifier = Modifier
                                .align(Alignment.Center)
                                .border(2.dp, Color.White.copy(alpha = 0.9f), CircleShape),
                        )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                horizontalArrangement = Arrangement.Center,
            ) {
                Text(
                    "● 男",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color(0xFF60A5FA),
                )
                Spacer(Modifier.width(14.dp))
                Text(
                    "● 女",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color(0xFFF472B6),
                )
                Spacer(Modifier.width(14.dp))
                Text(
                    "● 其他/保密",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color(0xFFC4B5FD),
                )
            }

            Spacer(Modifier.height(6.dp))
            Text(
                text = when {
                    !isReady -> "开启蓝牙并授予附近设备权限后，雷达将自动扫描"
                    !isScanning -> "扫描已暂停，回到发现页会自动恢复"
                    peers.isEmpty() -> "暂未发现附近的人 · 让对方打开 BleApp 并停留在发现页"
                    else -> "信号越强越靠近中心 · 点雷达头像或下方名片即可连接"
                },
                modifier = Modifier.fillMaxWidth(),
                style = MaterialTheme.typography.labelSmall,
                color = Color.White.copy(alpha = 0.72f),
                textAlign = TextAlign.Center,
            )
        }
    }
}

private val radarSlots = listOf(
    0.334f to 80.5f, 0.334f to 188.1f, 0.334f to 305.9f,
    0.592f to 55.0f, 0.592f to 153.2f, 0.592f to 230.0f, 0.592f to 331.7f,
    0.848f to 34.1f, 0.848f to 106.8f, 0.848f to 171.4f, 0.848f to 250.4f, 0.848f to 316.7f,
)

private fun radarGenderAccent(gender: Gender): Color = when (gender) {
    Gender.MALE -> Color(0xFF60A5FA)
    Gender.FEMALE -> Color(0xFFF472B6)
    Gender.OTHER -> Color(0xFFC084FC)
    Gender.SECRET -> Color(0xFFA78BFA)
}

private fun signalLevel(rssi: Int): Int = when {
    rssi >= -62 -> 3
    rssi >= -76 -> 2
    else -> 1
}

private fun signalLevelLabel(level: Int): String = when (level) {
    3 -> "很强"
    2 -> "良好"
    else -> "较弱"
}

@Composable
private fun SignalBadge(rssi: Int) {
    val active = signalLevel(rssi)
    val label = signalLevelLabel(active)
    Column(horizontalAlignment = Alignment.End) {
        Row(
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            for (index in 0 until 3) {
                val barHeight = when (index) {
                    0 -> 5.dp
                    1 -> 8.dp
                    else -> 11.dp
                }
                Box(
                    modifier = Modifier
                        .width(4.dp)
                        .height(barHeight)
                        .clip(RoundedCornerShape(2.dp))
                        .background(
                            if (index < active) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
                            },
                        ),
                )
            }
        }
        Spacer(Modifier.height(2.dp))
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun PeerCard(
    peer: NearbyPeer,
    connecting: Boolean,
    awaitingConfirm: Boolean = false,
    enabled: Boolean,
    onConnect: () -> Unit,
) {
    val advertised = peer.advertised
    val genderColors = genderTagColors(advertised.gender)
    val intents = ProfileTags.labelsFor(advertised.intentMask, ProfileTags.intents)
    val interests = ProfileTags.labelsFor(advertised.interestsMask, ProfileTags.interests)
    val shownIntents = intents.take(3)
    val shownInterests = interests.take(3)
    val moreCount = (intents.size - shownIntents.size) + (interests.size - shownInterests.size)

    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, role = Role.Button, onClick = onConnect),
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(contentAlignment = Alignment.Center) {
                Avatar(advertised.avatarId, 54.dp)
                if (connecting) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(62.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        advertised.nickname.ifBlank { "附近用户" },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    Spacer(Modifier.width(8.dp))
                    MiniTag(advertised.gender.label, genderColors.first, genderColors.second)
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    ageLabel(advertised.age, advertised.ageVisible),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (shownIntents.isNotEmpty() || shownInterests.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        shownIntents.forEach { label ->
                            MiniTag(
                                text = label,
                                container = MaterialTheme.colorScheme.primaryContainer,
                                content = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                        }
                        shownInterests.forEach { label ->
                            MiniTag(
                                text = label,
                                container = MaterialTheme.colorScheme.surfaceVariant,
                                content = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (moreCount > 0) {
                            MiniTag(
                                text = "+$moreCount",
                                container = MaterialTheme.colorScheme.surfaceVariant,
                                content = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.width(8.dp))
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.Center) {
                SignalBadge(peer.rssi)
                Spacer(Modifier.height(8.dp))
                Text(
                    if (connecting) (if (awaitingConfirm) "等待对方确认…" else "连接中…") else "连接",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}

@Composable
private fun ProfileEditScreen(
    initial: Profile,
    onBack: () -> Unit,
    onSave: (Profile) -> Unit,
) {
    var draft by remember(initial.deviceId) { mutableStateOf(initial) }
    BackHandler(onBack = onBack)

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("编辑名片", fontWeight = FontWeight.SemiBold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                actions = {
                    TextButton(onClick = { onSave(draft) }) {
                        Text("保存", fontWeight = FontWeight.SemiBold)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    scrolledContainerColor = MaterialTheme.colorScheme.background,
                ),
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .windowInsetsPadding(WindowInsets.ime)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            SectionTitle("昵称")
            OutlinedTextField(
                value = draft.nickname,
                onValueChange = { draft = draft.copy(nickname = it.take(16)) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text("昵称") },
                placeholder = { Text("输入昵称") },
                supportingText = { Text("最多 16 个字，附近的人可直接看到") },
                shape = RoundedCornerShape(14.dp),
            )

            SectionTitle("性别")
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Gender.entries.forEach { gender ->
                    val selected = draft.gender == gender
                    FilterChip(
                        selected = selected,
                        onClick = { draft = draft.copy(gender = gender) },
                        label = { Text(gender.label) },
                        leadingIcon = if (selected) {
                            { Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp)) }
                        } else {
                            null
                        },
                    )
                }
            }

            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
            ) {
                Column(Modifier.fillMaxWidth().padding(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("公开年龄", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            Text(
                                "关闭后对方只能看到“年龄保密”",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = draft.ageVisible,
                            onCheckedChange = { draft = draft.copy(ageVisible = it) },
                        )
                    }
                    if (draft.ageVisible) {
                        Spacer(Modifier.height(6.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "${draft.age} 岁",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        Slider(
                            value = draft.age.toFloat(),
                            onValueChange = { draft = draft.copy(age = it.roundToInt().coerceIn(18, 80)) },
                            valueRange = 18f..80f,
                            steps = 61,
                        )
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("18", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("80", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }

            SectionTitle("动漫头像")
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                for (row in 0 until 4) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                    ) {
                        for (col in 0 until 4) {
                            val avatarId = row * 4 + col
                            val selected = Math.floorMod(draft.avatarId, AnimeAvatarDrawables.size) == avatarId
                            Box(
                                modifier = Modifier
                                    .size(72.dp)
                                    .clickable { draft = draft.copy(avatarId = avatarId) },
                                contentAlignment = Alignment.Center,
                            ) {
                                Avatar(avatarId, 60.dp, contentDescription = "头像 ${avatarId + 1}")
                                if (selected) {
                                    Box(
                                        modifier = Modifier
                                            .size(68.dp)
                                            .border(3.dp, MaterialTheme.colorScheme.primary, CircleShape),
                                    )
                                }
                            }
                        }
                    }
                }
            }

            SectionTitle("意向标签")
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ProfileTags.intents.forEach { option ->
                    val selected = draft.intentMask and option.mask != 0
                    FilterChip(
                        selected = selected,
                        onClick = { draft = draft.copy(intentMask = draft.intentMask xor option.mask) },
                        label = { Text(option.label) },
                        leadingIcon = if (selected) {
                            { Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp)) }
                        } else {
                            null
                        },
                    )
                }
            }

            SectionTitle("兴趣标签")
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ProfileTags.interests.forEach { option ->
                    val selected = draft.interestsMask and option.mask != 0
                    FilterChip(
                        selected = selected,
                        onClick = { draft = draft.copy(interestsMask = draft.interestsMask xor option.mask) },
                        label = { Text(option.label) },
                        leadingIcon = if (selected) {
                            { Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp)) }
                        } else {
                            null
                        },
                    )
                }
            }

            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Icon(
                        imageVector = Icons.Default.Info,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "名片通过蓝牙广播公开给附近的人，不经过任何服务器。请只填写愿意展示的信息。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurface,
    )
}

@Composable
private fun ChatScreen(
    ui: UiState,
    viewModel: BleViewModel,
    callMinimized: Boolean = false,
    onCallMinimizeChange: (Boolean) -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val chat = ui.chat ?: return
    var input by remember { mutableStateOf("") }
    val listState = rememberLazyListState()
    val snackbarHostState = remember { SnackbarHostState() }
    var showCallBackConfirm by remember { mutableStateOf(false) }
    LaunchedEffect(chat.call?.id) { showCallBackConfirm = false }

    fun leaveOrConfirmCall() {
        if (chat.call != null) showCallBackConfirm = true else viewModel.leaveChat()
    }

    BackHandler {
        if (callMinimized) onCallMinimizeChange(false) else leaveOrConfirmCall()
    }

    fun showLocalSnack(text: String) {
        scope.launch {
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarHostState.showSnackbar(text)
        }
    }

    LaunchedEffect(ui.notice) {
        val notice = ui.notice ?: return@LaunchedEffect
        snackbarHostState.currentSnackbarData?.dismiss()
        snackbarHostState.showSnackbar(notice)
        viewModel.clearNotice()
    }

    val voiceRecorder = remember { VoiceRecorder(context) }
    var voiceMode by remember { mutableStateOf(false) }
    var recording by remember { mutableStateOf(false) }
    var cancelArmed by remember { mutableStateOf(false) }
    var elapsedMs by remember { mutableStateOf(0L) }

    var mediaPlayer by remember { mutableStateOf<MediaPlayer?>(null) }
    var playingLocalId by remember { mutableStateOf<String?>(null) }
    var previewImage by remember { mutableStateOf<ChatMessage?>(null) }
    var showSpeedDialog by remember { mutableStateOf(false) }
    val imagePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent(),
    ) { uri: Uri? ->
        if (uri != null) {
            if (chat.link == LinkState.CONNECTED) viewModel.sendImage(uri)
            else showLocalSnack("未连接，无法发送图片")
        }
    }

    fun stopPlayback() {
        mediaPlayer?.let { player ->
            runCatching { player.stop() }
            runCatching { player.release() }
        }
        mediaPlayer = null
        playingLocalId = null
    }

    fun cancelRecordingInternal() {
        if (!recording) return
        recording = false
        cancelArmed = false
        voiceRecorder.cancel()
    }

    fun startRecordingNow() {
        if (recording) return
        if (chat.link != LinkState.CONNECTED) return
        stopPlayback()
        val file = voiceRecorder.start()
        if (file == null) {
            showLocalSnack("无法启动录音，请检查麦克风是否可用")
            return
        }
        elapsedMs = 0L
        cancelArmed = false
        recording = true
    }

    fun finishRecording(cancelled: Boolean) {
        if (!recording) return
        recording = false
        val duration = elapsedMs
        cancelArmed = false
        if (cancelled) {
            voiceRecorder.cancel()
            showLocalSnack("已取消发送")
            return
        }
        val file = voiceRecorder.stopAndSave()
        if (file == null) {
            showLocalSnack(if (duration < BleConstants.VOICE_MIN_DURATION_MS) "说话时间太短，未发送" else "录音失败，请重试")
            return
        }
        if (duration < BleConstants.VOICE_MIN_DURATION_MS) {
            file.delete()
            showLocalSnack("说话时间太短，未发送")
            return
        }
        viewModel.sendVoice(file.name, duration.toInt())
    }

    var pendingAudioAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    val audioPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        val pending = pendingAudioAction
        pendingAudioAction = null
        when {
            granted && pending != null -> pending()
            granted -> showLocalSnack("录音权限已开启，请再次按住说话")
            else -> showLocalSnack("需要麦克风权限才能使用语音功能")
        }
    }

    fun runWithMicPermission(action: () -> Unit) {
        val granted = context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            action()
        } else {
            pendingAudioAction = action
            audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    fun startCallWithPermission() {
        if (chat.link != LinkState.CONNECTED || chat.call != null) return
        cancelRecordingInternal()
        stopPlayback()
        runWithMicPermission { viewModel.startCall() }
    }

    fun acceptCallWithPermission() {
        cancelRecordingInternal()
        stopPlayback()
        runWithMicPermission { viewModel.acceptCall() }
    }

    fun onPressStart() {
        if (recording || chat.link != LinkState.CONNECTED) return
        val granted = context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (!granted) {
            audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            return
        }
        startRecordingNow()
    }

    fun toggleVoicePlayback(message: ChatMessage) {
        if (playingLocalId == message.localId) {
            stopPlayback()
            return
        }
        stopPlayback()
        val file = viewModel.resolveVoiceFile(message.voiceFileName)
        if (file == null || !file.exists()) {
            showLocalSnack("语音文件不存在或已损坏")
            return
        }
        val player = MediaPlayer()
        mediaPlayer = player
        playingLocalId = message.localId
        try {
            player.setDataSource(file.absolutePath)
            player.setOnPreparedListener { mp ->
                if (mediaPlayer === mp) runCatching { mp.start() } else runCatching { mp.release() }
            }
            player.setOnCompletionListener { mp ->
                if (mediaPlayer === mp) {
                    runCatching { mp.release() }
                    mediaPlayer = null
                    playingLocalId = null
                }
            }
            player.setOnErrorListener { mp, _, _ ->
                if (mediaPlayer === mp) {
                    runCatching { mp.release() }
                    mediaPlayer = null
                    playingLocalId = null
                    showLocalSnack("语音播放失败")
                }
                true
            }
            player.prepareAsync()
        } catch (_: Exception) {
            runCatching { player.release() }
            if (mediaPlayer === player) mediaPlayer = null
            playingLocalId = null
            showLocalSnack("语音播放失败")
        }
    }

    LaunchedEffect(recording) {
        if (!recording) return@LaunchedEffect
        val startAt = System.currentTimeMillis()
        while (isActive && recording) {
            elapsedMs = System.currentTimeMillis() - startAt
            if (elapsedMs >= BleConstants.VOICE_MAX_DURATION_MS) {
                finishRecording(false)
                break
            }
            delay(50)
        }
    }

    LaunchedEffect(chat.link) {
        if (chat.link != LinkState.CONNECTED) {
            cancelRecordingInternal()
            stopPlayback()
        }
    }

    LaunchedEffect(chat.call != null) {
        if (chat.call != null) {
            cancelRecordingInternal()
            stopPlayback()
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            voiceRecorder.cancel()
            stopPlayback()
        }
    }

    LaunchedEffect(chat.messages.size) {
        if (chat.messages.isNotEmpty()) {
            listState.animateScrollToItem(chat.messages.lastIndex)
        }
    }

    val peerSummary = "${chat.peer.gender.label} · ${ageLabel(chat.peer.age, chat.peer.ageVisible)}"
    val availabilityReady = ui.availability == BleAvailability.READY
    val statusText = when (chat.link) {
        LinkState.CONNECTED -> "$peerSummary · 蓝牙已连接"
        LinkState.HANDSHAKING -> "正在建立连接…"
        LinkState.CONNECTING -> "正在重新连接…"
        LinkState.WAITING -> if (availabilityReady) "正在等对方上线…" else (chat.disconnectReason ?: "连接已断开")
        LinkState.DISCONNECTED -> chat.disconnectReason ?: "连接已断开"
    }
    val statusColor = when (chat.link) {
        LinkState.CONNECTED -> Color(0xFF16A34A)
        LinkState.DISCONNECTED -> MaterialTheme.colorScheme.error
        LinkState.WAITING -> if (availabilityReady) Color(0xFFF59E0B) else MaterialTheme.colorScheme.error
        else -> Color(0xFFF59E0B)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Avatar(chat.peer.avatarId, 36.dp)
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text(
                                chat.peer.nickname,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    modifier = Modifier
                                        .size(7.dp)
                                        .clip(CircleShape)
                                        .background(statusColor),
                                )
                                Spacer(Modifier.width(5.dp))
                                Text(
                                    statusText,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                val signalRssi = chat.signalRssi
                                if (signalRssi != null) {
                                    Spacer(Modifier.width(6.dp))
                                    ChatSignalIndicator(rssi = signalRssi)
                                }
                            }
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = ::leaveOrConfirmCall) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                actions = {
                    val canCall = chat.link == LinkState.CONNECTED && chat.call == null
                    IconButton(onClick = { showSpeedDialog = true }, enabled = chat.link == LinkState.CONNECTED) {
                        Icon(
                            AppIcons.Speed,
                            contentDescription = "传输测速",
                            tint = if (chat.link == LinkState.CONNECTED) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
                        )
                    }
                    IconButton(onClick = ::startCallWithPermission, enabled = canCall) {
                        Icon(
                            AppIcons.Phone,
                            contentDescription = "语音通话",
                            tint = if (canCall) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    scrolledContainerColor = MaterialTheme.colorScheme.background,
                ),
            )
        },
        bottomBar = {
            ChatBottomBar(
                link = chat.link,
                availability = ui.availability,
                input = input,
                onInputChange = { input = it.take(500) },
                onSend = {
                    val text = input.trim()
                    if (text.isNotEmpty()) {
                        viewModel.sendText(text)
                        input = ""
                    }
                },
                onLeave = viewModel::leaveChat,
                voiceMode = voiceMode,
                recording = recording,
                cancelArmed = cancelArmed,
                onToggleVoiceMode = {
                    if (voiceMode) cancelRecordingInternal()
                    voiceMode = !voiceMode
                },
                onStartRecording = ::onPressStart,
                onFinishRecording = ::finishRecording,
                onCancelArmedChange = { cancelArmed = it },
                onPickImage = {
                    if (chat.link == LinkState.CONNECTED) imagePickerLauncher.launch("image/*")
                    else showLocalSnack("未连接，无法发送图片")
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        Box(modifier = Modifier.fillMaxSize().padding(padding)) {
            if (chat.messages.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Avatar(chat.peer.avatarId, 76.dp)
                    Spacer(Modifier.height(16.dp))
                    Text(
                        "已与 ${chat.peer.nickname} 建立连接",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "消息通过蓝牙直接发送，不经过服务器。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(chat.messages, key = { it.localId }) { message ->
                        MessageBubble(
                            message = message,
                            canResend = chat.link == LinkState.CONNECTED,
                            isPlaying = playingLocalId == message.localId,
                            canCall = chat.link == LinkState.CONNECTED && chat.call == null,
                            onCallClick = { runWithMicPermission(viewModel::startCall) },
                            onPlayVoice = { toggleVoicePlayback(message) },
                            onResend = { viewModel.resendMessage(message.localId) },
                            imageFile = if (message.kind == MessageKind.IMAGE) viewModel.resolveImageFile(message.imageFileName) else null,
                            onImageClick = { previewImage = message },
                        )
                    }
                }
            }
            if (recording) {
                VoiceRecordingCard(
                    elapsedMs = elapsedMs,
                    cancelArmed = cancelArmed,
                    modifier = Modifier.align(Alignment.Center),
                )
            }
        }
    }

    LaunchedEffect(chat.link) {
        if (chat.link != LinkState.CONNECTED) showSpeedDialog = false
    }
    LaunchedEffect(chat.speedTest?.sessionId, chat.speedTest?.status) {
        if (chat.speedTest?.status == SpeedTestStatus.RUNNING) showSpeedDialog = true
    }

    if (showSpeedDialog) {
        SpeedTestDialog(
            chat = chat,
            onStartSpeedTest = viewModel::startSpeedTest,
            onStartPing = viewModel::startPingTest,
            onDismiss = { showSpeedDialog = false },
        )
    }

    previewImage?.let { imageMsg ->
        ImageViewerDialog(
            message = imageMsg,
            file = viewModel.resolveImageFile(imageMsg.imageFileName),
            onDismiss = { previewImage = null },
            onSaveResult = { ok ->
                showLocalSnack(if (ok) "已保存到相册（Pictures/BleApp）" else "保存失败或系统版本不支持")
            },
        )
    }

    chat.call?.let { call ->
        if (!callMinimized) {
            VoiceCallDialog(
                peer = chat.peer,
                call = call,
                onAccept = ::acceptCallWithPermission,
                onReject = {
                    if (call.phase == CallPhase.INCOMING) viewModel.rejectCall() else viewModel.endCall()
                },
                onEnd = viewModel::endCall,
                onToggleMute = { viewModel.setCallMuted(!call.muted) },
                onToggleSpeaker = { viewModel.setCallSpeaker(!call.speakerOn) },
                onMinimize = { onCallMinimizeChange(true) },
                onBack = { showCallBackConfirm = true },
            )
        }
    }

    val pendingBackCall = chat.call
    if (showCallBackConfirm && pendingBackCall != null) {
        val isIncoming = pendingBackCall.phase == CallPhase.INCOMING
        AlertDialog(
            onDismissRequest = { showCallBackConfirm = false },
            title = { Text(if (isIncoming) "拒绝当前来电？" else "结束当前通话？") },
            text = {
                Text(
                    if (isIncoming) "确定要拒绝 ${chat.peer.nickname} 的语音通话邀请吗？"
                    else "当前正在与 ${chat.peer.nickname} 语音通话，确定要挂断电话并返回发现页吗？",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showCallBackConfirm = false
                        if (isIncoming) viewModel.rejectCall() else viewModel.leaveChat()
                    },
                ) {
                    Text(
                        if (isIncoming) "拒绝来电" else "挂断并返回",
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showCallBackConfirm = false }) {
                    Text("取消")
                }
            },
        )
    }
}

@Composable
internal fun VoiceCallDialog(
    peer: Profile,
    call: CallState,
    onAccept: () -> Unit,
    onReject: () -> Unit,
    onEnd: () -> Unit,
    onToggleMute: () -> Unit,
    onToggleSpeaker: () -> Unit,
    onMinimize: () -> Unit = {},
    onBack: () -> Unit = {},
) {
    Dialog(
        onDismissRequest = {
            if (call.phase == CallPhase.INCOMING) onBack() else onMinimize()
        },
        properties = DialogProperties(
            dismissOnBackPress = true,
            dismissOnClickOutside = false,
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        var nowMs by remember { mutableStateOf(System.currentTimeMillis()) }
        LaunchedEffect(call.phase, call.connectedAt) {
            while (isActive && call.phase == CallPhase.ACTIVE) {
                nowMs = System.currentTimeMillis()
                delay(500)
            }
        }

        val statusText = when (call.phase) {
            CallPhase.OUTGOING -> "正在等待对方接听…"
            CallPhase.INCOMING -> "邀请你进行语音通话"
            CallPhase.ACTIVE -> {
                val seconds = (((call.connectedAt ?: nowMs).let { nowMs - it }) / 1000).coerceAtLeast(0)
                "%02d:%02d".format(seconds / 60, seconds % 60)
            }
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(Color(0xFF0B1B33), Color(0xFF163A5F), Color(0xFF0A1324)),
                    ),
                )
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 28.dp, vertical = 32.dp),
        ) {
            if (call.phase != CallPhase.INCOMING) {
                IconButton(
                    onClick = onMinimize,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .background(Color.White.copy(alpha = 0.12f), CircleShape),
                ) {
                    Icon(
                        AppIcons.Minimize,
                        contentDescription = "最小化",
                        tint = Color.White,
                        modifier = Modifier.size(26.dp),
                    )
                }
            }
            Column(
                modifier = Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Spacer(Modifier.height(20.dp))
                Text(
                    "语音通话",
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White.copy(alpha = 0.85f),
                    fontWeight = FontWeight.Medium,
                )
                Spacer(Modifier.height(10.dp))
                Surface(
                    shape = RoundedCornerShape(50),
                    color = Color.White.copy(alpha = 0.1f),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(Color(0xFF4ADE80)),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "蓝牙直连",
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White.copy(alpha = 0.85f),
                        )
                    }
                }

                Spacer(Modifier.height(72.dp))
                Box(contentAlignment = Alignment.Center) {
                    Box(
                        modifier = Modifier
                            .size(176.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.05f)),
                    )
                    Box(
                        modifier = Modifier
                            .size(142.dp)
                            .clip(CircleShape)
                            .border(1.5.dp, Color(0xFF60A5FA).copy(alpha = 0.5f), CircleShape),
                    )
                    Avatar(peer.avatarId, 116.dp)
                }
                Spacer(Modifier.height(28.dp))
                Text(
                    peer.nickname,
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(16.dp))
                Text(
                    statusText,
                    style = if (call.phase == CallPhase.ACTIVE) {
                        MaterialTheme.typography.headlineSmall
                    } else {
                        MaterialTheme.typography.titleMedium
                    },
                    fontWeight = if (call.phase == CallPhase.ACTIVE) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (call.phase == CallPhase.ACTIVE) Color(0xFF93C5FD) else Color.White.copy(alpha = 0.85f),
                )
            }

            Column(
                modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (call.phase == CallPhase.ACTIVE && (call.muted || !call.speakerOn)) {
                    Text(
                        buildString {
                            if (call.muted) append("麦克风已静音")
                            if (call.muted && !call.speakerOn) append(" · ")
                            if (!call.speakerOn) append(if (call.bluetoothHeadsetOn) "蓝牙耳机模式" else "听筒模式")
                        },
                        style = MaterialTheme.typography.labelLarge,
                        color = Color(0xFFFBBF24),
                    )
                    Spacer(Modifier.height(16.dp))
                }
                when (call.phase) {
                    CallPhase.INCOMING -> {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.Top,
                        ) {
                            CallActionButton(
                                icon = AppIcons.PhoneOff,
                                label = "拒绝",
                                background = Color(0xFFEF4444),
                                onClick = onReject,
                            )
                            CallActionButton(
                                icon = AppIcons.Phone,
                                label = "接听",
                                background = Color(0xFF22C55E),
                                onClick = onAccept,
                            )
                        }
                    }
                    CallPhase.OUTGOING -> {
                        CallActionButton(
                            icon = AppIcons.PhoneOff,
                            label = "取消",
                            background = Color(0xFFEF4444),
                            onClick = onEnd,
                            modifier = Modifier.align(Alignment.CenterHorizontally),
                        )
                    }
                    CallPhase.ACTIVE -> {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.Top,
                        ) {
                            CallActionButton(
                                icon = if (call.muted) AppIcons.MicOff else AppIcons.Mic,
                                label = if (call.muted) "已静音" else "静音",
                                background = if (call.muted) Color(0xFFF59E0B) else Color.White.copy(alpha = 0.16f),
                                onClick = onToggleMute,
                            )
                            CallActionButton(
                                icon = AppIcons.PhoneOff,
                                label = "挂断",
                                background = Color(0xFFEF4444),
                                onClick = onEnd,
                            )
                            CallActionButton(
                                icon = AppIcons.Speaker,
                                label = if (call.speakerOn) "免提开" else "免提关",
                                background = if (call.speakerOn) Color(0xFF3B82F6) else Color.White.copy(alpha = 0.16f),
                                onClick = onToggleSpeaker,
                            )
                        }
                    }
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

@Composable
private fun CallActionButton(
    icon: ImageVector,
    label: String,
    background: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .size(70.dp)
                .clip(CircleShape)
                .background(background)
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = label, tint = Color.White, modifier = Modifier.size(32.dp))
        }
        Spacer(Modifier.height(10.dp))
        Text(label, style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.9f))
    }
}

@Composable
private fun VoiceRecordingCard(elapsedMs: Long, cancelArmed: Boolean, modifier: Modifier = Modifier) {
    val progress = (elapsedMs.toFloat() / BleConstants.VOICE_MAX_DURATION_MS.toFloat()).coerceIn(0f, 1f)
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(24.dp),
        color = if (cancelArmed) Color(0xE67F1D1D) else Color(0xE61F2937),
        shadowElevation = 12.dp,
    ) {
        Column(
            modifier = Modifier.width(224.dp).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(
                imageVector = if (cancelArmed) AppIcons.Close else AppIcons.Mic,
                contentDescription = null,
                tint = if (cancelArmed) Color(0xFFFECACA) else Color.White,
                modifier = Modifier.size(38.dp),
            )
            Spacer(Modifier.height(10.dp))
            Text(
                "${elapsedMs / 1000}″ / ${BleConstants.VOICE_MAX_DURATION_MS / 1000}″",
                color = Color.White,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.height(12.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(Color(0x33FFFFFF)),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(progress)
                        .height(4.dp)
                        .background(if (cancelArmed) Color(0xFFF87171) else Color(0xFF34D399)),
                )
            }
            Spacer(Modifier.height(12.dp))
            Text(
                if (cancelArmed) "松开手指取消发送" else "正在录音 · 上滑可取消",
                color = Color(0xFFE5E7EB),
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Composable
private fun ChatBottomBar(
    link: LinkState,
    availability: BleAvailability,
    input: String,
    onInputChange: (String) -> Unit,
    onSend: () -> Unit,
    onLeave: () -> Unit,
    voiceMode: Boolean,
    recording: Boolean,
    cancelArmed: Boolean,
    onToggleVoiceMode: () -> Unit,
    onStartRecording: () -> Unit,
    onFinishRecording: (Boolean) -> Unit,
    onCancelArmedChange: (Boolean) -> Unit,
    onPickImage: () -> Unit = {},
) {
    val currentStart by rememberUpdatedState(onStartRecording)
    val currentFinish by rememberUpdatedState(onFinishRecording)
    val currentCancelChange by rememberUpdatedState(onCancelArmedChange)
    val cancelThresholdPx = with(LocalDensity.current) { 72.dp.toPx() }

    Surface(
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 3.dp,
    ) {
        if (link == LinkState.CONNECTED) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars))
                    .padding(horizontal = 10.dp, vertical = 10.dp),
                verticalAlignment = if (voiceMode) Alignment.CenterVertically else Alignment.Bottom,
            ) {
                IconButton(
                    onClick = onToggleVoiceMode,
                    enabled = !recording,
                    modifier = Modifier.size(44.dp),
                ) {
                    Icon(
                        imageVector = if (voiceMode) AppIcons.Keyboard else AppIcons.Mic,
                        contentDescription = if (voiceMode) "切换键盘输入" else "切换语音输入",
                        tint = if (voiceMode) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.width(6.dp))
                if (!voiceMode) {
                    IconButton(
                        onClick = onPickImage,
                        modifier = Modifier.size(44.dp),
                    ) {
                        Icon(
                            imageVector = AppIcons.Image,
                            contentDescription = "发送图片",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.width(2.dp))
                }
                if (voiceMode) {
                    val buttonColor = when {
                        recording && cancelArmed -> MaterialTheme.colorScheme.error
                        recording -> MaterialTheme.colorScheme.primary
                        else -> MaterialTheme.colorScheme.secondaryContainer
                    }
                    val labelColor = when {
                        recording -> MaterialTheme.colorScheme.onPrimary
                        else -> MaterialTheme.colorScheme.onSecondaryContainer
                    }
                    val label = when {
                        recording && cancelArmed -> "松开取消"
                        recording -> "松开 发送"
                        else -> "按住 说话"
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .clip(RoundedCornerShape(24.dp))
                            .background(buttonColor)
                            .semantics {
                                contentDescription = "按住说话按钮"
                                role = Role.Button
                            }
                            .pointerInput(Unit) {
                                awaitEachGesture {
                                    val down = awaitFirstDown()
                                    down.consume()
                                    var completed = false
                                    var slideCancel = false
                                    currentStart()
                                    try {
                                        while (true) {
                                            val event = awaitPointerEvent()
                                            val change = event.changes.firstOrNull { it.id == down.id }
                                            if (change == null) break
                                            if (change.changedToUp()) {
                                                change.consume()
                                                completed = true
                                                break
                                            }
                                            if (!change.pressed) break
                                            change.consume()
                                            slideCancel = (change.position.y - down.position.y) < -cancelThresholdPx
                                            currentCancelChange(slideCancel)
                                        }
                                    } finally {
                                        currentFinish(if (completed) slideCancel else true)
                                    }
                                }
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            label,
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = labelColor,
                        )
                    }
                } else {
                    OutlinedTextField(
                        value = input,
                        onValueChange = onInputChange,
                        modifier = Modifier.weight(1f),
                        placeholder = { Text("输入消息…") },
                        maxLines = 4,
                        shape = RoundedCornerShape(22.dp),
                        textStyle = MaterialTheme.typography.bodyLarge,
                    )
                    Spacer(Modifier.width(8.dp))
                    FilledIconButton(
                        onClick = onSend,
                        enabled = input.isNotBlank(),
                        modifier = Modifier.size(48.dp),
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "发送")
                    }
                }
            }
        } else {
            val hint = when (link) {
                LinkState.WAITING -> if (availability == BleAvailability.READY) {
                    "正在等对方上线，连接恢复后可继续发送"
                } else {
                    "连接已断开，无法继续发送"
                }
                LinkState.CONNECTING, LinkState.HANDSHAKING -> "正在重新连接…"
                else -> "连接已断开，无法继续发送"
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.navigationBars)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    hint,
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.width(8.dp))
                Button(onClick = onLeave, shape = RoundedCornerShape(12.dp)) {
                    Text("返回发现")
                }
            }
        }
    }
}

@Composable
private fun MessageBubble(
    message: ChatMessage,
    canResend: Boolean,
    isPlaying: Boolean = false,
    canCall: Boolean = false,
    onCallClick: () -> Unit = {},
    onPlayVoice: () -> Unit = {},
    onResend: () -> Unit = {},
    imageFile: File? = null,
    onImageClick: () -> Unit = {},
) {
    val outgoing = message.direction == MessageDirection.OUTGOING
    val isCall = message.kind == MessageKind.CALL
    val isImage = message.kind == MessageKind.IMAGE
    val callOutcome = message.callOutcome ?: CallOutcome.COMPLETED
    val callAlert = isCall && CallRecords.isAlert(callOutcome)
    val bubbleColor = if (isCall || isImage) {
        MaterialTheme.colorScheme.surface
    } else if (outgoing) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.surface
    }
    val textColor = if (isCall || !outgoing) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onPrimary
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = if (outgoing) Alignment.End else Alignment.Start,
    ) {
        Surface(
            color = bubbleColor,
            shape = RoundedCornerShape(
                topStart = 18.dp,
                topEnd = 18.dp,
                bottomStart = if (outgoing) 18.dp else 4.dp,
                bottomEnd = if (outgoing) 4.dp else 18.dp,
            ),
            border = if (outgoing && !isCall && !isImage) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.3f)),
            tonalElevation = if (outgoing && !isCall && !isImage) 0.dp else 1.dp,
        ) {
            if (isImage) {
                val boxW = 196.dp
                val ratio = if (message.imageWidth > 0 && message.imageHeight > 0) {
                    message.imageHeight.toFloat() / message.imageWidth.toFloat()
                } else 0.75f
                val boxH = (196f * ratio).coerceIn(108f, 244f).dp
                var thumb by remember(message.localId, message.imageFileName, imageFile?.length()) { mutableStateOf<ImageBitmap?>(null) }
                var thumbFailed by remember(message.localId, message.imageFileName) { mutableStateOf(false) }
                LaunchedEffect(message.localId, message.imageFileName) {
                    val bitmap = withContext(Dispatchers.Default) {
                        imageFile?.let { ImageTools.decodeSampled(it, 640)?.asImageBitmap() }
                    }
                    thumb = bitmap
                    thumbFailed = bitmap == null
                }
                Box(
                    modifier = Modifier
                        .width(boxW)
                        .height(boxH)
                        .clickable(enabled = message.status != MessageStatus.SENDING, role = Role.Image, onClick = onImageClick)
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                    contentAlignment = Alignment.Center,
                ) {
                    val currentThumb = thumb
                    if (currentThumb != null) {
                        Image(
                            bitmap = currentThumb,
                            contentDescription = "图片消息，点击查看大图",
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop,
                        )
                    } else {
                        Text(
                            text = if (thumbFailed) "图片不可用" else "图片加载中…",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (message.status == MessageStatus.SENDING) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color.Black.copy(alpha = 0.45f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(32.dp),
                                    strokeWidth = 2.5.dp,
                                    color = Color.White,
                                )
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = "发送中 ${message.progress ?: 0}%",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = Color.White,
                                )
                            }
                        }
                    }
                }
            } else if (isCall) {
                val accent = if (callAlert) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                val subtitle = message.text.ifBlank {
                    if (canCall) "点击回拨" else if (callOutcome == CallOutcome.COMPLETED) "语音通话" else ""
                }
                Row(
                    modifier = Modifier
                        .widthIn(min = 168.dp, max = 256.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .then(if (canCall) Modifier.clickable(role = Role.Button, onClick = onCallClick) else Modifier)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(accent.copy(alpha = 0.12f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = AppIcons.Phone,
                            contentDescription = "语音通话记录",
                            tint = accent,
                            modifier = Modifier.size(19.dp),
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text(
                            text = CallRecords.label(callOutcome, message.callDurationMs),
                            color = if (callAlert) MaterialTheme.colorScheme.error else textColor,
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Medium,
                        )
                        if (subtitle.isNotEmpty()) {
                            Text(
                                text = subtitle,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                style = MaterialTheme.typography.labelSmall,
                            )
                        }
                    }
                }
            } else if (message.kind == MessageKind.VOICE) {
                val durationSec = ((message.voiceDurationMs + 999) / 1000).coerceAtLeast(1)
                val bubbleWidth = (104 + durationSec * 10).coerceIn(112, 210).dp
                Row(
                    modifier = Modifier
                        .width(bubbleWidth)
                        .clip(RoundedCornerShape(18.dp))
                        .clickable(role = Role.Button, onClick = onPlayVoice)
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = if (isPlaying) AppIcons.Pause else AppIcons.Speaker,
                        contentDescription = if (isPlaying) "暂停语音" else "播放语音",
                        tint = textColor,
                        modifier = Modifier.size(22.dp),
                    )
                    Spacer(Modifier.width(10.dp))
                    Row(
                        modifier = Modifier.weight(1f),
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val bars = listOf(8, 15, 19, 12, 17, 9)
                        bars.forEachIndexed { index, barHeight ->
                            val barAlpha = if (isPlaying && index % 2 == 0) 1f else 0.82f
                            Box(
                                modifier = Modifier
                                    .width(2.5.dp)
                                    .height(barHeight.dp)
                                    .clip(RoundedCornerShape(1.5.dp))
                                    .background(textColor.copy(alpha = barAlpha)),
                            )
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "$durationSec″",
                        color = textColor,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Medium,
                    )
                }
            } else {
                Text(
                    text = message.text,
                    modifier = Modifier
                        .widthIn(max = 280.dp)
                        .padding(horizontal = 14.dp, vertical = 9.dp),
                    color = textColor,
                    style = MaterialTheme.typography.bodyLarge,
                )
            }
        }
        Spacer(Modifier.height(3.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                formatTime(message.timestamp),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (outgoing && !isCall) {
                Spacer(Modifier.width(6.dp))
                when (message.status) {
                    MessageStatus.SENDING -> Text(
                        if ((message.kind == MessageKind.VOICE || message.kind == MessageKind.IMAGE) && message.progress != null) {
                            "发送中 ${message.progress}%"
                        } else {
                            "发送中…"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    MessageStatus.DELIVERED -> Text(
                        "已送达",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color(0xFF16A34A),
                    )
                    MessageStatus.FAILED -> Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "发送失败",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                        Spacer(Modifier.width(6.dp))
                        if (canResend) {
                            Text(
                                "重新发送",
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable(role = Role.Button, onClick = onResend)
                                    .padding(horizontal = 4.dp, vertical = 2.dp),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.SemiBold,
                            )
                        } else {
                            Text(
                                "连接后可重发",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SpeedTestDialog(
    chat: ChatState,
    onStartSpeedTest: () -> Unit,
    onStartPing: () -> Unit,
    onDismiss: () -> Unit,
) {
    var txSamples by remember { mutableStateOf(listOf<Float>()) }
    var rxSamples by remember { mutableStateOf(listOf<Float>()) }
    val latestTx by rememberUpdatedState(chat.txBps)
    val latestRx by rememberUpdatedState(chat.rxBps)
    var nowMs by remember { mutableStateOf(System.currentTimeMillis()) }

    LaunchedEffect(Unit) {
        while (true) {
            txSamples = (txSamples + latestTx.toFloat()).takeLast(48)
            rxSamples = (rxSamples + latestRx.toFloat()).takeLast(48)
            nowMs = System.currentTimeMillis()
            kotlinx.coroutines.delay(500)
        }
    }

    val st = chat.speedTest
    val running = st?.status == SpeedTestStatus.RUNNING
    val canRun = chat.link == LinkState.CONNECTED && !running

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier.fillMaxSize().padding(horizontal = 18.dp, vertical = 24.dp),
            contentAlignment = Alignment.Center,
        ) {
            Surface(
                modifier = Modifier.fillMaxWidth().widthIn(max = 440.dp).heightIn(max = 720.dp),
                shape = RoundedCornerShape(28.dp),
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 3.dp,
            ) {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()).padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier.size(42.dp).clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primaryContainer),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(AppIcons.Speed, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(24.dp))
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text("传输测速", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                            Text("基于真实 BLE 加密链路实测", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        IconButton(onClick = onDismiss) {
                            Icon(Icons.Default.Close, contentDescription = "关闭")
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant).padding(vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                    ) {
                        SpeedMetaItem(label = "协商 MTU", value = "${chat.mtu} B")
                        SpeedMetaItem(label = "单包切片", value = "${(chat.mtu - 3).coerceIn(20, 494)} B")
                        SpeedMetaItem(label = "信号强度", value = chat.signalRssi?.let { "$it dBm" } ?: "—")
                    }

                    Box(
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp))
                            .background(Brush.linearGradient(listOf(Color(0xFF172554), Color(0xFF1D4ED8), Color(0xFF0F766E))))
                            .padding(18.dp),
                    ) {
                        Column {
                            Text("实时链路速率", color = Color(0xFFBFDBFE), style = MaterialTheme.typography.labelMedium)
                            Spacer(Modifier.height(10.dp))
                            Row(modifier = Modifier.fillMaxWidth()) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("↑ 发送", color = Color(0xFF5EEAD4), style = MaterialTheme.typography.labelMedium)
                                    Text(
                                        SpeedMetrics.formatByteRate(chat.txBps),
                                        color = Color.White,
                                        style = MaterialTheme.typography.headlineSmall,
                                        fontWeight = FontWeight.Bold,
                                    )
                                    Text(SpeedMetrics.formatBitsRate(chat.txBps), color = Color(0xFFCBD5E1), style = MaterialTheme.typography.labelSmall)
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("↓ 接收", color = Color(0xFF93C5FD), style = MaterialTheme.typography.labelMedium)
                                    Text(
                                        SpeedMetrics.formatByteRate(chat.rxBps),
                                        color = Color.White,
                                        style = MaterialTheme.typography.headlineSmall,
                                        fontWeight = FontWeight.Bold,
                                    )
                                    Text(SpeedMetrics.formatBitsRate(chat.rxBps), color = Color(0xFFCBD5E1), style = MaterialTheme.typography.labelSmall)
                                }
                            }
                            Spacer(Modifier.height(12.dp))
                            val txColor = Color(0xFF5EEAD4)
                            val rxColor = Color(0xFF93C5FD)
                            val maxVal = maxOf(txSamples.maxOrNull() ?: 0f, rxSamples.maxOrNull() ?: 0f, 10_000f)
                            Canvas(modifier = Modifier.fillMaxWidth().height(48.dp)) {
                                val w = size.width
                                val h = size.height
                                drawLine(Color.White.copy(alpha = 0.15f), Offset(0f, h - 1f), Offset(w, h - 1f), strokeWidth = 1.5f)
                                fun drawSeries(list: List<Float>, color: Color) {
                                    if (list.size < 2) return
                                    val stepX = w / 47f
                                    val offsetX = (48 - list.size) * stepX
                                    for (i in 1 until list.size) {
                                        drawLine(
                                            color = color,
                                            start = Offset(offsetX + (i - 1) * stepX, h - (list[i - 1] / maxVal) * (h - 4f) - 2f),
                                            end = Offset(offsetX + i * stepX, h - (list[i] / maxVal) * (h - 4f) - 2f),
                                            strokeWidth = 4f,
                                        )
                                    }
                                }
                                drawSeries(txSamples, txColor)
                                drawSeries(rxSamples, rxColor)
                            }
                        }
                    }

                    Column(
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp))
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(18.dp))
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("吞吐量测速", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                            Text("双向各 4 秒", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Button(onClick = onStartSpeedTest, enabled = canRun, modifier = Modifier.fillMaxWidth()) {
                            Text(if (running) "双向测速进行中…" else "开始传输测速")
                        }
                        st?.takeIf { it.status == SpeedTestStatus.RUNNING }?.let { runState ->
                            val progress = ((nowMs - runState.startedAtMs).toFloat() / runState.durationMs).coerceIn(0f, 1f)
                            LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                            Text(
                                text = runState.phaseText.ifBlank { "双向测速准备中…" },
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Text(
                                "请保持两台手机靠近，测速约 10 秒完成",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        st?.summary?.let { s ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("双向测速结果", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                                Text(
                                    if (st.initiator) "本机发起" else "对方发起",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                            SpeedDirectionCard(
                                title = "↑ 上传 · 本机 → 对方",
                                bps = s.upBps,
                                delivery = s.upDelivery,
                                bytes = s.upBytes,
                                containerColor = MaterialTheme.colorScheme.primaryContainer,
                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                            SpeedDirectionCard(
                                title = "↓ 下载 · 对方 → 本机",
                                bps = s.downBps,
                                delivery = s.downDelivery,
                                bytes = s.downBytes,
                                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                            )
                            Text(
                                "均为接收端实收有效吞吐，最接近真实可用网速；上下行通道不同，速率有差异属正常现象。",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        st?.error?.let { err ->
                            Text(err, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                        }
                    }

                    Column(
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp))
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(18.dp))
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("延迟测试 (Ping)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                Text("5 次往返小包测时延与丢包", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            TextButton(onClick = onStartPing, enabled = chat.link == LinkState.CONNECTED && !chat.pingRunning) {
                                Text(if (chat.pingRunning) "测试中…" else "开始测试")
                            }
                        }
                        chat.pingStats?.let { p ->
                            if (p.received > 0) {
                                Row(verticalAlignment = Alignment.Bottom) {
                                    Text(
                                        "${p.avgMs} ms",
                                        style = MaterialTheme.typography.headlineSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                    Spacer(Modifier.width(10.dp))
                                    Text(
                                        "最低 ${p.minMs} · 最高 ${p.maxMs} ms · 丢包 ${p.lossPercent}%",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(bottom = 4.dp),
                                    )
                                }
                            } else {
                                Text("全部超时（丢包 100%）", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                            }
                        }
                    }

                    Text(
                        "提示：双向测速共约 10 秒，期间会占用蓝牙带宽；单位按 1 KB/s = 8 kbps 换算。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun SpeedDirectionCard(
    title: String,
    bps: Long,
    delivery: Int,
    bytes: Long,
    containerColor: Color,
    contentColor: Color,
) {
    Column(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
            .background(containerColor).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(title, style = MaterialTheme.typography.labelLarge, color = contentColor, fontWeight = FontWeight.SemiBold)
        Row(verticalAlignment = Alignment.Bottom, modifier = Modifier.fillMaxWidth()) {
            Text(
                SpeedMetrics.formatByteRate(bps),
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = contentColor,
            )
            Spacer(Modifier.width(8.dp))
            Text(
                SpeedMetrics.formatBitsRate(bps),
                style = MaterialTheme.typography.labelMedium,
                color = contentColor.copy(alpha = 0.8f),
                modifier = Modifier.padding(bottom = 5.dp),
            )
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(
                "送达率 $delivery%",
                style = MaterialTheme.typography.labelMedium,
                color = if (delivery >= 99) contentColor else MaterialTheme.colorScheme.error,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                "实收 ${SpeedMetrics.formatBytes(bytes)}",
                style = MaterialTheme.typography.labelMedium,
                color = contentColor.copy(alpha = 0.85f),
            )
        }
    }
}

@Composable
private fun SpeedMetaItem(label: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun ImageViewerDialog(
    message: ChatMessage,
    file: File?,
    onDismiss: () -> Unit,
    onSaveResult: (Boolean) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var fullImage by remember(message.imageFileName) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(message.imageFileName) {
        fullImage = withContext(Dispatchers.Default) {
            file?.let { ImageTools.decodeSampled(it, 1920)?.asImageBitmap() }
        }
    }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            dismissOnBackPress = true,
            dismissOnClickOutside = true,
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black),
            contentAlignment = Alignment.Center,
        ) {
            val bitmap = fullImage
            if (bitmap != null) {
                Image(
                    bitmap = bitmap,
                    contentDescription = "大图预览",
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Fit,
                )
            } else {
                Text("图片加载中…", color = Color.White.copy(alpha = 0.8f), style = MaterialTheme.typography.bodyMedium)
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter)
                    .background(Color.Black.copy(alpha = 0.42f))
                    .statusBarsPadding()
                    .padding(horizontal = 6.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, contentDescription = "关闭大图", tint = Color.White)
                }
                Text(
                    text = formatTime(message.timestamp),
                    color = Color.White.copy(alpha = 0.85f),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(Modifier.weight(1f))
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && file != null) {
                    TextButton(
                        onClick = {
                            scope.launch {
                                val ok = withContext(Dispatchers.IO) { ImageTools.saveToGallery(context, file) }
                                onSaveResult(ok)
                            }
                        },
                    ) {
                        Text("保存到相册", color = Color.White, fontWeight = FontWeight.Medium)
                    }
                }
            }
        }
    }
}

private fun formatTime(timestamp: Long): String =
    SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(timestamp))

private object AppIcons {
    val Mic: ImageVector by lazy {
        vectorFromPath(
            "AppIcons.Mic",
            "M12,14c1.66,0,3,-1.34,3,-3V5c0,-1.66,-1.34,-3,-3,-3S9,3.34,9,5v6C9,12.66,10.34,14,12,14z " +
                "M17.91,11c-0.49,0-0.9,0.36-0.98,0.85C16.52,14.2,14.47,16,12,16s-4.52-1.8-4.93-4.15c-0.08-0.49-0.49-0.85-0.98-0.85" +
                "c-0.61,0-1.09,0.54-1,1.14c0.49,3,2.89,5.35,5.91,5.78V20c0,0.55,0.45,1,1,1s1-0.45,1-1v-2.08c3.02-0.43,5.42-2.78,5.91-5.78" +
                "C18.91,11.54,18.42,11,17.91,11z",
        )
    }

    val Speed: ImageVector by lazy {
        vectorFromPath(
            "AppIcons.Speed",
            "M12,4C6.48,4 2,8.48 2,14h2c0,-4.42 3.58,-8 8,-8s8,3.58 8,8h2c0,-5.52 -4.48,-10 -10,-10z " +
                "M13.2,10.4l-6.1,7.7l7.9,-5.6z M10.9,11.5h2.2v2.2h-2.2z M3,19h18v2H3z",
        )
    }

    val Image: ImageVector by lazy {
        vectorFromPath(
            "AppIcons.Image",
            "M21,19V5c0,-1.1 -0.9,-2 -2,-2H5C3.9,3 3,3.9 3,5v14c0,1.1 0.9,2 2,2h14c1.1,0 2,-0.9 2,-2z " +
                "M8.5,13.5l2.5,3.01L14.5,12l4.5,6H5l3.5,-4.5z",
        )
    }

    val Keyboard: ImageVector by lazy {
        vectorFromPath(
            "AppIcons.Keyboard",
            "M20,5H4c-1.1,0-1.99,0.9-1.99,2L2,17c0,1.1,0.9,2,2,2h16c1.1,0,2-0.9,2-2V7c0-1.1-0.9-2-2-2z " +
                "M11,8h2v2h-2V8z M11,11h2v2h-2v-2z M8,8h2v2H8V8z M8,11h2v2H8v-2z M7,13H5v-2h2v2z M7,10H5V8h2v2z " +
                "M16,17H8v-2h8v2z M16,13h-2v-2h2v2z M16,10h-2V8h2v2z M19,13h-2v-2h2v2z M19,10h-2V8h2v2z",
        )
    }

    val Speaker: ImageVector by lazy {
        vectorFromPath(
            "AppIcons.Speaker",
            "M3,9v6h4l5,5V4L7,9H3z M16.5,12c0-1.77-1.02-3.29-2.5-4.03v8.05c1.48-0.73,2.5-2.25,2.5-4.02z " +
                "M14,3.23v2.06c2.89,0.86,5,3.54,5,6.71s-2.11,5.85-5,6.71v2.06c4.01-0.91,7-4.49,7-8.77s-2.99-7.86-7-8.77z",
        )
    }

    val Pause: ImageVector by lazy {
        vectorFromPath("AppIcons.Pause", "M6,5h4v14H6V5z M14,5h4v14h-4V5z")
    }

    val Minimize: ImageVector by lazy {
        vectorFromPath("AppIcons.Minimize", "M7.41,7.84L12,12.42l4.59,-4.58L18,9.25l-6,6 -6,-6z")
    }

    val Close: ImageVector by lazy {
        vectorFromPath(
            "AppIcons.Close",
            "M19,6.41L17.59,5L12,10.59L6.41,5L5,6.41L10.59,12L5,17.59L6.41,19L12,13.41L17.59,19L19,17.59L13.41,12z",
        )
    }

    val Phone: ImageVector by lazy {
        vectorFromPath(
            "AppIcons.Phone",
            "M6.62,10.79c1.44,2.83,3.76,5.14,6.59,6.59l2.2-2.2c0.27-0.27,0.67-0.36,1.02-0.24" +
                "c1.12,0.37,2.33,0.57,3.57,0.57c0.55,0,1,0.45,1,1V20c0,0.55-0.45,1-1,1c-9.39,0-17-7.61-17-17c0-0.55,0.45-1,1-1h3.5" +
                "c0.55,0,1,0.45,1,1c0,1.25,0.2,2.45,0.57,3.57c0.11,0.35,0.03,0.74-0.25,1.02l-2.2,2.2z",
        )
    }

    val PhoneOff: ImageVector by lazy {
        vectorFromPath(
            "AppIcons.PhoneOff",
            "M12,9c-1.6,0-3.15,0.25-4.6,0.72v3.1c0,0.39-0.23,0.74-0.56,0.9c-0.98,0.49-1.87,1.12-2.66,1.85" +
                "c-0.18,0.18-0.43,0.28-0.7,0.28c-0.28,0-0.53-0.11-0.71-0.29L0.29,13.5c-0.39-0.39-0.39-1.03,0-1.42" +
                "C4.48,7.96,10.09,6,12,6s7.52,1.96,11.71,6.08c0.39,0.39,0.39,1.03,0,1.42l-2.48,2.48c-0.18,0.18-0.43,0.29-0.71,0.29" +
                "c-0.27,0-0.52-0.11-0.7-0.28c-0.79-0.74-1.68-1.36-2.66-1.85c-0.33-0.16-0.56-0.51-0.56-0.9v-3.1C15.15,9.25,13.6,9,12,9z",
        )
    }

    val MicOff: ImageVector by lazy {
        vectorFromPath(
            "AppIcons.MicOff",
            "M19,11h-1.7c0,0.74-0.16,1.43-0.43,2.05l1.23,1.23c0.6-0.97,0.9-2.08,0.9-3.28z " +
                "M14.98,11.17c0-0.06,0.02-0.11,0.02-0.17V5c0-1.66-1.34-3-3-3S9,3.34,9,5v0.18l5.98,5.99z " +
                "M4.27,3L3,4.27l6.01,6.01V11c0,1.66,1.33,3,2.99,3c0.22,0,0.44-0.03,0.65-0.08l1.66,1.66c-0.71,0.33-1.5,0.52-2.31,0.52" +
                "c-2.76,0-5.3-2.1-5.91-5.13c-0.12-0.59-0.61-1.04-1.2-1.04c-0.71,0-1.23,0.67-1.1,1.36" +
                "c0.65,3.26,3.32,5.77,6.67,6.18V20c0,0.55,0.45,1,1,1s1-0.45,1-1v-2.08c1.24-0.17,2.39-0.61,3.37-1.26L19.73,21L21,19.73L4.27,3z",
        )
    }

    private fun vectorFromPath(name: String, path: String): ImageVector =
        ImageVector.Builder(
            name = name,
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).addPath(pathData = addPathNodes(path), fill = SolidColor(Color.Black)).build()
}

@Composable
private fun ChatSignalIndicator(rssi: Int) {
    val active = signalLevel(rssi)
    Row(
        modifier = Modifier.semantics { contentDescription = "信号${signalLevelLabel(active)}" },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(1.5.dp),
        ) {
            for (index in 0 until 3) {
                val barHeight = when (index) {
                    0 -> 4.dp
                    1 -> 6.dp
                    else -> 8.dp
                }
                Box(
                    modifier = Modifier
                        .width(3.dp)
                        .height(barHeight)
                        .clip(RoundedCornerShape(1.dp))
                        .background(
                            if (index < active) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.outline.copy(alpha = 0.5f),
                        ),
                )
            }
        }
    }
}

