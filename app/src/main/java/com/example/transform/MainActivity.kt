package com.example.transform

import android.Manifest
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.example.transform.click.AutoClickAccessibilityService
import com.example.transform.core.PermissionUtils
import com.example.transform.core.Prefs
import com.example.transform.core.RootActivator
import com.example.transform.core.TapTarget
import com.example.transform.overlay.FloatingOverlayService
import kotlin.concurrent.thread

private val LightColors = lightColorScheme(
    primary = Color(0xFF1F6F5C),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFC9EBDD),
    onPrimaryContainer = Color(0xFF0B3B2E),
    secondary = Color(0xFF8A5A1E),
    background = Color(0xFFF6F4EE),
    onBackground = Color(0xFF1B1F1D),
    surface = Color(0xFFFFFBF5),
    onSurface = Color(0xFF1B1F1D),
    surfaceVariant = Color(0xFFE3EEE8),
    onSurfaceVariant = Color(0xFF46534E),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF8AD8BF),
    onPrimary = Color(0xFF07372A),
    primaryContainer = Color(0xFF14503F),
    onPrimaryContainer = Color(0xFFC9EBDD),
    secondary = Color(0xFFE1C28E),
    background = Color(0xFF101714),
    onBackground = Color(0xFFE2E9E4),
    surface = Color(0xFF1A2320),
    onSurface = Color(0xFFE2E9E4),
    surfaceVariant = Color(0xFF33413B),
    onSurfaceVariant = Color(0xFFBFC9C2),
)

@Composable
internal fun TapTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        content = content,
    )
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            TapTheme {
                AutoClickScreen(
                    onOpenOverlaySettings = ::openOverlaySettings,
                    onOpenAccessibilitySettings = ::openAccessibilitySettings,
                )
            }
        }
    }

    private fun openOverlaySettings() {
        try {
            startActivity(
                Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:$packageName"),
                )
            )
        } catch (_: Exception) {
            try {
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION))
            } catch (_: Exception) {
            }
        }
    }

    private fun openAccessibilitySettings() {
        try {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        } catch (_: Exception) {
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AutoClickScreen(
    onOpenOverlaySettings: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var refreshTick by remember { mutableIntStateOf(0) }

    DisposableEffect(lifecycleOwner, context) {
        val prefs = Prefs.prefs(context)
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
            refreshTick++
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                refreshTick++
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            prefs.unregisterOnSharedPreferenceChangeListener(listener)
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val overlayGranted = remember(refreshTick) { PermissionUtils.canDrawOverlays(context) }
    val accessibilityGranted = remember(refreshTick) { PermissionUtils.isAccessibilityEnabled(context) }
    val targets = remember(refreshTick) { Prefs.targets(context) }
    val activeTargetId = remember(refreshTick) { AutoClickAccessibilityService.activeTargetId() }
    val running = activeTargetId != null
    val activeIndex = targets.indexOfFirst { it.id == activeTargetId }
    val floatingActive = remember(refreshTick) {
        Prefs.isFloatingEnabled(context) && FloatingOverlayService.isRunning
    }

    var testCount by rememberSaveable { mutableIntStateOf(0) }
    var rootBusy by remember { mutableStateOf(false) }
    var rootMessage by remember { mutableStateOf<String?>(null) }
    var rootMessageOk by remember { mutableStateOf(false) }
    var paramTargetId by remember { mutableStateOf<String?>(null) }
    var paramCountText by remember { mutableStateOf("1") }
    var paramIntervalText by remember { mutableStateOf("100") }
    var paramLabelText by remember { mutableStateOf("") }

    val notificationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { }

    fun requestNotificationIfNeeded() {
        if (Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    val activateWithRoot: () -> Unit = {
        if (!rootBusy) {
            rootBusy = true
            rootMessage = null
            thread(name = "root-activation") {
                val result = RootActivator.activate(context)
                Handler(Looper.getMainLooper()).post {
                    rootBusy = false
                    rootMessage = result.message
                    rootMessageOk = result.success
                    refreshTick++
                }
            }
        }
    }

    val startFloating: () -> Unit = {
        when {
            !overlayGranted -> {
                Toast.makeText(context, "请先授予「悬浮窗」权限，返回后再点一次", Toast.LENGTH_LONG).show()
                onOpenOverlaySettings()
            }

            !accessibilityGranted -> {
                Toast.makeText(context, "请在无障碍列表中开启「精准点击」，或使用 Root 一键激活", Toast.LENGTH_LONG).show()
                onOpenAccessibilitySettings()
            }

            else -> {
                requestNotificationIfNeeded()
                FloatingOverlayService.show(context)
            }
        }
    }

    val adjustTarget: (String) -> Unit = { targetId ->
        if (!overlayGranted) {
            Toast.makeText(context, "请先授予「悬浮窗」权限，用于显示调整准星", Toast.LENGTH_LONG).show()
            onOpenOverlaySettings()
        } else {
            requestNotificationIfNeeded()
            FloatingOverlayService.editTarget(context, targetId)
        }
    }

    val hideFloating: () -> Unit = {
        FloatingOverlayService.hide(context)
    }

    val addTarget: () -> Unit = {
        Prefs.addTarget(context)
    }

    val deleteTarget: (String) -> Unit = { targetId ->
        if (!Prefs.deleteTarget(context, targetId)) {
            Toast.makeText(context, "至少保留一个点位", Toast.LENGTH_SHORT).show()
        } else {
            AutoClickAccessibilityService.stopIfTargetMissing(Prefs.targets(context).map { it.id }.toSet())
            if (paramTargetId == targetId) paramTargetId = null
        }
    }

    val dark = isSystemInDarkTheme()
    val background = Brush.verticalGradient(
        if (dark) {
            listOf(Color(0xFF0B1411), Color(0xFF19251F))
        } else {
            listOf(Color(0xFFD7ECE2), Color(0xFFFBF4E8))
        }
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(background)
            .systemBarsPadding()
            .imePadding(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(top = 14.dp, bottom = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(modifier = Modifier.widthIn(max = 540.dp).fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = "PRECISION AUTO TAP",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            letterSpacing = 2.2.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "精准点击",
                            style = MaterialTheme.typography.headlineLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onBackground,
                        )
                    }
                    StatusPill(running = running, floating = floatingActive)
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "设置多个点击点位和编号悬浮按钮；长按按钮还能直接可视化微调位置。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.7f),
                    lineHeight = 22.sp,
                )
                Spacer(Modifier.height(22.dp))

                SectionLabel("准备工作")
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.surface,
                    tonalElevation = 1.dp,
                    shadowElevation = 4.dp,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(horizontal = 18.dp, vertical = 16.dp)) {
                        PermissionRow(
                            index = "1",
                            title = "悬浮窗权限",
                            desc = "用来显示编号按钮和调整准星",
                            granted = overlayGranted,
                            actionLabel = if (overlayGranted) "管理" else "去授权",
                            onAction = onOpenOverlaySettings,
                        )
                        HorizontalDivider(
                            modifier = Modifier.padding(vertical = 12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                        )
                        PermissionRow(
                            index = "2",
                            title = "无障碍服务",
                            desc = "用来在设定的点位执行点击",
                            granted = accessibilityGranted,
                            actionLabel = if (accessibilityGranted) "管理" else "去开启",
                            onAction = onOpenAccessibilitySettings,
                        )
                        HorizontalDivider(
                            modifier = Modifier.padding(vertical = 12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = "Root 一键激活",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = "自动开启悬浮窗、无障碍与通知权限，保留其他无障碍服务。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                                    lineHeight = 17.sp,
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            SmallActionButton(
                                label = if (rootBusy) "激活中…" else "一键激活",
                                primary = true,
                                enabled = !rootBusy,
                                onClick = activateWithRoot,
                            )
                        }
                    }
                }
                rootMessage?.let { message ->
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = message,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (rootMessageOk) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                        lineHeight = 17.sp,
                        modifier = Modifier.padding(horizontal = 6.dp),
                    )
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "小米/Redmi 若未直接出现开关：悬浮窗在 应用信息 → 权限管理 → 显示悬浮窗；无障碍在 系统设置 → 更多设置 → 无障碍 → 已下载的应用。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.55f),
                    lineHeight = 17.sp,
                    modifier = Modifier.padding(horizontal = 6.dp),
                )
                Spacer(Modifier.height(16.dp))

                SectionLabel("点击点位 · ${targets.size} 个")
                targets.forEachIndexed { index, target ->
                    TargetCard(
                        index = index,
                        target = target,
                        active = activeTargetId == target.id,
                        canDelete = targets.size > 1,
                        onAdjust = { adjustTarget(target.id) },
                        onSettings = {
                            paramTargetId = target.id
                            paramCountText = target.count.toString()
                            paramIntervalText = target.intervalMs.toString()
                            paramLabelText = target.label
                        },
                        onDelete = { deleteTarget(target.id) },
                    )
                    Spacer(Modifier.height(12.dp))
                }
                OutlinedButton(
                    onClick = addTarget,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                    shape = RoundedCornerShape(15.dp),
                ) {
                    Text("＋ 添加点位", fontWeight = FontWeight.SemiBold)
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "长按屏幕上的编号悬浮按钮，可直接打开该点位的可视化定位界面；拖动按钮可移动位置。同一时间只执行一个点位。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.55f),
                    lineHeight = 17.sp,
                    modifier = Modifier.padding(horizontal = 6.dp),
                )
                Spacer(Modifier.height(16.dp))

                SectionLabel("测试一下")
                Surface(
                    onClick = { testCount++ },
                    shape = RoundedCornerShape(22.dp),
                    color = MaterialTheme.colorScheme.surface,
                    tonalElevation = 1.dp,
                    shadowElevation = 3.dp,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = "点击测试区",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Spacer(Modifier.height(3.dp))
                            Text(
                                text = "把某个点位设在按钮上，再点对应编号的悬浮按钮验证。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                                lineHeight = 17.sp,
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.primaryContainer,
                        ) {
                            Text(
                                text = testCount.toString(),
                                modifier = Modifier.padding(horizontal = 18.dp, vertical = 9.dp),
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                }
                Spacer(Modifier.height(24.dp))

                if (floatingActive) {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.78f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(Modifier.padding(16.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    Modifier
                                        .size(8.dp)
                                        .background(
                                            if (running) Color(0xFFD94848) else MaterialTheme.colorScheme.primary,
                                            CircleShape,
                                        )
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = when {
                                        running && activeIndex >= 0 -> "点位 ${activeIndex + 1} 正在执行点击；再按它的悬浮按钮可中止"
                                        running -> "正在执行点击；再按对应的悬浮按钮可中止"
                                        !accessibilityGranted -> "无障碍服务已关闭，请重新开启后再点悬浮按钮"
                                        targets.size > 1 -> "已显示 ${targets.size} 个悬浮按钮，点编号按钮执行对应点位"
                                        else -> "悬浮按钮已显示：点一下执行该点位的点击"
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            Spacer(Modifier.height(12.dp))
                            OutlinedButton(
                                onClick = hideFloating,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(46.dp),
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.3f)),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onPrimaryContainer),
                            ) {
                                Text("隐藏悬浮按钮")
                            }
                        }
                    }
                } else {
                    Button(
                        onClick = startFloating,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp),
                        shape = RoundedCornerShape(18.dp),
                    ) {
                        Text(
                            text = if (targets.size > 1) "显示 ${targets.size} 个悬浮按钮" else "显示悬浮按钮",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "需完成上方授权；每个点位对应一个编号按钮，可拖动、长按微调位置。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f),
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Spacer(Modifier.height(16.dp))
                Text(
                    text = "仅执行用户手动触发的点击。部分游戏受服务条款或反作弊规则约束，请自行确认并遵守。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.45f),
                    lineHeight = 18.sp,
                )
                Spacer(Modifier.height(16.dp))
                Surface(
                    onClick = {
                        context.startActivity(Intent(context, DeveloperActivity::class.java))
                    },
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f),
                    tonalElevation = 1.dp,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "开发者 · DeepSeek & Kewops",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = "查看 ›",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }

    val dialogTarget = targets.firstOrNull { it.id == paramTargetId }
    if (dialogTarget != null) {
        val dialogIndex = targets.indexOfFirst { it.id == dialogTarget.id }
        val countValue = paramCountText.toIntOrNull()
        val intervalValue = paramIntervalText.toIntOrNull()
        val countValid = countValue != null &&
            countValue in Prefs.MIN_CLICK_COUNT..Prefs.MAX_CLICK_COUNT
        val intervalValid = intervalValue != null &&
            intervalValue in Prefs.MIN_INTERVAL_MS..Prefs.MAX_INTERVAL_MS
        AlertDialog(
            onDismissRequest = { paramTargetId = null },
            shape = RoundedCornerShape(24.dp),
            containerColor = MaterialTheme.colorScheme.surface,
            title = {
                Text(
                    text = "点位 ${dialogIndex + 1} · 点击设置",
                    fontWeight = FontWeight.Bold,
                )
            },
            text = {
                Column {
                    OutlinedTextField(
                        value = paramLabelText,
                        onValueChange = { raw ->
                            paramLabelText = Prefs.limitLabel(raw)
                        },
                        singleLine = true,
                        label = { Text("悬浮窗文本") },
                        placeholder = { Text("留空显示编号 ${dialogIndex + 1}") },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = paramCountText,
                        onValueChange = { raw ->
                            paramCountText = raw.filter { it.isDigit() }.take(4)
                        },
                        singleLine = true,
                        isError = !countValid,
                        label = { Text("点击次数") },
                        suffix = { Text("次") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = paramIntervalText,
                        onValueChange = { raw ->
                            paramIntervalText = raw.filter { it.isDigit() }.take(5)
                        },
                        singleLine = true,
                        isError = !intervalValid,
                        label = { Text("点击间隔") },
                        suffix = { Text("ms") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "悬浮窗文本最多 4 个字符，留空则显示编号。次数为 1 就是单击一次；次数大于 1 时按间隔逐次点击，完成后自动停止。次数 1–9999，间隔 20–60000 ms。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                        lineHeight = 17.sp,
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = countValid && intervalValid,
                    onClick = {
                        if (countValid && intervalValid && countValue != null && intervalValue != null) {
                            Prefs.setTargetParams(
                                context,
                                dialogTarget.id,
                                countValue,
                                intervalValue,
                                paramLabelText,
                            )
                            paramTargetId = null
                        }
                    },
                ) {
                    Text("保存", fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { paramTargetId = null }) {
                    Text("取消")
                }
            },
        )
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f),
        fontWeight = FontWeight.Bold,
        letterSpacing = 0.8.sp,
        modifier = Modifier.padding(start = 6.dp, top = 2.dp, bottom = 8.dp),
    )
}

@Composable
private fun StatusPill(running: Boolean, floating: Boolean) {
    val dark = isSystemInDarkTheme()
    val runningColor = if (dark) Color(0xFFFF8E8E) else Color(0xFFC93F3F)
    val color = when {
        running -> runningColor
        floating -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
    }
    val label = when {
        running -> "执行中"
        floating -> "待命"
        else -> "未启动"
    }
    Surface(
        shape = RoundedCornerShape(50),
        color = color.copy(alpha = if (running) 0.18f else 0.12f),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(7.dp).background(color, CircleShape))
            Spacer(Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = color,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

@Composable
private fun PermissionRow(
    index: String,
    title: String,
    desc: String,
    granted: Boolean,
    actionLabel: String,
    onAction: () -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .background(
                    if (granted) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                    CircleShape,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = if (granted) "✓" else index,
                style = MaterialTheme.typography.labelLarge,
                color = if (granted) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                fontWeight = FontWeight.Bold,
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = if (granted) "已授权" else "未授权",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (granted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary,
                    fontWeight = FontWeight.Bold,
                )
            }
            Spacer(Modifier.height(2.dp))
            Text(
                text = desc,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                lineHeight = 17.sp,
            )
        }
        Spacer(Modifier.width(8.dp))
        SmallActionButton(label = actionLabel, primary = !granted, onClick = onAction)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SmallActionButton(
    label: String,
    primary: Boolean,
    onClick: () -> Unit,
    enabled: Boolean = true,
) {
    val color = when {
        !enabled -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
        primary -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.surfaceVariant
    }
    val contentColor = when {
        !enabled -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
        primary -> MaterialTheme.colorScheme.onPrimary
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(12.dp),
        color = color,
        contentColor = contentColor,
    ) {
        Text(
            text = label,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
private fun TargetCard(
    index: Int,
    target: TapTarget,
    active: Boolean,
    canDelete: Boolean,
    onAdjust: () -> Unit,
    onSettings: () -> Unit,
    onDelete: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
        shadowElevation = 3.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .background(
                            if (active) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primaryContainer,
                            CircleShape,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = (index + 1).toString(),
                        style = MaterialTheme.typography.titleSmall,
                        color = if (active) MaterialTheme.colorScheme.onError else MaterialTheme.colorScheme.onPrimaryContainer,
                        fontWeight = FontWeight.Bold,
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "点位 ${index + 1}",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        if (active) {
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "执行中",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.error,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "X ${target.x}  ·  Y ${target.y}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = "${target.count} 次  ·  间隔 ${target.intervalMs} ms",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                    )
                    if (target.label.isNotBlank()) {
                        Text(
                            text = "悬浮窗文本：${target.label}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
                if (canDelete) {
                    Spacer(Modifier.width(8.dp))
                    SmallActionButton(label = "删除", primary = false, onClick = onDelete)
                }
            }
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = onAdjust,
                    modifier = Modifier
                        .weight(1f)
                        .height(42.dp),
                    shape = RoundedCornerShape(13.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp),
                ) {
                    Text(
                        text = "调整位置",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                FilledTonalButton(
                    onClick = onSettings,
                    modifier = Modifier
                        .weight(1f)
                        .height(42.dp),
                    shape = RoundedCornerShape(13.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp),
                ) {
                    Text(
                        text = "点击设置",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }
}
