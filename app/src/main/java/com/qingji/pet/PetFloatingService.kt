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
import android.os.SystemClock
import android.provider.Settings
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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.draw.alpha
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
import java.util.Calendar

// Apple 极简悬浮面板色板
private val OverlayGlassWhite = Color(0xF5FFFFFF)
private val OverlayBorder = Color(0x1A000000)
private val OverlayChipBg = Color(0xFFF2F2F7)
private val OverlayDivider = Color(0xFFE5E5EA)
private val OverlayBlue = Color(0xFF007AFF)
private val OverlayBlueBg = Color(0xFFEAF3FF)
private val OverlayOrange = Color(0xFFFF9500)
private val OverlayOrangeBg = Color(0xFFFFF4E5)
private val OverlayGreen = Color(0xFF34C759)
private val OverlayGreenBg = Color(0xFFEAF9EE)
private val OverlayRed = Color(0xFFFF3B30)
private val OverlayTextPrimary = Color(0xFF1C1C1E)
private val OverlayTextSecondary = Color(0xFF8E8E93)

/**
 * 悬浮窗宠物服务（ForegroundService + WindowManager TYPE_APPLICATION_OVERLAY）。
 *
 * 14 套 Muse 风格场景动作自动调度（全程 0.70~0.85s 平滑渐变，绝无瞬移与硬切）：
 *  - 启动宠物：打招呼（GREETING）-> 待机呼吸（IDLE_BREATHE）
 *  - 睡醒唤醒：伸懒腰（STRETCH）-> 待机呼吸
 *  - AI 思考中：思考（THINKING）
 *  - 新建/查看待办：提醒待办（REMIND_TODO）
 *  - 指令完成：庆祝完成（CELEBRATE）
 *  - 日常自主慢节奏轮换：待机呼吸 / 工作打字 / 玩手机 / 走路 / 喝水（深夜偏疲惫）
 *  - 35 秒无交互：平滑进入睡觉打盹（SLEEPING）
 */
class PetFloatingService : Service() {

    companion object {
        const val ACTION_STOP_PET = "com.qingji.pet.ACTION_STOP_PET"
        const val ACTION_PLAY_POSE = "com.qingji.pet.ACTION_PLAY_POSE"
        const val ACTION_SHOW_DEMO_MESSAGE = "com.qingji.pet.ACTION_SHOW_DEMO_MESSAGE"
        const val EXTRA_POSE_NAME = "pose_name"
        const val CHANNEL_ID = "pet_channel"
        const val NOTIFICATION_ID = 1001
        private const val IDLE_TO_DOCK_MS = 12_000L
        private const val IDLE_TO_SLEEP_MS = 35_000L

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
    private var actionHoldUntilMillis = 0L
    private var isDragging = false
    private lateinit var prefs: PetPrefs
    private lateinit var repository: ActionRepository

    private var uiState by mutableStateOf(PetUiState(action = PetActionType.GREETING))
    private var lastInteractMillis = System.currentTimeMillis()
    private var nextRestReminderAt = 0L
    private var lastConfiguredRestMin = -1
    private var petSizeDp by mutableStateOf(110)
    private var windowX = 100
    private var windowY = 400

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        prefs = PetPrefs(this)
        petSizeDp = prefs.petSizeDp
        repository = ActionRepository(this)
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        resetRestTimer()
        startForeground(NOTIFICATION_ID, buildNotification())
        // 刚出来时先自然打一个招呼，再平滑进入待机呼吸
        playSceneAction(PetActionType.GREETING, durationMs = 3_400L)
        startAutonomousLoop()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP_PET) {
            prefs.petWantedRunning = false
            PetKeepAlive.cancelRevive(this)
            stopSelf()
            return START_NOT_STICKY
        }
        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (overlayView == null) showOverlay()
        if (intent?.action == ACTION_PLAY_POSE) {
            val poseName = intent.getStringExtra(EXTRA_POSE_NAME)
            val target = PetActionType.entries.firstOrNull { it.name == poseName }
            if (target != null) {
                undockFromSidebar()
                playSceneAction(target, durationMs = (target.cycleDurationMs * 2L).coerceAtLeast(6_000L))
            }
        } else if (intent?.action == ACTION_SHOW_DEMO_MESSAGE) {
            showReminderMessageBox(preferTodo = true)
        }
        return START_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
        // 参考轻记待办防划掉后台机制：用户划掉最近任务后 1.2 秒自动拉起复活
        if (prefs.keepAliveEnabled && prefs.petWantedRunning && !prefs.isHiddenNow) {
            PetKeepAlive.scheduleRevive(this, 1_200L)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        isRunning = false
        snapJob?.cancel()
        overlayView?.let { try { windowManager.removeView(it) } catch (_: Exception) {} }
        overlayView = null
        lifecycleOwner?.handleDestroy()
        scope.coroutineContext[Job]?.cancel()
        super.onDestroy()
    }

    private fun resetRestTimer(customDelayMs: Long? = null) {
        val mins = prefs.restIntervalMinutes
        lastConfiguredRestMin = mins
        nextRestReminderAt = when {
            customDelayMs != null -> System.currentTimeMillis() + customDelayMs
            mins <= 0 -> 0L
            else -> System.currentTimeMillis() + mins * 60_000L
        }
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
            .setContentTitle("轻记宠物 · 红熊猫团团后台守护中")
            .setContentText("空闲自动躲在边栏，有待办与休息提醒会探头通知")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentIntent(openApp)
            .addAction(Notification.Action.Builder(null, "停止宠物", stopIntent).build())
            .setOngoing(true)
            .build()
    }

    // ---------- 自主场景动作调度（全程慢节奏平滑切换，绝无瞬移与硬切）----------

    private fun startAutonomousLoop() {
        scope.launch {
            var nextAutoSwitchAt = System.currentTimeMillis() + 9_500L
            var autoStep = 0
            while (true) {
                delay(250)
                val now = System.currentTimeMillis()
                val cfgRest = prefs.restIntervalMinutes
                if (cfgRest != lastConfiguredRestMin) {
                    resetRestTimer()
                }

                // 0) 到点自动从边栏探头，弹出休息提醒消息框并播放喝水动画
                if (nextRestReminderAt > 0L && now >= nextRestReminderAt &&
                    !uiState.showCommandPanel && !uiState.showMenu && uiState.messageCard == null
                ) {
                    resetRestTimer()
                    showRestReminderCard(cfgRest.coerceAtLeast(30))
                    continue
                }

                val busy = isDragging || uiState.showCommandPanel || uiState.showMenu || uiState.messageCard != null
                if (busy) continue

                val idleFor = now - lastInteractMillis

                // 0.5) 空闲超过 12 秒自动躲进屏幕左右边栏，免得挡住空间
                val canAutoDock = prefs.autoEdgeHide &&
                    !uiState.isDockedToEdge &&
                    uiState.bubbleText == null &&
                    now >= actionHoldUntilMillis &&
                    idleFor > IDLE_TO_DOCK_MS
                if (canAutoDock) {
                    dockToSidebar()
                }

                // 1) 正在播放显式场景动作（如打招呼、伸懒腰、思考、提醒待办、庆祝）时保持稳定
                if (now < actionHoldUntilMillis) continue

                // 2) 超过 35 秒无交互，平滑过渡进入睡觉/打盹
                if (idleFor > IDLE_TO_SLEEP_MS) {
                    if (uiState.action != PetActionType.SLEEPING) {
                        uiState = uiState.copy(action = PetActionType.SLEEPING)
                    }
                    continue
                }

                // 3) 显式动作结束后回到待机呼吸，再按慢节奏轮换日常自然小动作
                if (now >= nextAutoSwitchAt) {
                    val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
                    val isLateNight = hour >= 22 || hour < 6
                    val schedule = if (isLateNight) {
                        listOf(
                            PetActionType.IDLE_BREATHE,
                            PetActionType.TIRED,
                            PetActionType.IDLE_BREATHE,
                            PetActionType.DRINK_WATER,
                            PetActionType.TIRED,
                        )
                    } else {
                        listOf(
                            PetActionType.IDLE_BREATHE,
                            PetActionType.TYPING,
                            PetActionType.IDLE_BREATHE,
                            PetActionType.PHONE_PLAY,
                            PetActionType.IDLE_BREATHE,
                            PetActionType.WALKING,
                            PetActionType.DRINK_WATER,
                        )
                    }
                    val nextAction = schedule[autoStep % schedule.size]
                    autoStep++
                    uiState = uiState.copy(action = nextAction)
                    // 每个自主动作完整走完 2 个自然循环，再温和切回待机
                    nextAutoSwitchAt = now + (nextAction.cycleDurationMs * 2L).coerceIn(7_500L, 11_000L)
                }
            }
        }
    }

    /** 触发一个带场景时长的平滑动作（持续期间不被自主循环打断）。 */
    private fun playSceneAction(action: PetActionType, durationMs: Long) {
        lastInteractMillis = System.currentTimeMillis()
        actionHoldUntilMillis = System.currentTimeMillis() + durationMs
        if (uiState.action != action) {
            uiState = uiState.copy(action = action)
        }
    }

    /** 互动唤醒：如果正在睡觉，先温柔伸个懒腰再坐好；否则刷新活跃时间。 */
    private fun wakeIfSleeping(): Boolean {
        val wasSleeping = uiState.action == PetActionType.SLEEPING
        lastInteractMillis = System.currentTimeMillis()
        if (wasSleeping) {
            playSceneAction(PetActionType.STRETCH, durationMs = PetActionType.STRETCH.cycleDurationMs.toLong())
        }
        return wasSleeping
    }

    /** 根据用户输入文字与执行结果，智能匹配最贴合的场景动作。 */
    private fun matchSceneAction(input: String, actionId: String?): PetActionType {
        return when {
            actionId == "qingji_new" || actionId == "qingji_today" -> PetActionType.REMIND_TODO
            "你好" in input || "哈喽" in input || "早安" in input || "在吗" in input -> PetActionType.GREETING
            "喝水" in input || "口渴" in input || "倒水" in input -> PetActionType.DRINK_WATER
            "可爱" in input || "好萌" in input || "害羞" in input || "摸摸" in input -> PetActionType.SHY_COVER
            "累" in input || "困" in input || "熬夜" in input || "加班" in input -> PetActionType.TIRED
            "晚安" in input || "睡觉" in input || "打盹" in input -> PetActionType.SLEEPING
            "伸懒腰" in input || "醒醒" in input -> PetActionType.STRETCH
            "走路" in input || "散步" in input || "走两步" in input -> PetActionType.WALKING
            "玩手机" in input || "刷手机" in input -> PetActionType.PHONE_PLAY
            "打字" in input || "工作" in input || "办公" in input -> PetActionType.TYPING
            "完成" in input || "搞定" in input || "庆祝" in input -> PetActionType.CELEBRATE
            "提醒" in input || "待办" in input || "日程" in input -> PetActionType.REMIND_TODO
            "谢谢" in input || "棒" in input || "开心" in input -> PetActionType.HAPPY
            actionId != null -> PetActionType.CELEBRATE
            else -> PetActionType.HAPPY
        }
    }

    private fun showRestReminderCard(minutes: Int) {
        lastInteractMillis = System.currentTimeMillis()
        undockFromSidebar()
        playSceneAction(PetActionType.DRINK_WATER, durationMs = 10_000L)
        uiState = uiState.copy(
            showCommandPanel = false,
            showMenu = false,
            bubbleText = null,
            messageCard = PetMessageCard(
                category = MessageCategory.REST_REMINDER,
                badge = "休息提醒",
                title = "该休息一下啦",
                body = "已经专注 $minutes 分钟啦，起身伸个懒腰、喝口温水、眺望远处 20 秒吧～",
                primaryLabel = "知道了",
                secondaryLabel = "推迟 10 分钟",
            ),
        )
    }

    private fun showReminderMessageBox(preferTodo: Boolean = true) {
        lastInteractMillis = System.currentTimeMillis()
        undockFromSidebar()
        playSceneAction(PetActionType.REMIND_TODO, durationMs = 10_000L)
        val todos = prefs.getRecentTodos()
        val card = if (preferTodo && todos.isNotEmpty()) {
            val preview = todos.take(3).joinToString("\n") { "· $it" }
            PetMessageCard(
                category = MessageCategory.TODO_REMINDER,
                badge = "待办提醒",
                title = "团团帮你记着这些事",
                body = preview,
                primaryLabel = "打开轻记待办",
                secondaryLabel = "知道了",
            )
        } else {
            val restMin = prefs.restIntervalMinutes
            val restTip = if (restMin > 0) "每 $restMin 分钟会探头提醒你喝水休息" else "可在设置中开启定时休息提醒"
            PetMessageCard(
                category = MessageCategory.TODO_REMINDER,
                badge = "待办 & 休息提醒",
                title = "消息框已就绪",
                body = "点我直接说“明天早上9点开会”，我会把待办记在这里并直达轻记待办。\n$restTip～",
                primaryLabel = "打开轻记待办",
                secondaryLabel = "知道了",
            )
        }
        uiState = uiState.copy(
            showMenu = false,
            showCommandPanel = false,
            bubbleText = null,
            messageCard = card,
        )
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
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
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
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
        } else {
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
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

    /** 躲进屏幕左/右边栏（缩进 ~62%，只露出一角，不挡屏幕空间）。 */
    private fun dockToSidebar() {
        if (overlayView == null) return
        val width = resources.displayMetrics.widthPixels
        val petPx = dpToPx(petSizeDp + 8)
        val isLeft = windowX + petPx / 2 < width / 2
        val side = if (isLeft) -1 else 1
        val hiddenOffset = (petPx * 0.62f).toInt()
        val targetX = if (isLeft) -hiddenOffset else (width - petPx + hiddenOffset)
        uiState = uiState.copy(isDockedToEdge = true, dockSide = side)
        smoothMoveX(targetX, savePrefs = false)
    }

    /** 从边栏丝滑探头回到完整显示位置。 */
    private fun undockFromSidebar() {
        if (!uiState.isDockedToEdge) return
        val width = resources.displayMetrics.widthPixels
        val marginPx = dpToPx(8)
        val petPx = dpToPx(petSizeDp + 8)
        val targetX = if (uiState.dockSide < 0) marginPx else (width - petPx - marginPx).coerceAtLeast(marginPx)
        uiState = uiState.copy(isDockedToEdge = false)
        smoothMoveX(targetX, savePrefs = true)
    }

    /** 松手后基于真实时间做 420ms 缓入缓出平滑贴边（绝无瞬移）。 */
    private fun snapToEdge() {
        val width = resources.displayMetrics.widthPixels
        val marginPx = dpToPx(8)
        val petPx = dpToPx(petSizeDp + 8)
        val isLeft = windowX + petPx / 2 < width / 2
        val targetX = if (isLeft) marginPx else (width - petPx - marginPx).coerceAtLeast(marginPx)
        uiState = uiState.copy(isDockedToEdge = false, dockSide = if (isLeft) -1 else 1)
        smoothMoveX(targetX, savePrefs = true)
    }

    private fun smoothMoveX(targetX: Int, savePrefs: Boolean) {
        val startX = windowX
        snapJob?.cancel()
        snapJob = scope.launch {
            val durationMs = 420f
            val startTime = SystemClock.uptimeMillis()
            while (true) {
                val elapsed = (SystemClock.uptimeMillis() - startTime).toFloat()
                val t = (elapsed / durationMs).coerceIn(0f, 1f)
                val eased = t * t * t * (t * (t * 6f - 15f) + 10f)
                windowX = (startX + (targetX - startX) * eased).toInt()
                params.x = windowX
                overlayView?.let { try { windowManager.updateViewLayout(it, params) } catch (_: Exception) {} }
                if (t >= 1f) break
                delay(16)
            }
            windowX = targetX
            params.x = windowX
            overlayView?.let { try { windowManager.updateViewLayout(it, params) } catch (_: Exception) {} }
            if (savePrefs) {
                prefs.lastX = windowX
                prefs.lastY = windowY
            }
        }
    }

    private fun dpToPx(dp: Int): Int =
        (dp * resources.displayMetrics.density).toInt()

    // ---------- 指令执行：AiBridge -> ActionRouter ----------

    private fun runCommand(text: String) {
        val input = text.trim()
        if (input.isEmpty()) return
        lastInteractMillis = System.currentTimeMillis()
        val isLlm = prefs.aiBridgeKind == AiBridgeFactory.REMOTE && prefs.llmApiKey.isNotBlank()
        // 思考场景：托下巴看向斜上方
        playSceneAction(PetActionType.THINKING, durationMs = 15_000L)
        uiState = uiState.copy(
            showCommandPanel = false,
            bubbleText = if (isLlm) "团团正在思考..." else "让我想想...",
        )
        updateFocusable(false)

        scope.launch {
            if (!isLlm) delay(520)
            val bridge = AiBridgeFactory.create(prefs, repository)
            val response = bridge.handleCommand(input)
            val action = response.action
            if (action == null) {
                val matchedPose = matchSceneAction(input, null)
                val holdMs = if (matchedPose == PetActionType.SLEEPING) 10_000L else (matchedPose.cycleDurationMs * 1.4f).toLong()
                playSceneAction(matchedPose, durationMs = holdMs)
                uiState = uiState.copy(
                    bubbleText = response.reply ?: "没听懂，可以说“明天早上9点开会”或接入大模型 AI～",
                )
                delay(4000)
                uiState = uiState.copy(bubbleText = null)
                return@launch
            }
            val extractedTodo = action.extras["text"]?.takeIf { it.isNotBlank() }
            if (action.actionId == "qingji_new" && extractedTodo != null) {
                prefs.addRecentTodo(extractedTodo)
            }
            val ok = ActionRouter.route(this@PetFloatingService, action)
            val reply = when {
                !ok -> "打不开「${action.title}」"
                !response.reply.isNullOrBlank() -> response.reply
                action.actionId == "qingji_new" && extractedTodo != null ->
                    "已打开轻记待办，并复制「$extractedTodo」"
                else -> "好嘞，正在打开「${action.title}」"
            }
            val resultPose = if (ok) matchSceneAction(input, action.actionId) else PetActionType.TIRED
            playSceneAction(resultPose, durationMs = (resultPose.cycleDurationMs * 1.3f).toLong())
            uiState = uiState.copy(bubbleText = reply)
            delay(3800)
            uiState = uiState.copy(bubbleText = null)
        }
    }

    private fun runQuickAction(action: PetAction) {
        lastInteractMillis = System.currentTimeMillis()
        val ok = ActionRouter.route(this, action)
        val resultPose = when {
            !ok -> PetActionType.TIRED
            action.actionId.startsWith("qingji") -> PetActionType.REMIND_TODO
            else -> PetActionType.CELEBRATE
        }
        playSceneAction(resultPose, durationMs = (resultPose.cycleDurationMs * 1.2f).toLong())
        uiState = uiState.copy(
            bubbleText = if (ok) "好嘞，正在打开「${action.title}」" else "打不开「${action.title}」",
            showCommandPanel = false,
        )
        updateFocusable(false)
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
        val align = if (state.dockSide < 0) Alignment.Start else Alignment.End
        Column(
            horizontalAlignment = align,
            modifier = Modifier.padding(4.dp),
        ) {
            // Apple 极简悬浮消息框（待办提醒 / 休息提醒）
            state.messageCard?.let { card ->
                PetMessageCardView(
                    card = card,
                    onPrimary = {
                        if (card.category == MessageCategory.TODO_REMINDER) {
                            val act = repository.findById("qingji_today")
                                ?: PetAction("qingji_today", "今日清单", "com.qingji.todo")
                            ActionRouter.route(this@PetFloatingService, act)
                        }
                        lastInteractMillis = System.currentTimeMillis()
                        uiState = uiState.copy(messageCard = null)
                    },
                    onSecondary = {
                        lastInteractMillis = System.currentTimeMillis()
                        if (card.category == MessageCategory.REST_REMINDER) {
                            resetRestTimer(customDelayMs = 10 * 60_000L)
                            uiState = uiState.copy(messageCard = null, bubbleText = "好嘞，10 分钟后再提醒你休息～")
                            scope.launch {
                                delay(2600)
                                uiState = uiState.copy(bubbleText = null)
                            }
                        } else {
                            uiState = uiState.copy(messageCard = null)
                        }
                    },
                )
                Spacer(Modifier.height(8.dp))
            }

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

            // 长按上下文菜单（支持直接选择 14 套场景动作）
            if (state.showMenu) {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = OverlayGlassWhite,
                    shadowElevation = 14.dp,
                    modifier = Modifier
                        .width(248.dp)
                        .border(0.5.dp, OverlayBorder, RoundedCornerShape(18.dp)),
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                            Text(
                                text = "切换动作（14 套真实循环）",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                color = OverlayTextSecondary,
                            )
                            Spacer(Modifier.height(8.dp))
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                            ) {
                                PetActionType.entries.forEach { act ->
                                    val selected = state.action == act
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(if (selected) OverlayBlue else OverlayChipBg)
                                            .clickable {
                                                playSceneAction(act, durationMs = (act.cycleDurationMs * 3L).coerceAtLeast(10_000L))
                                                uiState = uiState.copy(
                                                    showMenu = false,
                                                    bubbleText = "${act.label} · ${act.scene}",
                                                )
                                                scope.launch {
                                                    delay(2600)
                                                    uiState = uiState.copy(bubbleText = null)
                                                }
                                            }
                                            .padding(horizontal = 10.dp, vertical = 6.dp),
                                    ) {
                                        Text(
                                            text = act.label,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Medium,
                                            color = if (selected) Color.White else OverlayTextPrimary,
                                        )
                                    }
                                }
                            }
                        }
                        HorizontalDivider(thickness = 0.5.dp, color = OverlayDivider)
                        OverlayMenuItem("查看待办 / 休息消息") {
                            showReminderMessageBox(preferTodo = true)
                        }
                        HorizontalDivider(thickness = 0.5.dp, color = OverlayDivider)
                        OverlayMenuItem(if (state.isDockedToEdge) "从边栏出来玩" else "躲到边栏里") {
                            uiState = uiState.copy(showMenu = false)
                            if (state.isDockedToEdge) undockFromSidebar() else dockToSidebar()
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
                            prefs.petWantedRunning = false
                            PetKeepAlive.cancelRevive(this@PetFloatingService)
                            prefs.hiddenUntilMillis = System.currentTimeMillis() + 60 * 60 * 1000L
                            stopSelf()
                        }
                        HorizontalDivider(thickness = 0.5.dp, color = OverlayDivider)
                        OverlayMenuItem("指令设置 / 动作预览") {
                            uiState = uiState.copy(showMenu = false)
                            startActivity(Intent(this@PetFloatingService, MainActivity::class.java).apply {
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                putExtra(MainActivity.EXTRA_SHOW_ACTIONS, true)
                            })
                        }
                        HorizontalDivider(thickness = 0.5.dp, color = OverlayDivider)
                        OverlayMenuItem("退出宠物", destructive = true) {
                            prefs.petWantedRunning = false
                            PetKeepAlive.cancelRevive(this@PetFloatingService)
                            stopSelf()
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
            }

            // 红熊猫本体：拖动（带 3D 倾斜）+ 单击 / 双击 / 长按（躲边栏时半透明轻靠，点一下立即丝滑探头）
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(petSizeDp.dp)
                    .alpha(if (state.isDockedToEdge) 0.88f else 1f)
                    .pointerInput(Unit) {
                        detectDragGestures(
                            onDragStart = {
                                isDragging = true
                                if (uiState.isDockedToEdge) {
                                    uiState = uiState.copy(isDockedToEdge = false)
                                }
                                wakeIfSleeping()
                            },
                            onDragEnd = {
                                isDragging = false
                                uiState = uiState.copy(dragTilt = 0f)
                                snapToEdge()
                            },
                            onDragCancel = {
                                isDragging = false
                                uiState = uiState.copy(dragTilt = 0f)
                                snapToEdge()
                            },
                        ) { change, dragAmount ->
                            change.consume()
                            val tilt = (dragAmount.x / 20f).coerceIn(-1f, 1f)
                            if (uiState.dragTilt != tilt) {
                                uiState = uiState.copy(dragTilt = tilt)
                            }
                            moveWindow(dragAmount.x.toInt(), dragAmount.y.toInt())
                        }
                    }
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onTap = {
                                val woke = wakeIfSleeping()
                                if (uiState.isDockedToEdge) {
                                    undockFromSidebar()
                                    if (!woke) playSceneAction(PetActionType.GREETING, durationMs = 3_200L)
                                    return@detectTapGestures
                                }
                                if (!woke) {
                                    playSceneAction(PetActionType.GREETING, durationMs = 3_200L)
                                }
                                uiState = uiState.copy(
                                    showCommandPanel = true,
                                    showMenu = false,
                                    messageCard = null,
                                    bubbleText = null,
                                )
                                updateFocusable(true)
                            },
                            onDoubleTap = {
                                lastInteractMillis = System.currentTimeMillis()
                                undockFromSidebar()
                                playSceneAction(PetActionType.REMIND_TODO, durationMs = 3_600L)
                                val action = repository.findById("qingji_today")
                                    ?: PetAction("qingji_today", "今日清单", "com.qingji.todo")
                                val ok = ActionRouter.route(this@PetFloatingService, action)
                                uiState = uiState.copy(
                                    bubbleText = if (ok) "记得看看今日待办哦～" else "没有安装轻记待办",
                                )
                                scope.launch {
                                    delay(3000)
                                    uiState = uiState.copy(bubbleText = null)
                                }
                            },
                            onLongPress = {
                                wakeIfSleeping()
                                undockFromSidebar()
                                uiState = uiState.copy(showMenu = true, showCommandPanel = false, messageCard = null)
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
    private fun PetMessageCardView(
        card: PetMessageCard,
        onPrimary: () -> Unit,
        onSecondary: () -> Unit,
    ) {
        val (badgeBg, badgeColor) = when (card.category) {
            MessageCategory.TODO_REMINDER -> OverlayBlueBg to OverlayBlue
            MessageCategory.REST_REMINDER -> OverlayOrangeBg to OverlayOrange
            MessageCategory.TIP -> OverlayGreenBg to OverlayGreen
        }
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = OverlayGlassWhite,
            shadowElevation = 14.dp,
            modifier = Modifier
                .width(276.dp)
                .border(0.5.dp, OverlayBorder, RoundedCornerShape(20.dp)),
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(badgeBg)
                            .padding(horizontal = 9.dp, vertical = 3.dp),
                    ) {
                        Text(
                            text = card.badge,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = badgeColor,
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    Text(
                        text = "关闭",
                        fontSize = 12.sp,
                        color = OverlayTextSecondary,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable(onClick = onSecondary)
                            .padding(horizontal = 4.dp, vertical = 2.dp),
                    )
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    text = card.title,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = OverlayTextPrimary,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = card.body,
                    fontSize = 13.sp,
                    lineHeight = 19.sp,
                    color = OverlayTextPrimary.copy(alpha = 0.82f),
                )
                Spacer(Modifier.height(12.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Button(
                        onClick = onPrimary,
                        shape = RoundedCornerShape(11.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = badgeColor,
                            contentColor = Color.White,
                        ),
                        elevation = ButtonDefaults.buttonElevation(defaultElevation = 0.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(36.dp),
                    ) {
                        Text(card.primaryLabel, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                    card.secondaryLabel?.let { sec ->
                        Button(
                            onClick = onSecondary,
                            shape = RoundedCornerShape(11.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = OverlayChipBg,
                                contentColor = OverlayTextPrimary,
                            ),
                            elevation = ButtonDefaults.buttonElevation(defaultElevation = 0.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(36.dp),
                        ) {
                            Text(sec, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                }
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
