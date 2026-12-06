package com.qingji.pet

import android.Manifest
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
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// Apple iOS Light System Palette
private val IosGroupedBg = Color(0xFFF2F2F7)
private val IosCardBg = Color(0xFFFFFFFF)
private val IosSeparator = Color(0xFFE5E5EA)
private val IosBlue = Color(0xFF007AFF)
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

/**
 * 权限引导 + 控制页（Apple 极简分组卡片风格）。
 * vivo X300 / OriginOS 特别说明：
 *  1. 悬浮窗：设置 → 应用 → 轻记宠物 → 悬浮窗 → 允许
 *  2. 后台：i管家 → 应用管理 → 轻记宠物 → 允许后台运行 / 自启动
 *  3. 电池优化：一键忽略电池优化 → 允许
 */
class MainActivity : ComponentActivity() {

    companion object {
        const val EXTRA_SHOW_ACTIONS = "show_actions"
    }

    private lateinit var prefs: PetPrefs
    private lateinit var repository: ActionRepository
    private var petSize by mutableIntStateOf(110)
    private var overlayOk by mutableStateOf(false)
    private var notifyOk by mutableStateOf(false)
    private var batteryOk by mutableStateOf(false)
    private var petRunning by mutableStateOf(false)
    private var aiKind by mutableStateOf(AiBridgeFactory.LOCAL)
    private var llmBaseUrl by mutableStateOf("")
    private var llmModel by mutableStateOf("")
    private var llmApiKey by mutableStateOf("")
    private var showActions by mutableStateOf(false)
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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = PetPrefs(this)
        repository = ActionRepository(this)
        petSize = prefs.petSizeDp
        aiKind = prefs.aiBridgeKind
        llmBaseUrl = prefs.llmBaseUrl
        llmModel = prefs.llmModel
        llmApiKey = prefs.llmApiKey
        showActions = intent?.getBooleanExtra(EXTRA_SHOW_ACTIONS, false) == true
        refreshStatus()
        // 打开软件自动静默检测新版本
        checkRemoteUpdate(silent = true)
        setContent {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(IosGroupedBg)
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 16.dp),
            ) {
                // ---- 顶部 Apple 风格 Header ----
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp),
                ) {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = IosCardBg,
                        shadowElevation = 2.dp,
                        modifier = Modifier.size(64.dp),
                    ) {
                        Image(
                            painter = painterResource(R.drawable.panda_idle),
                            contentDescription = "红熊猫团团",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(4.dp),
                        )
                    }
                    Spacer(Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "轻记宠物",
                            fontSize = 26.sp,
                            fontWeight = FontWeight.Bold,
                            color = IosLabelPrimary,
                            letterSpacing = (-0.5).sp,
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = "红熊猫团团 · vivo X300 悬浮桌宠",
                            fontSize = 13.sp,
                            color = IosLabelSecondary,
                        )
                    }
                    StatusPill(running = petRunning)
                }

                Spacer(Modifier.height(14.dp))

                // ---- 若检测到新版本，顶部展示 Apple 风格升级横幅 ----
                availableUpdate?.let { upd ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color(0xFFEAF3FF))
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
                            if (downloadStatusText.isNotBlank()) {
                                Text(
                                    text = downloadStatusText,
                                    fontSize = 12.sp,
                                    color = IosLabelSecondary,
                                    modifier = Modifier.padding(bottom = 8.dp),
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                val readyApk = downloadedApkFile?.takeIf { it.exists() }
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
                    Spacer(Modifier.height(14.dp))
                }

                // ---- 第一组：权限与保活 ----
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
                }

                Spacer(Modifier.height(10.dp))

                // vivo i管家 特别提醒卡片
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
                        text = "请在「i管家 → 应用管理 → 轻记宠物」中允许后台运行与自启动，否则锁屏或清后台时宠物会被系统回收。",
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                        color = IosOrangeText.copy(alpha = 0.9f),
                    )
                }

                Spacer(Modifier.height(20.dp))

                // ---- 第二组：桌宠控制与尺寸 ----
                IosSectionTitle("桌宠控制")
                IosCard {
                    Column(modifier = Modifier.padding(16.dp)) {
                        if (prefs.isHiddenNow) {
                            val until = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(prefs.hiddenUntilMillis))
                            Text(
                                text = "宠物已隐藏至 $until，点下方按钮可立即唤醒",
                                fontSize = 12.sp,
                                color = IosLabelSecondary,
                                modifier = Modifier.padding(bottom = 10.dp),
                            )
                        }
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Button(
                                onClick = { startPet() },
                                shape = RoundedCornerShape(13.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = IosBlue,
                                    contentColor = Color.White,
                                ),
                                elevation = ButtonDefaults.buttonElevation(defaultElevation = 0.dp),
                                modifier = Modifier
                                    .weight(1.3f)
                                    .height(46.dp),
                            ) {
                                Text(
                                    text = if (petRunning) "宠物运行中" else "开始宠物",
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                            Button(
                                onClick = { stopPet() },
                                shape = RoundedCornerShape(13.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = IosGroupedBg,
                                    contentColor = IosRed,
                                ),
                                elevation = ButtonDefaults.buttonElevation(defaultElevation = 0.dp),
                                modifier = Modifier
                                    .weight(0.9f)
                                    .height(46.dp),
                            ) {
                                Text(
                                    text = "停止宠物",
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Medium,
                                )
                            }
                        }
                    }

                    IosDivider()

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
                            text = "默认 110dp（适配 X300），调整后重启宠物或长按菜单即时切换",
                            fontSize = 12.sp,
                            color = IosLabelSecondary,
                        )
                    }
                }

                Spacer(Modifier.height(20.dp))

                // ---- 第二点五组：14 套 Muse 风格真实动作预览室 ----
                IosSectionTitle("动作预览室（14 套真实循环 · 0.75s 平滑过渡）")
                IosCard {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                    ) {
                        // 模拟柔和雪山自然光背景舞台，方便直接验收融合度、投影与无缝循环
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(188.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(
                                    Brush.verticalGradient(
                                        colors = listOf(
                                            Color(0xFFCDE0F2),
                                            Color(0xFFE7EFF7),
                                            Color(0xFFF4F6F9),
                                        ),
                                    ),
                                ),
                        ) {
                            PetAvatar(
                                state = PetUiState(action = previewAction),
                                size = 156.dp,
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = previewAction.label,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = IosLabelPrimary,
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "场景：${previewAction.scene}",
                                fontSize = 12.sp,
                                color = IosLabelSecondary,
                                modifier = Modifier.weight(1f),
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        val firstRow = PetActionType.entries.take(7)
                        val secondRow = PetActionType.entries.drop(7)
                        listOf(firstRow, secondRow).forEachIndexed { rowIndex, rowItems ->
                            if (rowIndex > 0) Spacer(Modifier.height(6.dp))
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                            ) {
                                rowItems.forEach { act ->
                                    val selected = previewAction == act
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(if (selected) IosBlue else IosGroupedBg)
                                            .clickable {
                                                previewAction = act
                                                syncPoseToFloating(act)
                                            }
                                            .padding(horizontal = 11.dp, vertical = 7.dp),
                                    ) {
                                        Text(
                                            text = act.label,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Medium,
                                            color = if (selected) Color.White else IosLabelPrimary,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                Spacer(Modifier.height(20.dp))

                // ---- 第三组：AI 指令桥（智能本地 / 大模型 AI）----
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
                                label = "智能本地",
                                selected = aiKind == AiBridgeFactory.LOCAL,
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    aiKind = AiBridgeFactory.LOCAL
                                    prefs.aiBridgeKind = aiKind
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
                                    Toast.makeText(this@MainActivity, "已切换到大模型 AI 模式", Toast.LENGTH_SHORT).show()
                                },
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        if (aiKind == AiBridgeFactory.LOCAL) {
                            Text(
                                text = "零延迟离线理解：直接说“明天早上9点开会”“打开微信”“几点了”即可智能识别。",
                                fontSize = 12.sp,
                                color = IosLabelSecondary,
                            )
                        } else {
                            Text(
                                text = "支持 OpenAI 兼容协议（DeepSeek / 通义千问 / Kimi / 智谱 GLM），点下方预设可一键填入：",
                                fontSize = 12.sp,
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

                // ---- 第四组：动作表清单 ----
                IosSectionTitle("指令动作表（actions.json）")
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

                Spacer(Modifier.height(20.dp))

                // ---- 第五组：版本与远程升级（预填 GitHub 仓库）----
                IosSectionTitle("版本与远程升级")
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
                        val readyApk = downloadedApkFile?.takeIf { it.exists() }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(enabled = !downloadingUpdate) {
                                    if (readyApk != null) {
                                        triggerInstallOrRequestPermission(readyApk)
                                    } else {
                                        startInAppUpdate(upd, preferDirect = false)
                                    }
                                }
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                        ) {
                            Text(
                                text = when {
                                    downloadingUpdate -> "正在软件内下载 v${upd.latestVersion}（${(downloadProgress * 100).toInt()}%）..."
                                    readyApk != null -> "v${upd.latestVersion} 已下载完成，点此立即安装"
                                    else -> "发现新版本 v${upd.latestVersion}，点此软件内直接更新"
                                },
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = IosBlue,
                                modifier = Modifier.weight(1f),
                            )
                            Text(text = "›", fontSize = 18.sp, color = IosBlue)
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

                Spacer(Modifier.height(18.dp))
                Text(
                    text = "单击红熊猫说话 · 双击打开轻记待办 · 长按呼出菜单",
                    fontSize = 12.sp,
                    color = IosLabelSecondary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 12.dp),
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        refreshStatus()
        pendingInstallApk?.let { apk ->
            if (apk.exists() && packageManager.canRequestPackageInstalls()) {
                pendingInstallApk = null
                AppUpdater.launchApkInstaller(this, apk)
            }
        }
    }

    private fun refreshStatus() {
        overlayOk = Settings.canDrawOverlays(this)
        notifyOk = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        } else true
        val pm = getSystemService(POWER_SERVICE) as PowerManager
        batteryOk = pm.isIgnoringBatteryOptimizations(packageName)
        petRunning = PetFloatingService.isRunning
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
        val intent = Intent(this, PetFloatingService::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(intent) else startService(intent)
        petRunning = true
        Toast.makeText(this, "红熊猫团团出来啦，点它可以说话", Toast.LENGTH_SHORT).show()
    }

    private fun stopPet() {
        stopService(Intent(this, PetFloatingService::class.java))
        petRunning = false
        Toast.makeText(this, "宠物已停止", Toast.LENGTH_SHORT).show()
    }

    private fun syncPoseToFloating(action: PetActionType) {
        if (!PetFloatingService.isRunning) return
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
            updateStatusText = "正在检测更新（国内 CDN + GitHub）..."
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
