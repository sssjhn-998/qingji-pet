package com.qingji.pet

import android.Manifest
import android.app.ActivityManager
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

// Apple iOS System Light Palette
private val IosGroupedBg = Color(0xFFF2F2F7)
private val IosCardBg = Color(0xFFFFFFFF)
private val IosTabBarBg = Color(0xFAFFFFFF)
private val IosSeparator = Color(0xFFE5E5EA)
private val IosBlue = Color(0xFF007AFF)
private val IosBlueSoftBg = Color(0xFFEAF3FF)
private val IosGreen = Color(0xFF34C759)
private val IosGreenBg = Color(0xFFEAF9EE)
private val IosGreenText = Color(0xFF1F8B3C)
private val IosRed = Color(0xFFFF3B30)
private val IosOrangeBg = Color(0xFFFFF8EC)
private val IosOrangeBorder = Color(0xFFFFE0B2)
private val IosOrangeText = Color(0xFFB25000)
private val IosLabelPrimary = Color(0xFF1C1C1E)
private val IosLabelSecondary = Color(0xFF8E8E93)
private val IosSectionHeader = Color(0xFF6E6E73)
private val IosSegmentedBg = Color(0xFFE5E5EA)

private enum class MainTab(val title: String, val navLabel: String, val subtitle: String) {
    HOME("轻记宠物", "桌宠", "红熊猫团团 · 悬浮桌宠"),
    ACTIONS("动作库", "动作", "14 套逐帧循环 · 点击即时同步"),
    AI("AI 与指令", "指令", "离线日程理解 · 大模型接入"),
}

private val VEO_CORE_ACTIONS = PetActionType.entries.toSet()

/**
 * Apple iOS 极简风格主界面：
 * - 底部三导航 Tab Bar（桌宠 / 动作 / 指令）
 * - 顶部大标题栏 + 右上角「设置」入口（收纳权限保活、宠物尺寸、软件内 OTA 升级）
 */
class MainActivity : ComponentActivity() {

    companion object {
        const val EXTRA_SHOW_ACTIONS = "show_actions"
    }

    private lateinit var prefs: PetPrefs
    private lateinit var repository: ActionRepository
    private var selectedTab by mutableStateOf(MainTab.HOME)
    private var showSettingsSheet by mutableStateOf(false)

    private var petSize by mutableIntStateOf(110)
    private var overlayOk by mutableStateOf(false)
    private var notifyOk by mutableStateOf(false)
    private var batteryOk by mutableStateOf(false)
    private var locationOk by mutableStateOf(false)
    private var accessibilityOk by mutableStateOf(false)
    private var petRunning by mutableStateOf(false)
    private var keepAliveEnabled by mutableStateOf(true)
    private var autoEdgeHide by mutableStateOf(true)
    private var restIntervalMin by mutableIntStateOf(45)

    private var aiKind by mutableStateOf(AiBridgeFactory.LOCAL)
    private var llmBaseUrl by mutableStateOf("")
    private var llmModel by mutableStateOf("")
    private var llmApiKey by mutableStateOf("")

    private var checkingUpdate by mutableStateOf(false)
    private var updateStatusText by mutableStateOf("打开软件自动检测更新（支持软件内直接更新）")
    private var availableUpdate by mutableStateOf<UpdateCheckResult.UpdateAvailable?>(null)
    private var downloadingUpdate by mutableStateOf(false)
    private var downloadProgress by mutableFloatStateOf(0f)
    private var downloadStatusText by mutableStateOf("")
    private var downloadedApkFile by mutableStateOf<File?>(null)
    private var pendingInstallApk: File? = null

    private var previewAction by mutableStateOf(PetActionType.IDLE_BREATHE)

    private val notifyPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { refreshStatus() }

    private val locationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        refreshStatus()
        if (granted) {
            Toast.makeText(this, "已开启定位，小熊猫将自动识别所在城市推荐天气", Toast.LENGTH_SHORT).show()
            syncConfigToService()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        prefs = PetPrefs(this)
        repository = ActionRepository(this)
        petSize = prefs.petSizeDp
        keepAliveEnabled = prefs.keepAliveEnabled
        autoEdgeHide = prefs.autoEdgeHide
        restIntervalMin = prefs.restIntervalMinutes
        aiKind = prefs.aiBridgeKind
        llmBaseUrl = prefs.llmBaseUrl
        llmModel = prefs.llmModel
        llmApiKey = prefs.llmApiKey
        if (intent?.getBooleanExtra(EXTRA_SHOW_ACTIONS, false) == true) {
            selectedTab = MainTab.ACTIONS
        }
        refreshStatus()
        applyExcludeFromRecents(keepAliveEnabled)
        checkRemoteUpdate(silent = true)

        setContent {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(IosGroupedBg),
            ) {
                Scaffold(
                    containerColor = IosGroupedBg,
                    topBar = { AppleTopHeader() },
                    bottomBar = { AppleBottomTabBar() },
                ) { innerPadding ->
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 20.dp, vertical = 10.dp),
                    ) {
                        when (selectedTab) {
                            MainTab.HOME -> HomeTabContent()
                            MainTab.ACTIONS -> ActionsTabContent()
                            MainTab.AI -> AiAndCommandsTabContent()
                        }
                        Spacer(Modifier.height(20.dp))
                    }
                }

                // 顶部点击设置图标滑出的 iOS 设置页（全屏分组卡片风格）
                AnimatedVisibility(
                    visible = showSettingsSheet,
                    enter = slideInVertically(initialOffsetY = { it / 2 }) + fadeIn(),
                    exit = slideOutVertically(targetOffsetY = { it / 2 }) + fadeOut(),
                ) {
                    SettingsPageOverlay()
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        refreshStatus()
        applyExcludeFromRecents(keepAliveEnabled)
        pendingInstallApk?.let { apk ->
            if (apk.exists() && packageManager.canRequestPackageInstalls()) {
                pendingInstallApk = null
                AppUpdater.launchApkInstaller(this, apk)
            }
        }
    }

    // =========================================================================
    // 顶部 Apple 导航栏 & 底部三导航 Tab Bar
    // =========================================================================

    @Composable
    private fun AppleTopHeader() {
        val needsAttention = availableUpdate != null || !overlayOk
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(IosGroupedBg)
                .statusBarsPadding()
                .padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = selectedTab.title,
                        fontSize = 28.sp,
                        fontWeight = FontWeight.Bold,
                        color = IosLabelPrimary,
                        letterSpacing = (-0.6).sp,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = selectedTab.subtitle,
                        fontSize = 13.sp,
                        color = IosLabelSecondary,
                    )
                }
                StatusPill(running = petRunning)
                Spacer(Modifier.width(10.dp))
                // 右上角 Apple 圆形设置按钮（带更新/权限小红点提醒）
                Box {
                    Surface(
                        shape = CircleShape,
                        color = IosCardBg,
                        shadowElevation = 1.dp,
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .clickable { showSettingsSheet = true },
                    ) {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                            SettingsGearIcon(color = IosLabelPrimary)
                        }
                    }
                    if (needsAttention) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .size(9.dp)
                                .clip(CircleShape)
                                .background(IosRed)
                                .border(1.5.dp, IosGroupedBg, CircleShape),
                        )
                    }
                }
            }
        }
    }

    @Composable
    private fun AppleBottomTabBar() {
        Surface(
            color = IosTabBarBg,
            shadowElevation = 0.dp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                HorizontalDivider(thickness = 0.5.dp, color = IosSeparator)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceAround,
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    MainTab.entries.forEach { tab ->
                        val active = selectedTab == tab
                        val tint = if (active) IosBlue else IosLabelSecondary
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(12.dp))
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                ) { selectedTab = tab }
                                .padding(vertical = 4.dp),
                        ) {
                            when (tab) {
                                MainTab.HOME -> TabHomeIcon(color = tint, filled = active)
                                MainTab.ACTIONS -> TabActionsIcon(color = tint, filled = active)
                                MainTab.AI -> TabAiIcon(color = tint, filled = active)
                            }
                            Spacer(Modifier.height(3.dp))
                            Text(
                                text = tab.navLabel,
                                fontSize = 11.sp,
                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                                color = tint,
                            )
                        }
                    }
                }
            }
        }
    }

    // =========================================================================
    // Tab 1：桌宠主控台
    // =========================================================================

    @Composable
    private fun HomeTabContent() {
        // 发现新版本时，顶部展示紧凑应用内更新卡片
        availableUpdate?.let { upd ->
            InAppUpdateBanner(upd = upd)
            Spacer(Modifier.height(14.dp))
        }

        // 权限未就绪时的温和引导条（点一下直接进设置页）
        if (!overlayOk) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(IosOrangeBg)
                    .border(0.75.dp, IosOrangeBorder, RoundedCornerShape(14.dp))
                    .clickable { showSettingsSheet = true }
                    .padding(horizontal = 14.dp, vertical = 11.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "还差一步：开启悬浮窗权限",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = IosOrangeText,
                    )
                    Text(
                        text = "点此前往顶部设置页完成权限与 vivo 保活配置",
                        fontSize = 12.sp,
                        color = IosOrangeText.copy(alpha = 0.85f),
                    )
                }
                Text("›", fontSize = 18.sp, color = IosOrangeText)
            }
            Spacer(Modifier.height(14.dp))
        }

        // 1. 苹果极简红熊猫主舞台卡片
        IosCard {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(228.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    Color(0xFFC5DCF2),
                                    Color(0xFFE4EEF8),
                                    Color(0xFFF6F9FC),
                                ),
                            ),
                        ),
                ) {
                    PetAvatar(
                        state = PetUiState(action = previewAction),
                        size = 186.dp,
                    )
                    // 左上角当前动作徽章
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(12.dp)
                            .clip(CircleShape)
                            .background(Color(0xD9FFFFFF))
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                    ) {
                        Text(
                            text = previewAction.label,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = IosLabelPrimary,
                        )
                    }
                    // 右上角帧率标识
                    if (previewAction in VEO_CORE_ACTIONS) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(12.dp)
                                .clip(CircleShape)
                                .background(Color(0xCC1C1C1E))
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                        ) {
                            Text(
                                text = "16fps 实拍",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                                color = Color.White,
                            )
                        }
                    }
                }

                Spacer(Modifier.height(14.dp))

                if (prefs.isHiddenNow) {
                    val until = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(prefs.hiddenUntilMillis))
                    Text(
                        text = "宠物已隐藏至 $until，点下方按钮可立即唤醒",
                        fontSize = 12.sp,
                        color = IosLabelSecondary,
                        modifier = Modifier.padding(bottom = 10.dp),
                    )
                }

                // 主操作按钮组
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Button(
                        onClick = { startPet() },
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = IosBlue,
                            contentColor = Color.White,
                        ),
                        elevation = ButtonDefaults.buttonElevation(defaultElevation = 0.dp),
                        modifier = Modifier
                            .weight(1.35f)
                            .height(48.dp),
                    ) {
                        Text(
                            text = if (petRunning) "红熊猫运行中" else "召唤红熊猫",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    Button(
                        onClick = { stopPet() },
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = IosGroupedBg,
                            contentColor = IosRed,
                        ),
                        elevation = ButtonDefaults.buttonElevation(defaultElevation = 0.dp),
                        modifier = Modifier
                            .weight(0.85f)
                            .height(48.dp),
                    ) {
                        Text(
                            text = "休息一下",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(18.dp))

        // 2. 快捷核心动作切换条（一键体验 5 套 Veo 电影级动作）
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 4.dp),
        ) {
            Text(
                text = "常用动作",
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                color = IosSectionHeader,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = "全部 14 套 ›",
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                color = IosBlue,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { selectedTab = MainTab.ACTIONS }
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            )
        }
        Spacer(Modifier.height(4.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
        ) {
            listOf(
                PetActionType.IDLE_BREATHE,
                PetActionType.GREETING,
                PetActionType.TYPING,
                PetActionType.HAPPY,
                PetActionType.SLEEPING,
            ).forEach { act ->
                val selected = previewAction == act
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (selected) IosBlue else IosCardBg,
                    shadowElevation = if (selected) 0.dp else 0.5.dp,
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .clickable {
                            previewAction = act
                            syncPoseToFloating(act)
                        },
                ) {
                    Text(
                        text = act.label,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        color = if (selected) Color.White else IosLabelPrimary,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                    )
                }
            }
        }

        Spacer(Modifier.height(18.dp))

        // 3. 极简手势交互指南卡片
        IosSectionTitle("桌宠手势")
        IosCard {
            GestureGuideRow("单击红熊猫", "弹出指令框，说“明天下午三点开会”自动建待办")
            IosDivider()
            GestureGuideRow("双击红熊猫", "直接打开轻记待办查看今日清单")
            IosDivider()
            GestureGuideRow("长按红熊猫", "切换 14 套动作、调整大小或隐藏 1 小时")
            IosDivider()
            GestureGuideRow("拖动红熊猫", "随意拖动摆放，松手丝滑贴近屏幕边缘")
        }
    }

    // =========================================================================
    // Tab 2：14 套动作图鉴与场景预览
    // =========================================================================

    @Composable
    private fun ActionsTabContent() {
        IosCard {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(190.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    Color(0xFFC5DCF2),
                                    Color(0xFFE4EEF8),
                                    Color(0xFFF6F9FC),
                                ),
                            ),
                        ),
                ) {
                    PetAvatar(
                        state = PetUiState(action = previewAction),
                        size = 160.dp,
                    )
                }
                Spacer(Modifier.height(10.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = previewAction.label,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = IosLabelPrimary,
                    )
                    Spacer(Modifier.width(8.dp))
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(if (previewAction in VEO_CORE_ACTIONS) IosBlueSoftBg else IosGroupedBg)
                            .padding(horizontal = 8.dp, vertical = 3.dp),
                    ) {
                        Text(
                            text = if (previewAction in VEO_CORE_ACTIONS) "Veo 16fps" else "逐帧循环",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            color = if (previewAction in VEO_CORE_ACTIONS) IosBlue else IosSectionHeader,
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    Text(
                        text = previewAction.scene,
                        fontSize = 12.sp,
                        color = IosLabelSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        Spacer(Modifier.height(16.dp))
        IosSectionTitle("全部 14 套场景动作（点击即预览并同步桌宠）")

        val pairs = PetActionType.entries.chunked(2)
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            pairs.forEach { rowItems ->
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    rowItems.forEach { act ->
                        val selected = previewAction == act
                        val isVeo = act in VEO_CORE_ACTIONS
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = if (selected) IosBlueSoftBg else IosCardBg,
                            shadowElevation = 0.5.dp,
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(14.dp))
                                .border(
                                    width = if (selected) 1.5.dp else 0.5.dp,
                                    color = if (selected) IosBlue else Color.Transparent,
                                    shape = RoundedCornerShape(14.dp),
                                )
                                .clickable {
                                    previewAction = act
                                    syncPoseToFloating(act)
                                },
                        ) {
                            Column(modifier = Modifier.padding(horizontal = 13.dp, vertical = 11.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = act.label,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (selected) IosBlue else IosLabelPrimary,
                                        modifier = Modifier.weight(1f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    if (isVeo) {
                                        Box(
                                            modifier = Modifier
                                                .size(6.dp)
                                                .clip(CircleShape)
                                                .background(IosBlue),
                                        )
                                    }
                                }
                                Spacer(Modifier.height(3.dp))
                                Text(
                                    text = act.scene,
                                    fontSize = 11.sp,
                                    color = IosLabelSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                    if (rowItems.size == 1) {
                        Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
    }

    // =========================================================================
    // Tab 3：AI 与指令配置
    // =========================================================================

    @Composable
    private fun AiAndCommandsTabContent() {
        IosSectionTitle("AI 指令桥")
        IosCard {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(11.dp))
                        .background(IosSegmentedBg)
                        .padding(3.dp),
                ) {
                    IosSegmentItem(
                        label = "智能本地（免密钥）",
                        selected = aiKind == AiBridgeFactory.LOCAL,
                        modifier = Modifier.weight(1f),
                        onClick = {
                            aiKind = AiBridgeFactory.LOCAL
                            prefs.aiBridgeKind = aiKind
                            syncConfigToService()
                            Toast.makeText(this@MainActivity, "已切换到智能本地模式", Toast.LENGTH_SHORT).show()
                        },
                    )
                    IosSegmentItem(
                        label = "大模型 AI",
                        selected = aiKind == AiBridgeFactory.REMOTE,
                        modifier = Modifier.weight(1f),
                        onClick = {
                            aiKind = AiBridgeFactory.REMOTE
                            prefs.aiBridgeKind = aiKind
                            syncConfigToService()
                            Toast.makeText(this@MainActivity, "已切换到大模型 AI 模式", Toast.LENGTH_SHORT).show()
                        },
                    )
                }
                Spacer(Modifier.height(10.dp))
                if (aiKind == AiBridgeFactory.LOCAL) {
                    Text(
                        text = "零延迟离线理解：直接对红熊猫说「明天下午三点开会」「打开微信」「几点了」，自动解析时间并直连轻记待办创建提醒。",
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                        color = IosLabelSecondary,
                    )
                } else {
                    Text(
                        text = "支持 OpenAI 兼容协议（DeepSeek / 通义千问 / Kimi / 智谱 GLM），点下方预设可一键填入：",
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                        color = IosLabelSecondary,
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                    ) {
                        listOf(
                            Triple("DeepSeek", "https://api.deepseek.com/v1", "deepseek-chat"),
                            Triple("通义千问", "https://dashscope.aliyuncs.com/compatible-mode/v1", "qwen-plus"),
                            Triple("Kimi", "https://api.moonshot.cn/v1", "moonshot-v1-8k"),
                            Triple("智谱 GLM", "https://open.bigmodel.cn/api/paas/v4", "glm-4-flash"),
                        ).forEach { (name, url, model) ->
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(9.dp))
                                    .background(IosGroupedBg)
                                    .clickable {
                                        llmBaseUrl = url
                                        llmModel = model
                                    }
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                            ) {
                                Text(name, fontSize = 12.sp, fontWeight = FontWeight.Medium, color = IosLabelPrimary)
                            }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    val fieldColors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = IosBlue,
                        unfocusedBorderColor = IosSeparator,
                        focusedContainerColor = IosGroupedBg.copy(alpha = 0.55f),
                        unfocusedContainerColor = IosGroupedBg.copy(alpha = 0.55f),
                        focusedTextColor = IosLabelPrimary,
                        unfocusedTextColor = IosLabelPrimary,
                    )
                    OutlinedTextField(
                        value = llmBaseUrl,
                        onValueChange = { llmBaseUrl = it },
                        label = { Text("API Base URL", fontSize = 12.sp) },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        colors = fieldColors,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = llmModel,
                        onValueChange = { llmModel = it },
                        label = { Text("模型名称（Model）", fontSize = 12.sp) },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        colors = fieldColors,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = llmApiKey,
                        onValueChange = { llmApiKey = it },
                        label = { Text("API Key（仅存本机）", fontSize = 12.sp) },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        shape = RoundedCornerShape(12.dp),
                        colors = fieldColors,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(10.dp))
                    Button(
                        onClick = {
                            prefs.llmBaseUrl = llmBaseUrl
                            prefs.llmModel = llmModel
                            prefs.llmApiKey = llmApiKey
                            prefs.aiBridgeKind = AiBridgeFactory.REMOTE
                            syncConfigToService()
                            Toast.makeText(this@MainActivity, "大模型配置已保存并立即生效", Toast.LENGTH_SHORT).show()
                        },
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = IosBlue,
                            contentColor = Color.White,
                        ),
                        elevation = ButtonDefaults.buttonElevation(defaultElevation = 0.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(42.dp),
                    ) {
                        Text("保存大模型配置", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "安全说明：密钥仅保存在本机，未填密钥或断网时自动降级为智能本地规则；大模型只能调用白名单软件。",
                        fontSize = 11.sp,
                        color = IosLabelSecondary,
                    )
                }
            }
        }

        Spacer(Modifier.height(20.dp))

        IosSectionTitle("白名单指令表（actions.json）")
        IosCard {
            val actions = repository.all()
            actions.forEachIndexed { index, action ->
                val installed = ActionRouter.isInstalled(this@MainActivity, action.targetPackage)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = action.title,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium,
                            color = IosLabelPrimary,
                        )
                        Text(
                            text = "${action.actionId} · ${action.targetPackage.ifBlank { "浏览器" }}",
                            fontSize = 12.sp,
                            color = IosLabelSecondary,
                        )
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (installed) IosGreenBg else IosGroupedBg)
                            .padding(horizontal = 9.dp, vertical = 4.dp),
                    ) {
                        Text(
                            text = if (installed) "已安装" else "未安装",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = if (installed) IosGreenText else IosLabelSecondary,
                        )
                    }
                }
                if (index < actions.lastIndex) IosDivider()
            }
        }
    }

    // =========================================================================
    // 顶部「设置」独立页面（iOS 分组设置页：权限保活 / 桌宠大小 / 版本与更新）
    // =========================================================================

    @Composable
    private fun SettingsPageOverlay() {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(IosGroupedBg)
                .statusBarsPadding()
                .navigationBarsPadding(),
        ) {
            // 顶部 iOS Sheet Header
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 14.dp),
            ) {
                Text(
                    text = "设置",
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold,
                    color = IosLabelPrimary,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = "完成",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = IosBlue,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { showSettingsSheet = false }
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                )
            }
            HorizontalDivider(thickness = 0.5.dp, color = IosSeparator)

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 16.dp),
            ) {
                // 1. 桌宠外观与尺寸
                IosSectionTitle("桌宠外观")
                IosCard {
                    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = "宠物大小",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Medium,
                                color = IosLabelPrimary,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = "${petSize} dp",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = IosBlue,
                            )
                        }
                        Slider(
                            value = petSize.toFloat(),
                            onValueChange = {
                                petSize = it.toInt()
                                prefs.petSizeDp = petSize
                                syncConfigToService()
                            },
                            valueRange = 70f..160f,
                            steps = 8,
                            colors = SliderDefaults.colors(
                                thumbColor = Color.White,
                                activeTrackColor = IosBlue,
                                inactiveTrackColor = IosSeparator,
                                activeTickColor = Color.Transparent,
                                inactiveTickColor = Color.Transparent,
                            ),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Text(
                            text = "默认 110dp（适配 vivo X300），调整后重启宠物或长按菜单即时生效",
                            fontSize = 12.sp,
                            color = IosLabelSecondary,
                        )
                    }
                }

                Spacer(Modifier.height(20.dp))

                // 1.5 后台守护、自动躲边栏与悬浮消息框
                IosSectionTitle("后台守护与边栏提醒")
                IosCard {
                    IosSwitchRow(
                        title = "一直后台运行（防误划杀）",
                        subtitle = "自动隐藏最近任务卡片 + :pet 独立进程守护",
                        checked = keepAliveEnabled,
                        onCheckedChange = {
                            keepAliveEnabled = it
                            prefs.keepAliveEnabled = it
                            applyExcludeFromRecents(it)
                            if (!it) PetKeepAlive.cancelRevive(this@MainActivity)
                            syncConfigToService()
                        },
                    )
                    IosDivider()
                    IosSwitchRow(
                        title = "空闲自动躲进边栏",
                        subtitle = "12 秒无操作自动缩进屏幕边缘，不挡空间",
                        checked = autoEdgeHide,
                        onCheckedChange = {
                            autoEdgeHide = it
                            prefs.autoEdgeHide = it
                            syncConfigToService()
                        },
                    )
                    IosDivider()
                    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                        Text(
                            text = "定时休息提醒（消息框弹窗）",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium,
                            color = IosLabelPrimary,
                        )
                        Spacer(Modifier.height(8.dp))
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            listOf(0 to "关闭", 30 to "30分钟", 45 to "45分钟", 60 to "60分钟").forEach { (min, label) ->
                                val selected = restIntervalMin == min
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(if (selected) IosBlue else IosGroupedBg)
                                        .clickable {
                                            restIntervalMin = min
                                            prefs.restIntervalMinutes = min
                                            syncConfigToService()
                                        }
                                        .padding(vertical = 8.dp),
                                ) {
                                    Text(
                                        text = label,
                                        fontSize = 12.sp,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                        color = if (selected) Color.White else IosLabelPrimary,
                                    )
                                }
                            }
                        }
                    }
                    IosDivider()
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { previewMessageBox() }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "立即预览消息框",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Medium,
                                color = IosBlue,
                            )
                            Text(
                                text = "让红熊猫从边栏探头展示待办与休息提醒消息框",
                                fontSize = 12.sp,
                                color = IosLabelSecondary,
                            )
                        }
                        Text(text = "›", fontSize = 18.sp, color = IosBlue)
                    }
                }

                Spacer(Modifier.height(20.dp))

                // 2. 权限与保活
                IosSectionTitle("权限与保活")
                IosCard {
                    IosPermissionRow(
                        title = "悬浮窗权限",
                        subtitle = "允许红熊猫悬浮在所有应用上方",
                        granted = overlayOk,
                        onClick = {
                            openSettingsSafe(
                                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
                            )
                        },
                    )
                    IosDivider()
                    IosPermissionRow(
                        title = "通知权限",
                        subtitle = "常驻通知栏，支持一键停止宠物",
                        granted = notifyOk,
                        onClick = {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                notifyPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            } else {
                                Toast.makeText(this@MainActivity, "当前系统默认已有通知权限", Toast.LENGTH_SHORT).show()
                            }
                        },
                    )
                    IosDivider()
                    IosPermissionRow(
                        title = "忽略电池优化",
                        subtitle = "减少后台被系统休眠的概率",
                        granted = batteryOk,
                        onClick = {
                            openSettingsSafe(
                                Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName"))
                            )
                        },
                    )
                    IosDivider()
                    IosPermissionRow(
                        title = "位置权限（本地天气推荐）",
                        subtitle = "识别您所在的城市，头顶实时显示当地天气与穿衣建议",
                        granted = locationOk,
                        onClick = {
                            locationPermissionLauncher.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
                        },
                    )
                    IosDivider()
                    IosPermissionRow(
                        title = "无障碍防杀守护（推荐）",
                        subtitle = "独立 :pet 进程托管，划掉主 App 小熊猫不消失",
                        granted = accessibilityOk,
                        onClick = {
                            openSettingsSafe(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                            Toast.makeText(
                                this@MainActivity,
                                "请在已下载服务中开启「轻记宠物 · 后台防杀守护」",
                                Toast.LENGTH_LONG,
                            ).show()
                        },
                    )
                }

                Spacer(Modifier.height(10.dp))

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(IosOrangeBg)
                        .border(0.75.dp, IosOrangeBorder, RoundedCornerShape(14.dp))
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                ) {
                    Text(
                        text = "vivo / OriginOS 保活必做",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = IosOrangeText,
                    )
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = "vivo OriginOS 特别说明：划掉未加锁的多任务卡片会触发系统强行停止（连带关闭无障碍）。已自动开启「隐藏最近任务卡片」防误划；同时请在「i管家 → 应用管理 → 轻记宠物」允许自启动与后台高耗电，并在多任务界面下拉锁定卡片。",
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                        color = IosOrangeText.copy(alpha = 0.9f),
                    )
                }

                Spacer(Modifier.height(20.dp))

                // 3. 版本与软件内升级
                IosSectionTitle("版本与软件内更新")
                IosCard {
                    val currentVer = AppUpdater.getCurrentVersionName(this@MainActivity)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "当前版本 v$currentVer",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Medium,
                                color = IosLabelPrimary,
                            )
                            Text(
                                text = updateStatusText,
                                fontSize = 12.sp,
                                color = IosLabelSecondary,
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        Button(
                            onClick = { checkRemoteUpdate(silent = false) },
                            enabled = !checkingUpdate,
                            shape = CircleShape,
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = IosBlue,
                                contentColor = Color.White,
                            ),
                            elevation = ButtonDefaults.buttonElevation(defaultElevation = 0.dp),
                            modifier = Modifier.height(32.dp),
                        ) {
                            Text(
                                text = if (checkingUpdate) "检查中..." else "检查更新",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }

                    availableUpdate?.let { upd ->
                        IosDivider()
                        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                            if (downloadingUpdate) {
                                LinearProgressIndicator(
                                    progress = { downloadProgress.coerceIn(0f, 1f) },
                                    color = IosBlue,
                                    trackColor = Color(0xFFD6E6FF),
                                    strokeCap = StrokeCap.Round,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(6.dp)
                                        .clip(RoundedCornerShape(3.dp)),
                                )
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = downloadStatusText.ifBlank { "正在软件内下载 v${upd.latestVersion}（${(downloadProgress * 100).toInt()}%）" },
                                    fontSize = 12.sp,
                                    color = IosBlue,
                                )
                            } else {
                                val readyApk = downloadedApkFile?.takeIf { it.exists() }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            if (readyApk != null) {
                                                triggerInstallOrRequestPermission(readyApk)
                                            } else {
                                                startInAppUpdate(upd, preferDirect = false)
                                            }
                                        },
                                ) {
                                    Text(
                                        text = if (readyApk != null) {
                                            "v${upd.latestVersion} 已下载完成，点此立即安装"
                                        } else {
                                            "发现新版本 v${upd.latestVersion}，点此软件内直接更新"
                                        },
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = IosBlue,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Text(text = "›", fontSize = 18.sp, color = IosBlue)
                                }
                            }
                        }
                    }

                    IosDivider()
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { AppUpdater.openUrl(this@MainActivity, UpdateConfig.REPO_URL) }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "GitHub 仓库",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Medium,
                                color = IosLabelPrimary,
                            )
                            Text(
                                text = UpdateConfig.REPO_URL,
                                fontSize = 12.sp,
                                color = IosLabelSecondary,
                            )
                        }
                        Text(text = "›", fontSize = 18.sp, color = IosLabelSecondary)
                    }
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }

    @Composable
    private fun InAppUpdateBanner(upd: UpdateCheckResult.UpdateAvailable) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(IosBlueSoftBg)
                .border(0.75.dp, IosBlue.copy(alpha = 0.25f), RoundedCornerShape(16.dp))
                .padding(14.dp),
        ) {
            Text(
                text = "发现新版本 v${upd.latestVersion}",
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = IosBlue,
            )
            if (upd.releaseNotes.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = upd.releaseNotes,
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    color = IosLabelPrimary,
                )
            }
            Spacer(Modifier.height(10.dp))
            if (downloadingUpdate) {
                LinearProgressIndicator(
                    progress = { downloadProgress.coerceIn(0f, 1f) },
                    color = IosBlue,
                    trackColor = Color(0xFFD6E6FF),
                    strokeCap = StrokeCap.Round,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(3.dp)),
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = downloadStatusText.ifBlank { "正在软件内下载新版... ${(downloadProgress * 100).toInt()}%" },
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = IosBlue,
                )
            } else {
                val readyApk = downloadedApkFile?.takeIf { it.exists() }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            if (readyApk != null) {
                                triggerInstallOrRequestPermission(readyApk)
                            } else {
                                startInAppUpdate(upd, preferDirect = false)
                            }
                        },
                        shape = RoundedCornerShape(11.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = IosBlue,
                            contentColor = Color.White,
                        ),
                        elevation = ButtonDefaults.buttonElevation(defaultElevation = 0.dp),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                        modifier = Modifier.height(36.dp),
                    ) {
                        Text(
                            text = if (readyApk != null) "立即安装" else "立即更新（软件内）",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    if (readyApk == null) {
                        Button(
                            onClick = { startInAppUpdate(upd, preferDirect = true) },
                            shape = RoundedCornerShape(11.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = IosCardBg,
                                contentColor = IosBlue,
                            ),
                            elevation = ButtonDefaults.buttonElevation(defaultElevation = 0.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            modifier = Modifier.height(36.dp),
                        ) {
                            Text("切换直连下载", fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                }
            }
        }
    }

    // =========================================================================
    // 业务逻辑方法
    // =========================================================================

    private fun refreshStatus() {
        overlayOk = Settings.canDrawOverlays(this)
        notifyOk = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        } else true
        val pm = getSystemService(POWER_SERVICE) as PowerManager
        batteryOk = pm.isIgnoringBatteryOptimizations(packageName)
        locationOk = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
        accessibilityOk = PetAccessibilityService.isEnabled(this)
        petRunning = PetKeepAlive.isPetServiceRunning(this)
    }

    /** 开启保活时从多任务列表隐藏主界面卡片，防止在 OriginOS 上误划掉主任务触发系统强停（连带关掉无障碍）。 */
    private fun applyExcludeFromRecents(exclude: Boolean) {
        try {
            val am = getSystemService(ACTIVITY_SERVICE) as? ActivityManager ?: return
            am.appTasks?.forEach { task ->
                task.setExcludeFromRecents(exclude)
            }
        } catch (_: Exception) {}
    }

    private fun attachConfigExtras(intent: Intent): Intent {
        return intent.apply {
            putExtra(PetFloatingService.EXTRA_PET_SIZE_DP, prefs.petSizeDp)
            putExtra(PetFloatingService.EXTRA_KEEP_ALIVE, prefs.keepAliveEnabled)
            putExtra(PetFloatingService.EXTRA_AUTO_EDGE_HIDE, prefs.autoEdgeHide)
            putExtra(PetFloatingService.EXTRA_REST_INTERVAL_MIN, prefs.restIntervalMinutes)
            putExtra(PetFloatingService.EXTRA_AI_BRIDGE_KIND, prefs.aiBridgeKind)
            putExtra(PetFloatingService.EXTRA_LLM_BASE_URL, prefs.llmBaseUrl)
            putExtra(PetFloatingService.EXTRA_LLM_MODEL, prefs.llmModel)
            putExtra(PetFloatingService.EXTRA_LLM_API_KEY, prefs.llmApiKey)
        }
    }

    private fun syncConfigToService() {
        if (!PetKeepAlive.isPetServiceRunning(this)) return
        val intent = attachConfigExtras(
            Intent(this, PetFloatingService::class.java).setAction(PetFloatingService.ACTION_SYNC_CONFIG)
        )
        try {
            startService(intent)
        } catch (_: Exception) {}
    }

    private fun openSettingsSafe(intent: Intent) {
        try {
            startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, "请手动前往系统设置开启此权限", Toast.LENGTH_LONG).show()
        }
    }

    private fun startPet() {
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "请先开启悬浮窗权限", Toast.LENGTH_LONG).show()
            openSettingsSafe(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            return
        }
        prefs.hiddenUntilMillis = 0L
        prefs.petWantedRunning = true
        val intent = attachConfigExtras(Intent(this, PetFloatingService::class.java))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(intent) else startService(intent)
        petRunning = true
        Toast.makeText(this, "红熊猫团团出来啦，划掉 App 也会在后台守护", Toast.LENGTH_SHORT).show()
    }

    private fun previewMessageBox() {
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "请先开启悬浮窗权限", Toast.LENGTH_LONG).show()
            openSettingsSafe(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            return
        }
        prefs.hiddenUntilMillis = 0L
        prefs.petWantedRunning = true
        val intent = attachConfigExtras(
            Intent(this, PetFloatingService::class.java).setAction(PetFloatingService.ACTION_SHOW_DEMO_MESSAGE)
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(intent) else startService(intent)
        petRunning = true
    }

    private fun stopPet() {
        prefs.petWantedRunning = false
        PetKeepAlive.cancelRevive(this)
        val stopIntent = Intent(this, PetFloatingService::class.java).setAction(PetFloatingService.ACTION_STOP_PET)
        try {
            startService(stopIntent)
        } catch (_: Exception) {
            stopService(Intent(this, PetFloatingService::class.java))
        }
        petRunning = false
        Toast.makeText(this, "红熊猫已休息", Toast.LENGTH_SHORT).show()
    }

    private fun syncPoseToFloating(action: PetActionType) {
        if (!PetKeepAlive.isPetServiceRunning(this)) return
        val intent = Intent(this, PetFloatingService::class.java).apply {
            this.action = PetFloatingService.ACTION_PLAY_POSE
            putExtra(PetFloatingService.EXTRA_POSE_NAME, action.name)
        }
        startService(intent)
    }

    private fun checkRemoteUpdate(silent: Boolean = false) {
        if (checkingUpdate) return
        checkingUpdate = true
        if (!silent) {
            updateStatusText = "正在检测更新（国内高速源）..."
        }
        lifecycleScope.launch {
            when (val res = AppUpdater.check(this@MainActivity)) {
                is UpdateCheckResult.UpToDate -> {
                    availableUpdate = null
                    updateStatusText = "已是最新版本（v${res.latestVersion}）· 启动自动检测"
                    if (!silent) {
                        Toast.makeText(this@MainActivity, "当前已是最新版本 v${res.latestVersion}", Toast.LENGTH_SHORT).show()
                    }
                }
                is UpdateCheckResult.UpdateAvailable -> {
                    availableUpdate = res
                    updateStatusText = "发现新版本 v${res.latestVersion}，支持软件内一键下载安装"
                    Toast.makeText(this@MainActivity, "发现新版本 v${res.latestVersion}", Toast.LENGTH_LONG).show()
                }
                is UpdateCheckResult.NoReleaseYet -> {
                    availableUpdate = null
                    updateStatusText = "仓库暂未发布 Release（接口已就绪）"
                    if (!silent) {
                        Toast.makeText(this@MainActivity, "远程升级接口已就绪，仓库暂未发版", Toast.LENGTH_SHORT).show()
                    }
                }
                is UpdateCheckResult.Error -> {
                    if (!silent) {
                        updateStatusText = res.message
                        Toast.makeText(this@MainActivity, res.message, Toast.LENGTH_SHORT).show()
                    }
                }
            }
            checkingUpdate = false
        }
    }

    private fun startInAppUpdate(upd: UpdateCheckResult.UpdateAvailable, preferDirect: Boolean) {
        if (downloadingUpdate) return
        downloadingUpdate = true
        downloadProgress = 0f
        downloadStatusText = if (preferDirect) "正在连接直连源下载..." else "正在国内高速节点下载..."
        lifecycleScope.launch {
            val result = AppUpdater.downloadApk(
                context = this@MainActivity,
                update = upd,
                preferDirect = preferDirect,
            ) { progress, downloaded, total ->
                downloadProgress = progress
                val mbDone = downloaded / (1024f * 1024f)
                downloadStatusText = if (total > 0L) {
                    val mbTotal = total / (1024f * 1024f)
                    String.format(Locale.CHINA, "正在软件内下载 %.1f / %.1f MB（%d%%）", mbDone, mbTotal, (progress * 100).toInt())
                } else {
                    String.format(Locale.CHINA, "正在软件内下载 %.1f MB...", mbDone)
                }
            }
            downloadingUpdate = false
            result.fold(
                onSuccess = { apkFile ->
                    downloadedApkFile = apkFile
                    downloadStatusText = "下载完成，正在拉起系统安装..."
                    triggerInstallOrRequestPermission(apkFile)
                },
                onFailure = { err ->
                    downloadStatusText = "下载失败：${err.message ?: "请稍后重试"}"
                    Toast.makeText(this@MainActivity, downloadStatusText, Toast.LENGTH_LONG).show()
                },
            )
        }
    }

    private fun triggerInstallOrRequestPermission(apkFile: File) {
        if (!packageManager.canRequestPackageInstalls()) {
            pendingInstallApk = apkFile
            Toast.makeText(this, "请先允许「轻记宠物」安装应用，返回后将自动安装", Toast.LENGTH_LONG).show()
            openSettingsSafe(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName"))
            )
            return
        }
        val ok = AppUpdater.launchApkInstaller(this, apkFile)
        if (!ok) {
            Toast.makeText(this, "无法拉起系统安装器，请检查安装未知应用权限", Toast.LENGTH_LONG).show()
        }
    }
}

// =========================================================================
// Apple iOS 通用组件 & SF Symbols 风格矢量图标
// =========================================================================

@Composable
private fun IosSectionTitle(title: String) {
    Text(
        text = title,
        fontSize = 13.sp,
        fontWeight = FontWeight.Medium,
        color = IosSectionHeader,
        modifier = Modifier.padding(start = 6.dp, bottom = 7.dp),
    )
}

@Composable
private fun IosCard(content: @Composable ColumnScope.() -> Unit) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = IosCardBg,
        shadowElevation = 0.5.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.fillMaxWidth(), content = content)
    }
}

@Composable
private fun IosDivider() {
    HorizontalDivider(
        thickness = 0.5.dp,
        color = IosSeparator,
        modifier = Modifier.padding(start = 16.dp),
    )
}

@Composable
private fun GestureGuideRow(gesture: String, desc: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 11.dp),
    ) {
        Text(
            text = gesture,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            color = IosLabelPrimary,
            modifier = Modifier.width(86.dp),
        )
        Text(
            text = desc,
            fontSize = 13.sp,
            color = IosLabelSecondary,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun StatusPill(running: Boolean) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .clip(CircleShape)
            .background(if (running) IosGreenBg else IosCardBg)
            .padding(horizontal = 10.dp, vertical = 5.dp),
    ) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(if (running) IosGreen else IosLabelSecondary),
        )
        Spacer(Modifier.width(5.dp))
        Text(
            text = if (running) "运行中" else "未启动",
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            color = if (running) IosGreenText else IosLabelSecondary,
        )
    }
}

@Composable
private fun IosPermissionRow(
    title: String,
    subtitle: String,
    granted: Boolean,
    onClick: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                color = IosLabelPrimary,
            )
            Text(
                text = subtitle,
                fontSize = 12.sp,
                color = IosLabelSecondary,
            )
        }
        Spacer(Modifier.width(10.dp))
        if (granted) {
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(IosGreenBg)
                    .padding(horizontal = 10.dp, vertical = 5.dp),
            ) {
                Text(
                    text = "已开启",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = IosGreenText,
                )
            }
        } else {
            Button(
                onClick = onClick,
                shape = CircleShape,
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = IosBlue,
                    contentColor = Color.White,
                ),
                elevation = ButtonDefaults.buttonElevation(defaultElevation = 0.dp),
                modifier = Modifier.height(32.dp),
            ) {
                Text(text = "去开启", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun IosSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                color = IosLabelPrimary,
            )
            Text(
                text = subtitle,
                fontSize = 12.sp,
                color = IosLabelSecondary,
            )
        }
        Spacer(Modifier.width(10.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = IosGreen,
                uncheckedThumbColor = Color.White,
                uncheckedTrackColor = IosSeparator,
                uncheckedBorderColor = Color.Transparent,
            ),
        )
    }
}

@Composable
private fun IosSegmentItem(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(9.dp),
        color = if (selected) IosCardBg else Color.Transparent,
        shadowElevation = if (selected) 1.5.dp else 0.dp,
        modifier = modifier
            .height(34.dp)
            .clickable(onClick = onClick),
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
            Text(
                text = label,
                fontSize = 13.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = if (selected) IosLabelPrimary else IosSectionHeader,
            )
        }
    }
}

/** SF Symbols 风格齿轮设置图标 */
@Composable
private fun SettingsGearIcon(color: Color) {
    Canvas(modifier = Modifier.size(19.dp)) {
        val cx = size.width / 2f
        val cy = size.height / 2f
        val stroke = Stroke(width = size.width * 0.105f, cap = StrokeCap.Round)
        drawCircle(color = color, radius = size.width * 0.22f, center = Offset(cx, cy), style = stroke)
        for (i in 0 until 8) {
            val angle = i * (PI / 4.0)
            val r1 = size.width * 0.32f
            val r2 = size.width * 0.44f
            drawLine(
                color = color,
                start = Offset(cx + (cos(angle) * r1).toFloat(), cy + (sin(angle) * r1).toFloat()),
                end = Offset(cx + (cos(angle) * r2).toFloat(), cy + (sin(angle) * r2).toFloat()),
                strokeWidth = size.width * 0.12f,
                cap = StrokeCap.Round,
            )
        }
    }
}

/** Tab 1 图标：极简小熊/宠物轮廓 */
@Composable
private fun TabHomeIcon(color: Color, filled: Boolean) {
    Canvas(modifier = Modifier.size(22.dp)) {
        val w = size.width
        val h = size.height
        val st = Stroke(width = w * 0.085f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        // 两只小耳朵
        drawCircle(color, radius = w * 0.14f, center = Offset(w * 0.26f, h * 0.26f), style = if (filled) androidx.compose.ui.graphics.drawscope.Fill else st)
        drawCircle(color, radius = w * 0.14f, center = Offset(w * 0.74f, h * 0.26f), style = if (filled) androidx.compose.ui.graphics.drawscope.Fill else st)
        // 圆润小脸
        drawCircle(color, radius = w * 0.34f, center = Offset(w * 0.50f, h * 0.58f), style = if (filled) androidx.compose.ui.graphics.drawscope.Fill else st)
    }
}

/** Tab 2 图标：动作网格/播放卡片 */
@Composable
private fun TabActionsIcon(color: Color, filled: Boolean) {
    Canvas(modifier = Modifier.size(22.dp)) {
        val w = size.width
        val h = size.height
        val gap = w * 0.10f
        val box = (w - gap * 3f) / 2f
        val cr = CornerRadius(w * 0.12f, w * 0.12f)
        val st = Stroke(width = w * 0.085f)
        val coords = listOf(
            Offset(gap, gap),
            Offset(gap * 2f + box, gap),
            Offset(gap, gap * 2f + box),
            Offset(gap * 2f + box, gap * 2f + box),
        )
        coords.forEach { topLeft ->
            if (filled) {
                drawRoundRect(color, topLeft = topLeft, size = Size(box, box), cornerRadius = cr)
            } else {
                drawRoundRect(color, topLeft = topLeft, size = Size(box, box), cornerRadius = cr, style = st)
            }
        }
    }
}

/** Tab 3 图标：AI 对话星光 */
@Composable
private fun TabAiIcon(color: Color, filled: Boolean) {
    Canvas(modifier = Modifier.size(22.dp)) {
        val w = size.width
        val h = size.height
        val path = Path().apply {
            moveTo(w * 0.50f, h * 0.10f)
            quadraticTo(w * 0.55f, h * 0.45f, w * 0.90f, h * 0.50f)
            quadraticTo(w * 0.55f, h * 0.55f, w * 0.50f, h * 0.90f)
            quadraticTo(w * 0.45f, h * 0.55f, w * 0.10f, h * 0.50f)
            quadraticTo(w * 0.45f, h * 0.45f, w * 0.50f, h * 0.10f)
            close()
        }
        if (filled) {
            drawPath(path, color = color)
        } else {
            drawPath(path, color = color, style = Stroke(width = w * 0.085f, join = StrokeJoin.Round))
        }
    }
}
