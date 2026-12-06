package com.qingji.pet

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.view.Gravity
import android.view.WindowManager
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// Apple 极简悬浮面板色板
private val OverlayGlassWhite = Color(0xF5FFFFFF)
private val OverlayBorder = Color(0x1A000000)
private val OverlayChipBg = Color(0xFFF2F2F7)
private val OverlayDivider = Color(0xFFE5E5EA)
private val OverlayBlue = Color(0xFF007AFF)
private val OverlayRed = Color(0xFFFF3B30)
private val OverlayTextPrimary = Color(0xFF1C1C1E)
private val OverlayTextSecondary = Color(0xFF8E8E93)

/**
 * 悬浮窗宠物服务（ForegroundService + WindowManager TYPE_APPLICATION_OVERLAY）。
 *
 * 交互（以 AI 指令入口为核心）：
 *  - 拖动：任意位置拖动，随方向 3D 弹性微倾；松手平滑吸附左右边缘（8dp 边距）
 *  - 单击：弹出 Apple 极简指令面板（文字入口 + 横滑快捷动作 chips），走 AiBridge -> ActionRouter
 *  - 双击：打开轻记待办（com.qingji.todo，未安装则 Toast + 引导商店）
 *  - 长按：iOS 风格上下文菜单（换表情 / 变大变小 / 隐藏 1 小时 / 指令设置 / 退出）
 * 待机：60/120fps 丝滑立体呼吸与眨眼，超过 30 秒不动自动打盹（闭眼 + 60fps 飘 zZ）。
 */
class PetFloatingService : Service() {

    companion object {
        const val ACTION_STOP_PET = "com.qingji.pet.ACTION_STOP_PET"
        const val CHANNEL_ID = "pet_channel"
        const val NOTIFICATION_ID = 1001
        private const val IDLE_TO_SLEEP_MS = 30_000L

        @Volatile
        var isRunning: Boolean = false
            private set
    }

    private lateinit var windowManager: WindowManager
    private lateinit var params: WindowManager.LayoutParams
    private var overlayView: ComposeView? = null
    private var lifecycleOwner: ServiceLifecycleOwner? = null
    private val scope = CoroutineScope(Dispatchers.Main + Job())
    private var snapJob: Job? = null
    private var patrolJob: Job? = null
    private var isDragging = false
    private lateinit var prefs: PetPrefs
    private lateinit var repository: ActionRepository

    private var uiState by mutableStateOf(PetUiState())
    private var lastInteractMillis = System.currentTimeMillis()
    private var happyUntilMillis = 0L
    private var petSizeDp by mutableStateOf(110)
    private var windowX = 100
    private var windowY = 400

    private val bubblePhrases = listOf(
        "你好呀，我是红熊猫团团～",
        "记得多喝温水哦",
        "要不要看看今天的待办？",
        "点我一下，可以帮你打开软件",
        "今天也要开开心心的",
    )

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        prefs = PetPrefs(this)
        petSizeDp = prefs.petSizeDp
        repository = ActionRepository(this)
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        startForeground(NOTIFICATION_ID, buildNotification())
        startIdleLoop()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP_PET) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (overlayView == null) showOverlay()
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        isRunning = false
        snapJob?.cancel()
        patrolJob?.cancel()
        overlayView?.let { try { windowManager.removeView(it) } catch (_: Exception) {} }
        overlayView = null
        lifecycleOwner?.handleDestroy()
        scope.coroutineContext[Job]?.cancel()
        super.onDestroy()
    }

    // ---------- 通知 ----------

    private fun buildNotification(): Notification {
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "轻记宠物", NotificationManager.IMPORTANCE_LOW)
                    .apply { description = "悬浮窗宠物常驻通知，点停止可关闭宠物" }
            )
        }
        val stopIntent = PendingIntent.getBroadcast(
            this, 0,
            Intent(this, PetStopReceiver::class.java).setAction(ACTION_STOP_PET),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val openApp = PendingIntent.getActivity(
            this, 1,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION") Notification.Builder(this)
        }
        return builder
            .setContentTitle("轻记宠物 · 红熊猫团团在桌面上")
            .setContentText("点我回到设置，通知栏按钮可随时停止")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentIntent(openApp)
            .addAction(Notification.Action.Builder(null, "停止宠物", stopIntent).build())
            .setOngoing(true)
            .build()
    }

    // ---------- 自主生动行为循环（敲键盘 / 左右巡逻轻移 / 眨眼 / 30 秒打盹）----------

    private fun startIdleLoop() {
        scope.launch {
            var nextActionAt = System.currentTimeMillis() + 3_500L
            var poseCycle = 0
            while (true) {
                delay(180)
                val now = System.currentTimeMillis()
                val idleFor = now - lastInteractMillis
                val sleeping = idleFor > IDLE_TO_SLEEP_MS && !uiState.showCommandPanel && !uiState.showMenu && !isDragging
                val happy = now < happyUntilMillis
                // 眨眼触发：每 ~4 秒轻眨一次（PetDrawing 内平滑插值）
                val blinkCycle = (now / 120) % 34
                val blink = if (blinkCycle == 0L) 1f else 0f

                val targetMood = when {
                    sleeping -> PetMood.SLEEPING
                    happy -> PetMood.HAPPY
                    else -> PetMood.IDLE
                }

                // 清醒且空闲时，每 6~8 秒自动在“敲键盘办公 / 左右巡逻踱步 / 惬意待机”之间切换
                if (targetMood == PetMood.IDLE && !isDragging && !uiState.showCommandPanel && !uiState.showMenu && now >= nextActionAt) {
                    poseCycle = (poseCycle + 1) % 3
                    when (poseCycle) {
                        1 -> {
                            patrolJob?.cancel()
                            uiState = uiState.copy(actionPose = PetActionPose.TYPING, patrolDir = 0f)
                            nextActionAt = now + 7_000L
                        }
                        2 -> {
                            startGentlePatrol()
                            nextActionAt = now + 6_500L
                        }
                        else -> {
                            patrolJob?.cancel()
                            uiState = uiState.copy(actionPose = PetActionPose.NORMAL, patrolDir = 0f)
                            nextActionAt = now + 5_500L
                        }
                    }
                }

                if (targetMood != PetMood.IDLE) {
                    patrolJob?.cancel()
                }

                if (uiState.mood != targetMood || uiState.blink != blink) {
                    uiState = uiState.copy(
                        mood = targetMood,
                        blink = blink,
                        jump = if (happy) 0.6f else 0f,
                        actionPose = if (targetMood == PetMood.IDLE) uiState.actionPose else PetActionPose.NORMAL,
                    )
                }
            }
        }
    }

    /** 像 Muse 桌宠一样，在当前边缘附近丝滑左右踱步一小段、好奇张望后再回到原位。 */
    private fun startGentlePatrol() {
        if (overlayView == null || isDragging || uiState.showCommandPanel || uiState.showMenu) return
        patrolJob?.cancel()
        patrolJob = scope.launch {
            val width = resources.displayMetrics.widthPixels
            val petPx = dpToPx(petSizeDp + 8)
            val marginPx = dpToPx(8)
            val homeX = windowX
            // 若靠右侧则向左踱步，靠左侧则向右踱步，避免移出屏幕
            val dir = if (homeX + petPx / 2 > width / 2) -1f else 1f
            val distancePx = dpToPx(42)
            val targetX = (homeX + (dir * distancePx).toInt()).coerceIn(marginPx, (width - petPx - marginPx).coerceAtLeast(marginPx))

            uiState = uiState.copy(actionPose = PetActionPose.PATROL, patrolDir = dir)
            animateWindowX(homeX, targetX, steps = 22)
            delay(1100)
            // 好奇反方向回头看一眼再走回原位
            uiState = uiState.copy(actionPose = PetActionPose.PATROL, patrolDir = -dir)
            animateWindowX(windowX, homeX, steps = 22)
            uiState = uiState.copy(actionPose = PetActionPose.NORMAL, patrolDir = 0f)
        }
    }

    private suspend fun animateWindowX(fromX: Int, toX: Int, steps: Int) {
        for (i in 1..steps) {
            if (isDragging || uiState.showCommandPanel || uiState.showMenu) return
            val t = i.toFloat() / steps
            val eased = t * t * (3f - 2f * t) // smoothstep
            windowX = (fromX + (toX - fromX) * eased).toInt()
            params.x = windowX
            overlayView?.let { try { windowManager.updateViewLayout(it, params) } catch (_: Exception) {} }
            delay(16)
        }
    }

    private fun poke() {
        lastInteractMillis = System.currentTimeMillis()
        if (uiState.mood == PetMood.SLEEPING) {
            uiState = uiState.copy(mood = PetMood.IDLE)
        }
    }

    private fun beHappy(seconds: Int = 2) {
        poke()
        happyUntilMillis = System.currentTimeMillis() + seconds * 1000L
    }

    // ---------- 悬浮窗 ----------

    private fun showOverlay() {
        val owner = ServiceLifecycleOwner().also {
            it.handleCreate()
            lifecycleOwner = it
        }
        val view = ComposeView(this).apply {
            setViewTreeLifecycleOwner(owner)
            setViewTreeViewModelStoreOwner(owner)
            setViewTreeSavedStateRegistryOwner(owner)
            setContent { PetOverlay() }
        }
        val metrics = resources.displayMetrics
        val marginPx = dpToPx(8)
        windowX = prefs.lastX.takeIf { it >= 0 } ?: (metrics.widthPixels - dpToPx(petSizeDp + 8) - marginPx)
        windowY = prefs.lastY.takeIf { it >= 0 } ?: (metrics.heightPixels / 3)
        params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = windowX
            y = windowY
        }
        overlayView = view
        windowManager.addView(view, params)
    }

    /** 输入框打开时需要获得焦点（能弹键盘），关闭时恢复不抢焦点。 */
    private fun updateFocusable(focusable: Boolean) {
        val view = overlayView ?: return
        params.flags = if (focusable) {
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
        } else {
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        }
        @Suppress("DEPRECATION")
        params.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        try { windowManager.updateViewLayout(view, params) } catch (_: Exception) {}
    }

    private fun moveWindow(dx: Int, dy: Int) {
        snapJob?.cancel()
        windowX += dx
        windowY += dy
        params.x = windowX
        params.y = windowY
        overlayView?.let { try { windowManager.updateViewLayout(it, params) } catch (_: Exception) {} }
    }

    /** 松手后以 60fps 丝滑阻尼贴近左右边缘（保留 8dp 安全边距）。 */
    private fun snapToEdge() {
        val width = resources.displayMetrics.widthPixels
        val marginPx = dpToPx(8)
        val petPx = dpToPx(petSizeDp + 8)
        val startX = windowX
        val targetX = if (windowX + petPx / 2 < width / 2) marginPx else (width - petPx - marginPx).coerceAtLeast(marginPx)
        snapJob?.cancel()
        snapJob = scope.launch {
            val steps = 12
            for (i in 1..steps) {
                val t = i.toFloat() / steps
                val eased = 1f - (1f - t) * (1f - t) * (1f - t) // cubic ease-out
                windowX = (startX + (targetX - startX) * eased).toInt()
                params.x = windowX
                overlayView?.let { try { windowManager.updateViewLayout(it, params) } catch (_: Exception) {} }
                delay(16)
            }
            windowX = targetX
            params.x = windowX
            overlayView?.let { try { windowManager.updateViewLayout(it, params) } catch (_: Exception) {} }
            prefs.lastX = windowX
            prefs.lastY = windowY
        }
    }

    private fun dpToPx(dp: Int): Int =
        (dp * resources.displayMetrics.density).toInt()

    // ---------- 指令执行：AiBridge -> ActionRouter ----------

    private fun runCommand(text: String) {
        val input = text.trim()
        if (input.isEmpty()) return
        poke()
        patrolJob?.cancel()
        val isLlm = prefs.aiBridgeKind == AiBridgeFactory.REMOTE && prefs.llmApiKey.isNotBlank()
        uiState = uiState.copy(
            showCommandPanel = false,
            actionPose = PetActionPose.THINKING,
            bubbleText = if (isLlm) "团团正在思考..." else "让我想想...",
        )
        updateFocusable(false)

        scope.launch {
            if (!isLlm) delay(240)
            val bridge = AiBridgeFactory.create(prefs, repository)
            val response = bridge.handleCommand(input)
            val action = response.action
            if (action == null) {
                uiState = uiState.copy(
                    actionPose = PetActionPose.NORMAL,
                    bubbleText = response.reply ?: "没听懂，可以说“明天早上9点开会”或接入大模型 AI～",
                )
                beHappy(2)
                delay(4000)
                uiState = uiState.copy(bubbleText = null)
                return@launch
            }
            val ok = ActionRouter.route(this@PetFloatingService, action)
            val extractedTodo = action.extras["text"]?.takeIf { it.isNotBlank() }
            val reply = when {
                !ok -> "打不开「${action.title}」"
                !response.reply.isNullOrBlank() -> response.reply
                action.actionId == "qingji_new" && extractedTodo != null ->
                    "已打开轻记待办，并复制「$extractedTodo」"
                else -> "好嘞，正在打开「${action.title}」"
            }
            uiState = uiState.copy(
                actionPose = PetActionPose.NORMAL,
                bubbleText = reply,
            )
            beHappy(2)
            delay(3800)
            uiState = uiState.copy(bubbleText = null)
        }
    }

    private fun runQuickAction(action: PetAction) {
        poke()
        val ok = ActionRouter.route(this, action)
        uiState = uiState.copy(
            bubbleText = if (ok) "好嘞，正在打开「${action.title}」" else "打不开「${action.title}」",
            showCommandPanel = false,
        )
        updateFocusable(false)
        beHappy(2)
        scope.launch {
            delay(3000)
            uiState = uiState.copy(bubbleText = null)
        }
    }

    // ---------- Apple 极简悬浮 Compose 界面 ----------

    @Composable
    private fun PetOverlay() {
        val state = uiState
        var input by remember { mutableStateOf("") }
        Column(
            horizontalAlignment = Alignment.End,
            modifier = Modifier.padding(4.dp),
        ) {
            // 极简气泡
            state.bubbleText?.let { text ->
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = OverlayGlassWhite,
                    shadowElevation = 6.dp,
                    modifier = Modifier.border(0.5.dp, OverlayBorder, RoundedCornerShape(16.dp)),
                ) {
                    Text(
                        text = text,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        color = OverlayTextPrimary,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                    )
                }
                Spacer(Modifier.height(6.dp))
            }

            // 单击指令面板（Apple 极简磨砂卡 + 横滑快捷芯片）
            if (state.showCommandPanel) {
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = OverlayGlassWhite,
                    shadowElevation = 14.dp,
                    modifier = Modifier
                        .width(280.dp)
                        .border(0.5.dp, OverlayBorder, RoundedCornerShape(22.dp)),
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = "跟团团说句话",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = OverlayTextPrimary,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = "收起",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                color = OverlayTextSecondary,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable {
                                        uiState = uiState.copy(showCommandPanel = false)
                                        updateFocusable(false)
                                    }
                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(
                            value = input,
                            onValueChange = { input = it },
                            placeholder = {
                                Text("比如：新建提醒 明天开会", fontSize = 13.sp, color = OverlayTextSecondary)
                            },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = OverlayBlue,
                                unfocusedBorderColor = OverlayDivider,
                                focusedContainerColor = OverlayChipBg.copy(alpha = 0.6f),
                                unfocusedContainerColor = OverlayChipBg.copy(alpha = 0.6f),
                                focusedTextColor = OverlayTextPrimary,
                                unfocusedTextColor = OverlayTextPrimary,
                            ),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                            keyboardActions = KeyboardActions(onSend = {
                                runCommand(input)
                                input = ""
                            }),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(10.dp))
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                        ) {
                            repository.all().forEach { action ->
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(OverlayChipBg)
                                        .clickable { runQuickAction(action) }
                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                ) {
                                    Text(
                                        text = action.title,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = OverlayTextPrimary,
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        Button(
                            onClick = {
                                runCommand(input)
                                input = ""
                            },
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = OverlayBlue,
                                contentColor = Color.White,
                            ),
                            elevation = ButtonDefaults.buttonElevation(defaultElevation = 0.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(40.dp),
                        ) {
                            Text("发送指令", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
            }

            // 长按上下文菜单（iOS Context Menu 风格）
            if (state.showMenu) {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = OverlayGlassWhite,
                    shadowElevation = 14.dp,
                    modifier = Modifier
                        .width(204.dp)
                        .border(0.5.dp, OverlayBorder, RoundedCornerShape(18.dp)),
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        OverlayMenuItem("换个表情 / 动作") {
                            val nextPose = when (uiState.actionPose) {
                                PetActionPose.NORMAL -> PetActionPose.TYPING
                                PetActionPose.TYPING -> PetActionPose.PATROL
                                else -> PetActionPose.NORMAL
                            }
                            uiState = uiState.copy(
                                showMenu = false,
                                actionPose = nextPose,
                                bubbleText = when (nextPose) {
                                    PetActionPose.TYPING -> "哒哒哒，正在努力敲键盘～"
                                    PetActionPose.PATROL -> "出来巡逻溜达一圈！"
                                    else -> bubblePhrases.random()
                                },
                            )
                            if (nextPose == PetActionPose.PATROL) {
                                startGentlePatrol()
                            } else if (nextPose == PetActionPose.NORMAL) {
                                beHappy(3)
                            }
                        }
                        HorizontalDivider(thickness = 0.5.dp, color = OverlayDivider)
                        OverlayMenuItem("变大 / 变小（${petSizeDp}dp）") {
                            petSizeDp = if (petSizeDp >= 130) 90 else petSizeDp + 20
                            prefs.petSizeDp = petSizeDp
                            uiState = uiState.copy(showMenu = false)
                            snapToEdge()
                        }
                        HorizontalDivider(thickness = 0.5.dp, color = OverlayDivider)
                        OverlayMenuItem("隐藏 1 小时") {
                            prefs.hiddenUntilMillis = System.currentTimeMillis() + 60 * 60 * 1000L
                            stopSelf()
                        }
                        HorizontalDivider(thickness = 0.5.dp, color = OverlayDivider)
                        OverlayMenuItem("指令设置") {
                            uiState = uiState.copy(showMenu = false)
                            startActivity(Intent(this@PetFloatingService, MainActivity::class.java).apply {
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                putExtra(MainActivity.EXTRA_SHOW_ACTIONS, true)
                            })
                        }
                        HorizontalDivider(thickness = 0.5.dp, color = OverlayDivider)
                        OverlayMenuItem("退出宠物", destructive = true) {
                            stopSelf()
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
            }

            // 红熊猫本体：拖动（带 3D 倾斜）+ 单击 / 双击 / 长按
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(petSizeDp.dp)
                    .pointerInput(Unit) {
                        detectDragGestures(
                            onDragStart = {
                                isDragging = true
                                patrolJob?.cancel()
                                poke()
                            },
                            onDragEnd = {
                                isDragging = false
                                uiState = uiState.copy(dragTilt = 0f, actionPose = PetActionPose.NORMAL)
                                snapToEdge()
                            },
                            onDragCancel = {
                                isDragging = false
                                uiState = uiState.copy(dragTilt = 0f, actionPose = PetActionPose.NORMAL)
                                snapToEdge()
                            },
                        ) { change, dragAmount ->
                            change.consume()
                            val tilt = (dragAmount.x / 18f).coerceIn(-1f, 1f)
                            if (uiState.dragTilt != tilt) {
                                uiState = uiState.copy(dragTilt = tilt)
                            }
                            moveWindow(dragAmount.x.toInt(), dragAmount.y.toInt())
                        }
                    }
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onTap = {
                                poke()
                                beHappy(2)
                                uiState = uiState.copy(
                                    showCommandPanel = true,
                                    showMenu = false,
                                    bubbleText = null,
                                )
                                updateFocusable(true)
                            },
                            onDoubleTap = {
                                poke()
                                val action = repository.findById("qingji_today")
                                    ?: PetAction("qingji_today", "今日清单", "com.qingji.todo")
                                val ok = ActionRouter.route(this@PetFloatingService, action)
                                uiState = uiState.copy(
                                    bubbleText = if (ok) "正在打开轻记待办" else "没有安装轻记待办",
                                )
                                scope.launch {
                                    delay(3000)
                                    uiState = uiState.copy(bubbleText = null)
                                }
                            },
                            onLongPress = {
                                poke()
                                uiState = uiState.copy(showMenu = true, showCommandPanel = false)
                                updateFocusable(false)
                            },
                        )
                    },
            ) {
                PetAvatar(state = state, size = petSizeDp.dp)
            }
        }
    }

    @Composable
    private fun OverlayMenuItem(
        label: String,
        destructive: Boolean = false,
        onClick: () -> Unit,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            Text(
                text = label,
                fontSize = 14.sp,
                fontWeight = if (destructive) FontWeight.Medium else FontWeight.Normal,
                color = if (destructive) OverlayRed else OverlayTextPrimary,
            )
        }
    }

    /** 让 ComposeView 能在 Service 里工作的最小 LifecycleOwner。 */
    private class ServiceLifecycleOwner : LifecycleOwner, ViewModelStoreOwner, SavedStateRegistryOwner {
        private val lifecycleRegistry = LifecycleRegistry(this)
        private val savedStateRegistryController = SavedStateRegistryController.create(this)
        override val lifecycle: Lifecycle get() = lifecycleRegistry
        override val viewModelStore: ViewModelStore = ViewModelStore()
        override val savedStateRegistry: SavedStateRegistry
            get() = savedStateRegistryController.savedStateRegistry

        fun handleCreate() {
            savedStateRegistryController.performAttach()
            savedStateRegistryController.performRestore(null)
            lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
            lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_START)
            lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
        }

        fun handleDestroy() {
            lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
            lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
            lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
        }
    }
}
