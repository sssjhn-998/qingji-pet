package com.qingji.pet

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/**
 * ============================================================
 * Muse（Jolly）风格 2.5D 真实骨骼形变引擎（60/120fps，原图形象零改动）
 * ------------------------------------------------------------
 * 核心原则：
 *  1. 全程生命感：2.6s 缓慢呼吸（上下约 2.3%，毛发轮廓微动）、每 3.6~4.4s 自然眨眼（闭眼 0.15s）、
 *     耳朵偶发轻抖、头部小幅微倾、尾巴缓慢轻摆。
 *  2. 全连续轨迹：全部动作由连续帧时钟驱动，缓入缓出（smootherStep），绝无瞬移与跳切。
 *  3. 真实物理：蓄力下蹲 -> 拉长上挺 -> 落地微压回弹 -> 停顿稳住（不连环弹簧跳）。
 *  4. 0.75~0.85s 动作间丝滑渐变：任意两动作切换时同步插值骨骼姿态与三态底图权重，
 *     进入睡觉时先闭眼低头、身体柔和收拢、笔记本缓缓压低合上，绝不硬切。
 *  5. 零廉价贴纸特效：不画任何菱形、闪光、爱心或漂浮圆点（仅保留睡觉时的淡雅 zZ）。
 *  6. 自然融入雪山背景：解码后做去白边羽化处理 + 脚下双层柔和接触投影（与雪山左上主光一致）。
 *  7. 14 套独立无缝循环动作，首尾姿态一致。
 * ============================================================
 */
private const val MESH_COLS = 16
private const val MESH_ROWS = 16
private const val TWO_PI = (2.0 * PI).toFloat()

private data class PoseParams(
    val bodyLiftY: Float = 0f,       // 负值上抬，正值下蹲（比例）
    val bodyShiftX: Float = 0f,      // 水平重心微移（比例）
    val scaleX: Float = 1f,          // 真实 squash & stretch
    val scaleY: Float = 1f,
    val bodyTiltZ: Float = 0f,       // 整体轻微侧倾（度）
    val headYaw: Float = 0f,         // 头部 2.5D 左右转 (-1..1)
    val headPitch: Float = 0f,       // 头部 2.5D 上下点 (-1..1，正值低头)
    val headRoll: Float = 0f,        // 头部歪头弧度
    val eyeClose: Float = 0f,        // 0 睁眼 .. 1 闭眼
    val eyeSmile: Float = 0f,        // 0..1 笑弯眼
    val eyeHalf: Float = 0f,         // 0..1 疲惫半闭眼
    val earTwitchL: Float = 0f,
    val earTwitchR: Float = 0f,
    val earDroop: Float = 0f,        // 0..1 耳朵耷拉
    val leftPawDx: Float = 0f,
    val leftPawDy: Float = 0f,
    val rightPawDx: Float = 0f,
    val rightPawDy: Float = 0f,
    val thumbSwipeDy: Float = 0f,    // 玩手机时拇指轻滑
    val tailAmp: Float = 0.015f,     // 尾巴轻摆幅度
    val tailSpeed: Float = 1f,
    val breathScale: Float = 1f,     // 呼吸深浅倍率
    val yawnAmount: Float = 0f,      // 0..1 打哈欠
    val lickAmount: Float = 0f,      // 0..1 喝水后轻舔嘴角
    val cupAlpha: Float = 0f,        // 0..1 喝水小杯子可见度
    val cupLiftY: Float = 0f,        // 喝水杯子跟随手部抬起
    val sleepZAlpha: Float = 0f,     // 0..1 睡觉淡雅 zZ
    val laptopClose: Float = 0f,     // 0..1 待机切睡觉时的笔记本合拢微动
    val shadowShiftX: Float = 0f,
)

@Composable
fun PetAvatar(state: PetUiState, size: Dp, modifier: Modifier = Modifier) {
    val context = LocalContext.current

    // 预解码三态原图并做轻量去白边柔化，使毛发边缘自然融进雪山背景（原图形象不变）
    val idleBmp = remember { decodeAndRefineBitmap(context.resources, R.drawable.panda_idle) }
    val happyBmp = remember { decodeAndRefineBitmap(context.resources, R.drawable.panda_happy) }
    val sleepBmp = remember { decodeAndRefineBitmap(context.resources, R.drawable.panda_sleeping) }

    // 复用顶点网格与画笔，确保 60/120fps 渲染零 GC
    val vertsA = remember { FloatArray((MESH_COLS + 1) * (MESH_ROWS + 1) * 2) }
    val vertsB = remember { FloatArray((MESH_COLS + 1) * (MESH_ROWS + 1) * 2) }
    val meshPaint = remember { Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG) }
    val eyelidStrokePaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            color = android.graphics.Color.rgb(54, 26, 15)
        }
    }
    val eyelidFillPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = android.graphics.Color.rgb(172, 84, 42)
        }
    }
    val mouthPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = android.graphics.Color.rgb(122, 46, 42)
        }
    }
    val tonguePaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = android.graphics.Color.rgb(228, 128, 122)
        }
    }
    val cupBodyPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = android.graphics.Color.rgb(245, 236, 224)
        }
    }
    val cupShadePaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = android.graphics.Color.rgb(218, 203, 186)
        }
    }
    val cupRimPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = android.graphics.Color.rgb(184, 156, 132)
        }
    }
    val reusablePath = remember { Path() }
    val reusableRect = remember { RectF() }

    // 拖动倾斜的平滑阻尼
    val smoothDragTilt by animateFloatAsState(
        targetValue = state.dragTilt.coerceIn(-1f, 1f),
        animationSpec = spring(Spring.DampingRatioNoBouncy, Spring.StiffnessLow),
        label = "drag_tilt",
    )

    // 动作切换状态机（支持任意 14 动作之间 0.75~0.85 秒平滑过渡）
    var currentAction by remember { mutableStateOf(state.action) }
    var previousAction by remember { mutableStateOf(state.action) }
    var transitionProgress by remember { mutableFloatStateOf(1f) }
    var transitionDurationSec by remember { mutableFloatStateOf(0.75f) }
    var elapsedSec by remember { mutableFloatStateOf(0f) }
    var currCycleSec by remember { mutableFloatStateOf(0f) }
    var prevCycleSec by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(state.action) {
        if (state.action != currentAction) {
            previousAction = currentAction
            prevCycleSec = currCycleSec
            currentAction = state.action
            currCycleSec = 0f
            transitionProgress = 0f
            // 涉及睡觉或不同底图切换时用 0.85s 慢过渡，同底图动作间用 0.70s 过渡
            transitionDurationSec = if (
                previousAction.baseMood != currentAction.baseMood ||
                currentAction == PetActionType.SLEEPING ||
                previousAction == PetActionType.SLEEPING
            ) 0.85f else 0.70f
        }
    }

    // 统一 60/120fps 连续物理帧时钟（永不静止，零跳帧）
    LaunchedEffect(Unit) {
        var lastNanos = 0L
        while (true) {
            withFrameNanos { frameNanos ->
                if (lastNanos == 0L) {
                    lastNanos = frameNanos
                    return@withFrameNanos
                }
                val dt = ((frameNanos - lastNanos) / 1_000_000_000f).coerceIn(0f, 0.05f)
                lastNanos = frameNanos
                elapsedSec += dt
                currCycleSec += dt
                if (transitionProgress < 1f) {
                    prevCycleSec += dt
                    transitionProgress = (transitionProgress + dt / transitionDurationSec).coerceAtMost(1f)
                }
            }
        }
    }

    // 1) 计算通用基础生命感（呼吸 2.6s 周期、每 3.6~4.4s 眨眼 0.15s、耳朵偶发轻抖）
    val currPhase = (currCycleSec / (currentAction.cycleDurationMs / 1000f)) % 1f
    val prevPhase = (prevCycleSec / (previousAction.cycleDurationMs / 1000f)) % 1f
    val blend = smootherStep(0f, 1f, transitionProgress)

    val currPoseRaw = evaluateActionPose(currentAction, currPhase)
    val prevPoseRaw = if (blend < 0.999f) evaluateActionPose(previousAction, prevPhase) else currPoseRaw
    var pose = if (blend < 0.999f) lerpPose(prevPoseRaw, currPoseRaw, blend) else currPoseRaw

    // 特别打磨：清醒 -> 睡觉的慢过渡前半段先缓缓闭眼、低头并让笔记本微压合拢
    val enteringSleep = previousAction.baseMood != PetMood.SLEEPING && currentAction.baseMood == PetMood.SLEEPING && blend < 0.999f
    if (enteringSleep) {
        val earlyClose = smoothStep(0.05f, 0.45f, blend)
        val curlEase = smoothStep(0.15f, 0.85f, blend)
        pose = pose.copy(
            eyeClose = max(pose.eyeClose, earlyClose),
            headPitch = pose.headPitch + curlEase * 0.24f,
            bodyLiftY = pose.bodyLiftY + curlEase * 0.022f,
            laptopClose = curlEase,
        )
    }

    // 全程柔和呼吸：清醒 2.6s 周期（约 2.3% 上下起伏），睡觉 4.2s 缓慢深呼吸
    val sleepWeight = moodWeight(PetMood.SLEEPING, previousAction.baseMood, currentAction.baseMood, blend)
    val happyWeight = moodWeight(PetMood.HAPPY, previousAction.baseMood, currentAction.baseMood, blend)
    val idleWeight = moodWeight(PetMood.IDLE, previousAction.baseMood, currentAction.baseMood, blend)

    val breathPeriod = lerp(2.6f, 4.2f, sleepWeight)
    val breathSin = sin(elapsedSec * TWO_PI / breathPeriod)
    val tailPhase = elapsedSec * TWO_PI / 2.9f * pose.tailSpeed

    // 自然眨眼：交替 3.8s 与 4.5s 间隔，每次闭眼 0.15s（缓入缓出）
    val blinkCycleLen = 8.3f
    val blinkT = elapsedSec % blinkCycleLen
    val autoBlink = max(
        blinkPulse(blinkT, center = 1.6f, halfWidth = 0.085f),
        blinkPulse(blinkT, center = 5.6f, halfWidth = 0.085f),
    )

    // 耳朵偶发轻抖（每 ~5.1s 轻颤一次，幅度极克制）
    val earAutoL = microEarTwitch(elapsedSec, period = 5.1f, triggerAt = 2.4f)
    val earAutoR = microEarTwitch(elapsedSec, period = 6.3f, triggerAt = 4.2f)

    // 叠加通用生命层
    val finalEyeClose = (max(pose.eyeClose, autoBlink * (1f - sleepWeight) * (1f - pose.eyeSmile * 0.7f))).coerceIn(0f, 1f)
    val finalHeadYaw = (pose.headYaw + smoothDragTilt * 0.55f).coerceIn(-0.95f, 0.95f)
    val finalHeadPitch = (pose.headPitch + breathSin * 0.045f * (1f - sleepWeight)).coerceIn(-0.7f, 0.75f)
    val finalHeadRoll = pose.headRoll + smoothDragTilt * 0.09f
    val finalEarL = pose.earTwitchL + earAutoL * (1f - sleepWeight)
    val finalEarR = pose.earTwitchR + earAutoR * (1f - sleepWeight)

    // 呼吸引起的身体整体极微起伏（约 2.2% ~ 2.5%）
    val breathLiftY = -breathSin * 0.0115f * pose.breathScale
    val breathScaleY = 1f + breathSin * 0.012f * pose.breathScale
    val breathScaleX = 1f - breathSin * 0.005f * pose.breathScale

    val totalLiftY = pose.bodyLiftY + breathLiftY
    val totalScaleX = pose.scaleX * breathScaleX
    val totalScaleY = pose.scaleY * breathScaleY

    // 脚下柔和接触阴影（略向右下方偏移，匹配雪山左上主光方向）
    val liftAmount = (-totalLiftY).coerceAtLeast(0f)
    val shadowScale = (1f - liftAmount * 1.8f + (1f - totalScaleY).coerceAtLeast(0f) * 0.5f).coerceIn(0.76f, 1.08f)
    val shadowAlpha = (0.20f * (1f - liftAmount * 2.4f)).coerceIn(0.08f, 0.22f)

    Box(modifier = modifier.size(size), contentAlignment = Alignment.Center) {
        // ---- 1. 脚下柔和双层接触投影（融进雪山背景，无生硬黑块）----
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .size(size * 0.68f * shadowScale, size * 0.11f * shadowScale)
                .offset(x = size * (0.025f + pose.bodyShiftX + pose.shadowShiftX), y = -size * 0.012f)
                .alpha(shadowAlpha * 0.65f)
                .background(
                    brush = Brush.radialGradient(
                        colors = listOf(Color(0x881A2433), Color(0x331A2433), Color.Transparent),
                    ),
                    shape = CircleShape,
                ),
        )
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .size(size * 0.48f * shadowScale, size * 0.068f * shadowScale)
                .offset(x = size * (0.018f + pose.bodyShiftX + pose.shadowShiftX), y = -size * 0.020f)
                .alpha(shadowAlpha)
                .background(
                    brush = Brush.radialGradient(
                        colors = listOf(Color(0xAA16202E), Color(0x4416202E), Color.Transparent),
                    ),
                    shape = CircleShape,
                ),
        )

        // ---- 2. 2.5D 骨骼网格实时渲染层（支持双图交叉渐变，绝不硬切）----
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    cameraDistance = 16f * density
                    translationX = size.toPx() * pose.bodyShiftX
                    translationY = size.toPx() * totalLiftY
                    scaleX = totalScaleX
                    scaleY = totalScaleY
                    rotationY = smoothDragTilt * 7f
                    rotationZ = pose.bodyTiltZ + smoothDragTilt * 4.5f
                    transformOrigin = TransformOrigin(0.5f, 0.88f)
                },
        ) {
            val w = this.size.width
            val h = this.size.height
            if (w <= 0f || h <= 0f) return@Canvas

            drawIntoCanvas { canvas ->
                val nc = canvas.nativeCanvas

                // 图层 A：待机坐姿（笔记本 + 手机）
                if (idleWeight > 0.01f && idleBmp != null) {
                    buildIdleMesh(
                        verts = vertsA,
                        w = w,
                        h = h,
                        pose = pose,
                        headYaw = finalHeadYaw,
                        headPitch = finalHeadPitch,
                        headRoll = finalHeadRoll,
                        eyeClose = finalEyeClose,
                        earL = finalEarL,
                        earR = finalEarR,
                        breathSin = breathSin,
                        tailPhase = tailPhase,
                    )
                    meshPaint.alpha = (idleWeight * 255f).toInt().coerceIn(0, 255)
                    nc.drawBitmapMesh(idleBmp, MESH_COLS, MESH_ROWS, vertsA, 0, null, 0, meshPaint)

                    // 跟随头部 3D 视差的柔和眼睑（眨眼 / 笑眼 / 疲惫半闭）
                    drawIdleEyesOverlay(
                        nc = nc,
                        path = reusablePath,
                        fillPaint = eyelidFillPaint,
                        strokePaint = eyelidStrokePaint,
                        w = w,
                        h = h,
                        headYaw = finalHeadYaw,
                        headPitch = finalHeadPitch,
                        headRoll = finalHeadRoll,
                        breathSin = breathSin,
                        eyeClose = finalEyeClose,
                        eyeSmile = pose.eyeSmile,
                        eyeHalf = pose.eyeHalf,
                        layerAlpha = idleWeight,
                    )

                    // 哈欠 / 喝水轻舔嘴角微表情
                    if (pose.yawnAmount > 0.03f || pose.lickAmount > 0.03f) {
                        drawIdleMouthOverlay(
                            nc = nc,
                            rect = reusableRect,
                            mouthPaint = mouthPaint,
                            tonguePaint = tonguePaint,
                            w = w,
                            h = h,
                            headYaw = finalHeadYaw,
                            headPitch = finalHeadPitch,
                            headRoll = finalHeadRoll,
                            breathSin = breathSin,
                            yawn = pose.yawnAmount,
                            lick = pose.lickAmount,
                            layerAlpha = idleWeight,
                        )
                    }

                    // 喝水场景：双爪间的极简暖色陶瓷小杯子（随双爪柔和抬起放下，光线左上到右下）
                    if (pose.cupAlpha > 0.02f) {
                        drawGentleCup(
                            nc = nc,
                            rect = reusableRect,
                            bodyPaint = cupBodyPaint,
                            shadePaint = cupShadePaint,
                            rimPaint = cupRimPaint,
                            w = w,
                            h = h,
                            cupLiftY = pose.cupLiftY,
                            breathSin = breathSin,
                            alpha = pose.cupAlpha * idleWeight,
                        )
                    }
                }

                // 图层 B：捧手机态（开心 / 玩手机）
                if (happyWeight > 0.01f && happyBmp != null) {
                    buildHappyMesh(
                        verts = vertsB,
                        w = w,
                        h = h,
                        pose = pose,
                        headYaw = finalHeadYaw,
                        headPitch = finalHeadPitch,
                        headRoll = finalHeadRoll,
                        eyeClose = finalEyeClose,
                        earL = finalEarL,
                        earR = finalEarR,
                        breathSin = breathSin,
                    )
                    meshPaint.alpha = (happyWeight * 255f).toInt().coerceIn(0, 255)
                    nc.drawBitmapMesh(happyBmp, MESH_COLS, MESH_ROWS, vertsB, 0, null, 0, meshPaint)

                    // 捧手机态自然眨眼与笑眼
                    if (finalEyeClose > 0.15f || pose.eyeSmile > 0.15f) {
                        drawHappyEyesOverlay(
                            nc = nc,
                            path = reusablePath,
                            fillPaint = eyelidFillPaint,
                            strokePaint = eyelidStrokePaint,
                            w = w,
                            h = h,
                            headYaw = finalHeadYaw,
                            headPitch = finalHeadPitch,
                            headRoll = finalHeadRoll,
                            breathSin = breathSin,
                            eyeClose = finalEyeClose,
                            eyeSmile = pose.eyeSmile,
                            layerAlpha = happyWeight,
                        )
                    }
                }

                // 图层 C：团身盖尾睡觉态（笔记本已合上）
                if (sleepWeight > 0.01f && sleepBmp != null) {
                    buildSleepMesh(
                        verts = vertsB,
                        w = w,
                        h = h,
                        breathSin = breathSin,
                        sleepProgress = sleepWeight,
                    )
                    meshPaint.alpha = (sleepWeight * 255f).toInt().coerceIn(0, 255)
                    nc.drawBitmapMesh(sleepBmp, MESH_COLS, MESH_ROWS, vertsB, 0, null, 0, meshPaint)
                }
            }
        }

        // ---- 3. 仅在睡觉时头顶极慢淡飘 zZ（删除一切闪光、星星、菱形、爱心、圆点贴纸）----
        if (pose.sleepZAlpha > 0.02f) {
            val zPhase1 = (elapsedSec * 0.24f) % 1f
            val zPhase2 = (zPhase1 + 0.50f) % 1f
            GentleSleepZ("z", zPhase1, size, 0.67f, 0.20f, 15, pose.sleepZAlpha * 0.72f)
            GentleSleepZ("Z", zPhase2, size, 0.76f, 0.16f, 12, pose.sleepZAlpha * 0.58f)
        }
    }
}

// =========================================================================
// 14 套 Muse 风格动作曲线定义（每套首尾完全无缝衔接，amplitude 克制自然）
// =========================================================================

private fun evaluateActionPose(action: PetActionType, p: Float): PoseParams {
    val wave = sin(p * TWO_PI)
    val halfCos = (1f - cos(p * TWO_PI)) * 0.5f // 0 -> 1 -> 0 平滑无缝包络

    return when (action) {
        // 1. 待机呼吸：坐在笔记本后，缓慢呼吸、眨眼、偶尔看一眼屏幕
        PetActionType.IDLE_BREATHE -> {
            val glance = bellEnvelope(p, 0.22f, 0.58f)
            PoseParams(
                headYaw = sin(p * TWO_PI) * 0.16f - glance * 0.10f,
                headPitch = glance * 0.10f,
                headRoll = sin(p * TWO_PI) * 0.028f,
                tailAmp = 0.012f,
                tailSpeed = 0.85f,
            )
        }

        // 2. 打招呼：抬起右爪轻轻挥两下，头微倾，眼睛弯一点，挥完慢慢放下
        PetActionType.GREETING -> {
            val lift = plateauEnvelope(p, 0.08f, 0.22f, 0.78f, 0.94f)
            val waveOsc = sin(((p - 0.22f) / 0.56f).coerceIn(0f, 1f) * 2f * TWO_PI) * lift
            PoseParams(
                headYaw = lift * 0.08f,
                headPitch = -lift * 0.06f,
                headRoll = lift * 0.075f + waveOsc * 0.018f,
                eyeSmile = lift * 0.58f,
                rightPawDy = -lift * 0.115f + abs(waveOsc) * 0.008f,
                rightPawDx = lift * 0.018f + waveOsc * 0.032f,
                tailAmp = 0.016f,
                tailSpeed = 1.05f,
            )
        }

        // 3. 开心：双爪捧手机低头看屏幕笑，身体轻微前后/左右晃，不跳起来
        PetActionType.HAPPY -> {
            PoseParams(
                bodyTiltZ = wave * 2.1f,
                bodyShiftX = wave * 0.008f,
                headYaw = wave * 0.16f,
                headPitch = 0.08f + halfCos * 0.06f,
                headRoll = wave * 0.045f,
                eyeSmile = 0.45f + halfCos * 0.20f,
                tailAmp = 0.018f,
                tailSpeed = 1.1f,
            )
        }

        // 4. 工作打字：双前爪在键盘上轻轻交替敲，头偶尔抬一下看一眼屏幕
        PetActionType.TYPING -> {
            val lookUp = bellEnvelope(p, 0.56f, 0.82f)
            val tapActive = (1f - lookUp * 0.85f)
            val tap = sin(p * 11f * TWO_PI) * tapActive
            PoseParams(
                headYaw = -0.08f + sin(p * TWO_PI) * 0.08f,
                headPitch = 0.22f * (1f - lookUp) - 0.05f * lookUp,
                headRoll = tap * 0.012f,
                leftPawDy = tap * 0.020f,
                leftPawDx = cos(p * 11f * TWO_PI) * 0.005f * tapActive,
                rightPawDy = -tap * 0.020f,
                rightPawDx = -cos(p * 11f * TWO_PI) * 0.005f * tapActive,
                tailAmp = 0.013f,
                tailSpeed = 0.95f,
            )
        }

        // 5. 玩手机：双爪捧手机，拇指轻滑屏幕，头跟着屏幕内容微微动
        PetActionType.PHONE_PLAY -> {
            val swipe1 = swipeCurve(p, 0.15f, 0.38f)
            val swipe2 = swipeCurve(p, 0.58f, 0.80f)
            val swipe = swipe1 + swipe2
            val reactNod = bellEnvelope(p, 0.36f, 0.54f) * 0.09f
            PoseParams(
                bodyTiltZ = sin(p * TWO_PI) * 1.1f,
                headYaw = sin(p * TWO_PI) * 0.14f,
                headPitch = 0.14f + reactNod,
                headRoll = sin(p * TWO_PI + 0.8f) * 0.035f,
                thumbSwipeDy = -swipe * 0.038f,
                tailAmp = 0.013f,
                tailSpeed = 0.9f,
            )
        }

        // 6. 思考：爪子托着下巴，眼睛看向斜上方，头慢慢转一下，耳朵抖一下
        PetActionType.THINKING -> {
            val hold = plateauEnvelope(p, 0.08f, 0.24f, 0.78f, 0.94f)
            val slowTurn = sin(((p - 0.20f) / 0.62f).coerceIn(0f, 1f) * PI.toFloat())
            val earFlick = bellEnvelope(p, 0.50f, 0.60f) * sin(p * 28f * TWO_PI) * 0.016f
            PoseParams(
                headYaw = hold * 0.30f + slowTurn * 0.14f,
                headPitch = -hold * 0.22f,
                headRoll = -hold * 0.075f,
                rightPawDy = -hold * 0.115f,
                rightPawDx = -hold * 0.055f,
                earTwitchR = earFlick,
                tailAmp = 0.010f,
                tailSpeed = 0.75f,
            )
        }

        // 7. 提醒待办：抬头看向用户，举起一只爪子示意“记得这件事”，点一下头
        PetActionType.REMIND_TODO -> {
            val raise = plateauEnvelope(p, 0.08f, 0.22f, 0.76f, 0.92f)
            val nod = bellEnvelope(p, 0.36f, 0.60f)
            PoseParams(
                headYaw = raise * 0.05f,
                headPitch = -raise * 0.15f + nod * 0.22f,
                headRoll = raise * 0.035f,
                rightPawDy = -raise * 0.125f,
                rightPawDx = raise * 0.015f,
                earTwitchL = nod * 0.010f,
                earTwitchR = nod * 0.010f,
                tailAmp = 0.014f,
                tailSpeed = 1.0f,
            )
        }

        // 8. 庆祝完成：先轻微下蹲蓄力 -> 双爪轻举上挺拉长、笑眼 -> 落地轻微下压回弹一次 -> 停住稳住
        PetActionType.CELEBRATE -> {
            var liftY = 0f
            var sx = 1f
            var sy = 1f
            var pawsUp = 0f
            var smile = 0f
            when {
                // 0.00..0.18 轻微下蹲蓄力 (squash)
                p < 0.18f -> {
                    val t = smootherStep(0f, 0.18f, p)
                    liftY = 0.020f * t
                    sx = 1f + 0.034f * t
                    sy = 1f - 0.042f * t
                }
                // 0.18..0.44 双爪轻轻举起、身体微微上挺拉长 (stretch)
                p < 0.44f -> {
                    val t = smootherStep(0.18f, 0.44f, p)
                    val arch = sin(t * PI.toFloat())
                    liftY = lerp(0.020f, -0.038f, arch) * (1f - t * 0.25f) - 0.012f * t
                    sx = 1f - 0.030f * arch
                    sy = 1f + 0.044f * arch
                    pawsUp = t
                    smile = t * 0.85f
                }
                // 0.44..0.60 落地轻微下压 (landing squash)
                p < 0.60f -> {
                    val t = smootherStep(0.44f, 0.60f, p)
                    liftY = lerp(-0.012f, 0.015f, t)
                    sx = lerp(1f, 1.028f, t)
                    sy = lerp(1f, 0.966f, t)
                    pawsUp = lerp(1f, 0.55f, t)
                    smile = 0.85f
                }
                // 0.60..0.72 单次回弹归位（绝不连续弹跳）
                p < 0.72f -> {
                    val t = smootherStep(0.60f, 0.72f, p)
                    liftY = lerp(0.015f, 0f, t)
                    sx = lerp(1.028f, 1f, t)
                    sy = lerp(0.966f, 1f, t)
                    pawsUp = lerp(0.55f, 0f, t)
                    smile = lerp(0.85f, 0.35f, t)
                }
                // 0.72..1.00 落地后稳住（约 0.9 秒，远大于 0.3 秒）
                else -> {
                    val t = smootherStep(0.72f, 0.92f, p)
                    smile = lerp(0.35f, 0f, t)
                }
            }
            PoseParams(
                bodyLiftY = liftY,
                scaleX = sx,
                scaleY = sy,
                headPitch = -pawsUp * 0.10f,
                eyeSmile = smile,
                leftPawDy = -pawsUp * 0.115f,
                leftPawDx = -pawsUp * 0.022f,
                rightPawDy = -pawsUp * 0.115f,
                rightPawDx = pawsUp * 0.022f,
                tailAmp = 0.018f,
                tailSpeed = 1.15f,
            )
        }

        // 9. 睡觉/打盹：更慢更深呼吸，头顶极淡飘起 zZ
        PetActionType.SLEEPING -> {
            PoseParams(
                eyeClose = 1f,
                breathScale = 1.35f,
                tailAmp = 0.008f,
                tailSpeed = 0.55f,
                sleepZAlpha = 1f,
                laptopClose = 1f,
            )
        }

        // 10. 伸懒腰：睡醒后慢慢伸展前爪、挺一下身子，打一个小哈欠，再慢慢坐好
        PetActionType.STRETCH -> {
            val stretch = plateauEnvelope(p, 0.10f, 0.34f, 0.68f, 0.92f)
            val yawn = bellEnvelope(p, 0.32f, 0.68f)
            PoseParams(
                bodyLiftY = -stretch * 0.018f,
                scaleX = 1f - stretch * 0.028f,
                scaleY = 1f + stretch * 0.048f,
                headPitch = -stretch * 0.16f,
                headRoll = sin(p * TWO_PI) * 0.03f,
                eyeClose = yawn * 0.72f,
                yawnAmount = yawn * 0.85f,
                leftPawDy = -stretch * 0.075f,
                leftPawDx = -stretch * 0.036f,
                rightPawDy = -stretch * 0.075f,
                rightPawDx = stretch * 0.036f,
                tailAmp = 0.015f,
                tailSpeed = 0.85f,
            )
        }

        // 11. 喝水：双爪捧杯子，低头喝一小口，放下杯子，舔一下嘴
        PetActionType.DRINK_WATER -> {
            val cupShow = plateauEnvelope(p, 0.06f, 0.18f, 0.68f, 0.80f)
            val sip = plateauEnvelope(p, 0.22f, 0.34f, 0.52f, 0.64f)
            val gulp = bellEnvelope(p, 0.36f, 0.52f) * sin(p * 12f * TWO_PI) * 0.025f
            val lick = bellEnvelope(p, 0.78f, 0.94f)
            PoseParams(
                headPitch = sip * 0.22f + gulp,
                headYaw = lick * 0.06f,
                eyeClose = sip * 0.45f,
                leftPawDx = cupShow * 0.055f,
                leftPawDy = -cupShow * 0.055f - sip * 0.050f,
                rightPawDx = -cupShow * 0.055f,
                rightPawDy = -cupShow * 0.055f - sip * 0.050f,
                cupAlpha = cupShow,
                cupLiftY = sip * 0.052f,
                lickAmount = lick,
                tailAmp = 0.011f,
                tailSpeed = 0.8f,
            )
        }

        // 12. 害羞/捂脸：双爪轻捂脸，眼睛从爪子缝里看一眼，再慢慢放下
        PetActionType.SHY_COVER -> {
            val cover = plateauEnvelope(p, 0.08f, 0.24f, 0.78f, 0.94f)
            val peek = bellEnvelope(p, 0.44f, 0.68f)
            val pawSpread = peek * 0.028f
            val pawDrop = peek * 0.024f
            PoseParams(
                headPitch = cover * 0.14f - peek * 0.10f,
                headRoll = cover * 0.065f * (1f - peek * 0.5f),
                headYaw = peek * 0.12f,
                eyeSmile = cover * 0.35f * (1f - peek),
                leftPawDy = -cover * 0.130f + pawDrop,
                leftPawDx = cover * 0.055f - pawSpread,
                rightPawDy = -cover * 0.130f + pawDrop,
                rightPawDx = -cover * 0.055f + pawSpread,
                tailAmp = 0.016f,
                tailSpeed = 1.05f,
            )
        }

        // 13. 走路：原地慢慢走两步，身体左右轻摆，尾巴同步轻摆，脚步连续无滑步
        PetActionType.WALKING -> {
            // 两步完整循环：step1 ∈ [0, 0.5), step2 ∈ [0.5, 1.0)
            val stepWave = sin(p * TWO_PI) // + 左步，- 右步
            val stepLift = abs(sin(p * TWO_PI)) // 每步自然微抬再轻落
            val stepImpact = abs(cos(p * TWO_PI)).pow(4f) // 落地瞬间极轻微下压
            val leftStepLift = max(0f, stepWave)
            val rightStepLift = max(0f, -stepWave)
            PoseParams(
                bodyShiftX = -stepWave * 0.016f,
                bodyLiftY = -stepLift * 0.014f + stepImpact * 0.008f,
                scaleX = 1f + stepImpact * 0.014f - stepLift * 0.008f,
                scaleY = 1f - stepImpact * 0.016f + stepLift * 0.010f,
                bodyTiltZ = -stepWave * 2.4f,
                headYaw = -stepWave * 0.14f,
                headRoll = stepWave * 0.04f,
                leftPawDy = -leftStepLift * 0.048f,
                leftPawDx = leftStepLift * 0.012f,
                rightPawDy = -rightStepLift * 0.048f,
                rightPawDx = -rightStepLift * 0.012f,
                tailAmp = 0.020f,
                tailSpeed = 1.2f,
                shadowShiftX = -stepWave * 0.010f,
            )
        }

        // 14. 疲惫：低头、耳朵耷拉、慢慢打一个哈欠、眼睛半闭
        PetActionType.TIRED -> {
            val yawn = bellEnvelope(p, 0.34f, 0.72f)
            val sway = sin(p * TWO_PI)
            PoseParams(
                bodyLiftY = 0.010f + yawn * 0.006f,
                scaleX = 1.012f,
                scaleY = 0.986f,
                headPitch = 0.26f - yawn * 0.12f,
                headRoll = sway * 0.045f,
                eyeHalf = 0.72f,
                eyeClose = yawn * 0.85f,
                earDroop = 0.85f,
                yawnAmount = yawn * 0.95f,
                breathScale = 1.25f,
                tailAmp = 0.007f,
                tailSpeed = 0.55f,
            )
        }
    }
}

// =========================================================================
// 三态 16×16 骨骼网格形变计算
// =========================================================================

private fun buildIdleMesh(
    verts: FloatArray,
    w: Float,
    h: Float,
    pose: PoseParams,
    headYaw: Float,
    headPitch: Float,
    headRoll: Float,
    eyeClose: Float,
    earL: Float,
    earR: Float,
    breathSin: Float,
    tailPhase: Float,
) {
    var idx = 0
    for (row in 0..MESH_ROWS) {
        val v = row.toFloat() / MESH_ROWS
        for (col in 0..MESH_COLS) {
            val u = col.toFloat() / MESH_COLS
            var dx = 0f
            var dy = 0f

            // A. 头部 2.5D 球面转向 + 歪头 + 呼吸微随（v < 0.52）
            val headWeight = smoothStep(0.53f, 0.40f, v)
            if (headWeight > 0.001f) {
                val faceDepth = gaussian(u, v, 0.50f, 0.34f, 0.19f, 0.16f)
                dx += headYaw * (0.014f + 0.032f * faceDepth) * headWeight
                dy += headPitch * (0.011f + 0.024f * faceDepth) * headWeight

                val rx = u - 0.50f
                val ry = v - 0.47f
                dx += (-ry * headRoll) * headWeight
                dy += (rx * headRoll) * headWeight

                // 头部与呼吸自然联动
                dy += -breathSin * 0.006f * pose.breathScale * headWeight
            }

            // B. 左右耳朵独立轻抖 + 疲惫耷拉
            val leftEarW = gaussian(u, v, 0.34f, 0.14f, 0.09f, 0.09f)
            val rightEarW = gaussian(u, v, 0.69f, 0.18f, 0.09f, 0.09f)
            dx += (-earL * 0.7f - pose.earDroop * 0.026f) * leftEarW
            dy += (-earL * 1.0f + pose.earDroop * 0.042f) * leftEarW
            dx += (earR * 0.7f + pose.earDroop * 0.026f) * rightEarW
            dy += (-earR * 1.0f + pose.earDroop * 0.042f) * rightEarW

            // C. 眼部微收拢（配合柔和眼睑）
            if (eyeClose > 0.02f) {
                val lEyeW = gaussian(u, v, 0.438f, 0.325f, 0.046f, 0.040f)
                val rEyeW = gaussian(u, v, 0.573f, 0.335f, 0.046f, 0.040f)
                dy += (0.325f - v) * 0.52f * eyeClose * lEyeW
                dy += (0.335f - v) * 0.52f * eyeClose * rEyeW
            }

            // D. 胸腹 & 围兜局部 3D 呼吸扩张（底部笔记本保持锚定）
            val chestW = gaussian(u, v, 0.50f, 0.58f, 0.19f, 0.15f)
            dx += (u - 0.50f) * breathSin * 0.052f * pose.breathScale * chestW
            dy += (v - 0.60f) * breathSin * 0.045f * pose.breathScale * chestW

            // E. 毛发外轮廓随呼吸极细微波动（消除贴纸僵硬感）
            val edgeDist = gaussian(u, v, 0.50f, 0.40f, 0.34f, 0.30f)
            val furRimMask = (edgeDist * (1f - edgeDist) * 4f) * smoothStep(0.68f, 0.48f, v)
            dx += (u - 0.50f) * breathSin * 0.012f * furRimMask
            dy += (v - 0.42f) * breathSin * 0.009f * furRimMask

            // F. 双前爪独立骨骼控制（打招呼、打字、思考托下巴、提醒待办、庆祝、伸懒腰、喝水、捂脸、走路）
            if (pose.leftPawDx != 0f || pose.leftPawDy != 0f) {
                val lPawW = gaussian(u, v, 0.37f, 0.72f, 0.095f, 0.10f)
                dx += pose.leftPawDx * lPawW
                dy += pose.leftPawDy * lPawW
            }
            if (pose.rightPawDx != 0f || pose.rightPawDy != 0f) {
                val rPawW = gaussian(u, v, 0.61f, 0.75f, 0.105f, 0.105f)
                dx += pose.rightPawDx * rPawW
                dy += pose.rightPawDy * rPawW
            }

            // G. 进入睡觉过渡时，左侧笔记本屏幕柔和向下压低模拟合拢
            if (pose.laptopClose > 0.01f && u < 0.48f && v > 0.58f) {
                val lapScreenW = smoothStep(0.50f, 0.34f, u) * smoothStep(0.58f, 0.68f, v) * smoothStep(0.92f, 0.78f, v)
                dy += (0.86f - v).coerceAtLeast(0f) * 0.55f * pose.laptopClose * lapScreenW
            }

            // H. 蓬松条纹大尾巴独立缓慢波浪轻摆（带尾根到尾尖相位延迟）
            if (u > 0.66f && v > 0.48f && v < 0.90f) {
                val tailRootDist = ((u - 0.68f) / 0.28f).coerceIn(0f, 1f)
                val tailVMask = smoothStep(0.48f, 0.58f, v) * smoothStep(0.90f, 0.80f, v)
                val tailWeight = tailRootDist * tailRootDist * tailVMask
                val wave = sin(tailPhase - tailRootDist * 2.0f)
                dy += wave * pose.tailAmp * tailWeight
                dx += cos(tailPhase - tailRootDist * 1.5f) * (pose.tailAmp * 0.42f) * tailWeight
            }

            verts[idx++] = (u + dx) * w
            verts[idx++] = (v + dy) * h
        }
    }
}

private fun buildHappyMesh(
    verts: FloatArray,
    w: Float,
    h: Float,
    pose: PoseParams,
    headYaw: Float,
    headPitch: Float,
    headRoll: Float,
    eyeClose: Float,
    earL: Float,
    earR: Float,
    breathSin: Float,
) {
    var idx = 0
    for (row in 0..MESH_ROWS) {
        val v = row.toFloat() / MESH_ROWS
        for (col in 0..MESH_COLS) {
            val u = col.toFloat() / MESH_COLS
            var dx = 0f
            var dy = 0f

            // 头部 2.5D 微动 + 歪头 + 呼吸
            val headW = smoothStep(0.56f, 0.40f, v)
            if (headW > 0.001f) {
                val faceDepth = gaussian(u, v, 0.52f, 0.38f, 0.20f, 0.18f)
                dx += headYaw * (0.013f + 0.028f * faceDepth) * headW
                dy += headPitch * (0.010f + 0.022f * faceDepth) * headW

                val rx = u - 0.52f
                val ry = v - 0.50f
                dx += (-ry * headRoll) * headW
                dy += (rx * headRoll) * headW
                dy += -breathSin * 0.006f * headW
            }

            // 耳朵轻颤
            val leftEarW = gaussian(u, v, 0.36f, 0.16f, 0.10f, 0.10f)
            val rightEarW = gaussian(u, v, 0.76f, 0.20f, 0.10f, 0.10f)
            dx -= earL * 0.7f * leftEarW
            dy -= earL * 1.0f * leftEarW
            dx += earR * 0.7f * rightEarW
            dy -= earR * 1.0f * rightEarW

            // 眼部微收
            if (eyeClose > 0.02f) {
                val lEyeW = gaussian(u, v, 0.485f, 0.405f, 0.048f, 0.042f)
                val rEyeW = gaussian(u, v, 0.625f, 0.420f, 0.048f, 0.042f)
                dy += (0.405f - v) * 0.50f * eyeClose * lEyeW
                dy += (0.420f - v) * 0.50f * eyeClose * rEyeW
            }

            // 双爪捧手机轻晃 + 玩手机拇指轻滑屏幕
            val phoneW = gaussian(u, v, 0.56f, 0.74f, 0.22f, 0.18f)
            dy += -breathSin * 0.005f * phoneW
            if (pose.thumbSwipeDy != 0f) {
                val thumbW = gaussian(u, v, 0.53f, 0.76f, 0.09f, 0.09f)
                dy += pose.thumbSwipeDy * thumbW
                dx += pose.thumbSwipeDy * 0.25f * thumbW
            }

            // 胸腹呼吸
            val chestW = gaussian(u, v, 0.50f, 0.66f, 0.24f, 0.20f)
            dx += (u - 0.50f) * breathSin * 0.036f * chestW

            verts[idx++] = (u + dx) * w
            verts[idx++] = (v + dy) * h
        }
    }
}

private fun buildSleepMesh(
    verts: FloatArray,
    w: Float,
    h: Float,
    breathSin: Float,
    sleepProgress: Float,
) {
    // 刚进入睡觉态时，身体有极其柔和的“团起来落稳”收拢感
    val settle = 1f - sleepProgress
    var idx = 0
    for (row in 0..MESH_ROWS) {
        val v = row.toFloat() / MESH_ROWS
        for (col in 0..MESH_COLS) {
            val u = col.toFloat() / MESH_COLS
            var dx = 0f
            var dy = 0f

            // 胸背与盖在身上的大尾巴缓慢深呼吸起伏（底部笔记本与手机保持稳定）
            val bodyW = gaussian(u, v, 0.52f, 0.54f, 0.30f, 0.24f) * smoothStep(0.84f, 0.72f, v)
            dy += -breathSin * 0.020f * bodyW - settle * 0.020f * bodyW
            dx += (u - 0.52f) * (breathSin * 0.028f + settle * 0.03f) * bodyW

            // 睡梦中耳朵极轻微呼吸微动
            val earW = gaussian(u, v, 0.45f, 0.18f, 0.12f, 0.10f) + gaussian(u, v, 0.79f, 0.26f, 0.10f, 0.10f)
            dy += -breathSin * 0.006f * earW

            verts[idx++] = (u + dx) * w
            verts[idx++] = (v + dy) * h
        }
    }
}

// =========================================================================
// 柔和微表情 & 喝水杯绘制（与 2.5D 头部视差精准对齐）
// =========================================================================

private fun drawIdleEyesOverlay(
    nc: android.graphics.Canvas,
    path: Path,
    fillPaint: Paint,
    strokePaint: Paint,
    w: Float,
    h: Float,
    headYaw: Float,
    headPitch: Float,
    headRoll: Float,
    breathSin: Float,
    eyeClose: Float,
    eyeSmile: Float,
    eyeHalf: Float,
    layerAlpha: Float,
) {
    val effective = max(eyeClose, max(eyeSmile, eyeHalf))
    if (effective < 0.08f) return

    val eyeFaceDepth = 0.92f
    val shiftX = (headYaw * (0.014f + 0.032f * eyeFaceDepth) - (0.33f - 0.47f) * headRoll) * w
    val shiftY = (headPitch * (0.011f + 0.024f * eyeFaceDepth) - breathSin * 0.006f) * h

    val lx = 0.438f * w + shiftX
    val ly = 0.325f * h + shiftY
    val rx = 0.573f * w + shiftX
    val ry = 0.335f * h + shiftY
    val erx = 0.035f * w
    val ery = 0.031f * h

    when {
        eyeSmile >= eyeClose && eyeSmile >= eyeHalf -> {
            val a = (eyeSmile * layerAlpha).coerceIn(0f, 1f)
            drawSmileEye(nc, path, fillPaint, strokePaint, lx, ly, erx, ery, a)
            drawSmileEye(nc, path, fillPaint, strokePaint, rx, ry, erx, ery, a)
        }
        eyeClose >= eyeHalf -> {
            val a = (((eyeClose - 0.12f) / 0.88f).coerceIn(0f, 1f) * layerAlpha)
            if (a > 0.02f) {
                drawClosedEyelid(nc, path, fillPaint, strokePaint, lx, ly, erx, ery, a)
                drawClosedEyelid(nc, path, fillPaint, strokePaint, rx, ry, erx, ery, a)
            }
        }
        else -> {
            val a = (eyeHalf * layerAlpha).coerceIn(0f, 1f)
            drawHalfClosedEye(nc, path, fillPaint, strokePaint, lx, ly, erx, ery, a)
            drawHalfClosedEye(nc, path, fillPaint, strokePaint, rx, ry, erx, ery, a)
        }
    }
}

private fun drawHappyEyesOverlay(
    nc: android.graphics.Canvas,
    path: Path,
    fillPaint: Paint,
    strokePaint: Paint,
    w: Float,
    h: Float,
    headYaw: Float,
    headPitch: Float,
    headRoll: Float,
    breathSin: Float,
    eyeClose: Float,
    eyeSmile: Float,
    layerAlpha: Float,
) {
    val eyeFaceDepth = 0.90f
    val shiftX = (headYaw * (0.013f + 0.028f * eyeFaceDepth) - (0.41f - 0.50f) * headRoll) * w
    val shiftY = (headPitch * (0.010f + 0.022f * eyeFaceDepth) - breathSin * 0.006f) * h

    val lx = 0.485f * w + shiftX
    val ly = 0.405f * h + shiftY
    val rx = 0.625f * w + shiftX
    val ry = 0.420f * h + shiftY
    val erx = 0.036f * w
    val ery = 0.032f * h

    if (eyeClose > 0.25f) {
        val a = (((eyeClose - 0.20f) / 0.80f).coerceIn(0f, 1f) * layerAlpha)
        drawClosedEyelid(nc, path, fillPaint, strokePaint, lx, ly, erx, ery, a)
        drawClosedEyelid(nc, path, fillPaint, strokePaint, rx, ry, erx, ery, a)
    } else if (eyeSmile > 0.25f) {
        // 捧手机笑时只在下眼睑轻微上提一点点，保留原有亮眼睛神采
        val a = ((eyeSmile - 0.20f) * 0.55f * layerAlpha).coerceIn(0f, 1f)
        strokePaint.alpha = (a * 170).toInt()
        strokePaint.strokeWidth = (erx * 0.22f).coerceAtLeast(1.6f)
        path.reset()
        path.moveTo(lx - erx * 0.65f, ly + ery * 0.62f)
        path.quadTo(lx, ly + ery * 0.35f, lx + erx * 0.65f, ly + ery * 0.62f)
        nc.drawPath(path, strokePaint)
        path.reset()
        path.moveTo(rx - erx * 0.65f, ry + ery * 0.62f)
        path.quadTo(rx, ry + ery * 0.35f, rx + erx * 0.65f, ry + ery * 0.62f)
        nc.drawPath(path, strokePaint)
    }
}

private fun drawClosedEyelid(
    nc: android.graphics.Canvas,
    path: Path,
    fillPaint: Paint,
    strokePaint: Paint,
    cx: Float,
    cy: Float,
    rx: Float,
    ry: Float,
    alpha: Float,
) {
    fillPaint.alpha = (alpha * 238).toInt()
    strokePaint.alpha = (alpha * 225).toInt()
    strokePaint.strokeWidth = (rx * 0.24f).coerceAtLeast(1.8f)
    nc.drawOval(cx - rx, cy - ry, cx + rx, cy + ry, fillPaint)
    path.reset()
    path.moveTo(cx - rx * 0.78f, cy + ry * 0.10f)
    path.quadTo(cx, cy + ry * 0.52f, cx + rx * 0.78f, cy + ry * 0.10f)
    nc.drawPath(path, strokePaint)
}

private fun drawSmileEye(
    nc: android.graphics.Canvas,
    path: Path,
    fillPaint: Paint,
    strokePaint: Paint,
    cx: Float,
    cy: Float,
    rx: Float,
    ry: Float,
    alpha: Float,
) {
    fillPaint.alpha = (alpha * 232).toInt()
    strokePaint.alpha = (alpha * 230).toInt()
    strokePaint.strokeWidth = (rx * 0.26f).coerceAtLeast(2f)
    nc.drawOval(cx - rx, cy - ry, cx + rx, cy + ry, fillPaint)
    path.reset()
    // 柔和弯月笑眼（向上弯）
    path.moveTo(cx - rx * 0.76f, cy + ry * 0.18f)
    path.quadTo(cx, cy - ry * 0.48f, cx + rx * 0.76f, cy + ry * 0.18f)
    nc.drawPath(path, strokePaint)
}

private fun drawHalfClosedEye(
    nc: android.graphics.Canvas,
    path: Path,
    fillPaint: Paint,
    strokePaint: Paint,
    cx: Float,
    cy: Float,
    rx: Float,
    ry: Float,
    alpha: Float,
) {
    fillPaint.alpha = (alpha * 228).toInt()
    strokePaint.alpha = (alpha * 210).toInt()
    strokePaint.strokeWidth = (rx * 0.22f).coerceAtLeast(1.8f)
    // 仅遮盖上半眼眶，保留疲惫半睁眼神
    nc.drawOval(cx - rx * 1.02f, cy - ry * 1.05f, cx + rx * 1.02f, cy + ry * 0.08f, fillPaint)
    path.reset()
    path.moveTo(cx - rx * 0.80f, cy - ry * 0.04f)
    path.quadTo(cx, cy + ry * 0.16f, cx + rx * 0.80f, cy - ry * 0.04f)
    nc.drawPath(path, strokePaint)
}

private fun drawIdleMouthOverlay(
    nc: android.graphics.Canvas,
    rect: RectF,
    mouthPaint: Paint,
    tonguePaint: Paint,
    w: Float,
    h: Float,
    headYaw: Float,
    headPitch: Float,
    headRoll: Float,
    breathSin: Float,
    yawn: Float,
    lick: Float,
    layerAlpha: Float,
) {
    val depth = 0.94f
    val mx = 0.498f * w + (headYaw * (0.014f + 0.032f * depth) - (0.44f - 0.47f) * headRoll) * w
    val my = 0.444f * h + (headPitch * (0.011f + 0.024f * depth) - breathSin * 0.006f) * h

    if (yawn > 0.05f) {
        val rx = (0.018f + yawn * 0.014f) * w
        val ry = (0.010f + yawn * 0.022f) * h
        mouthPaint.alpha = (yawn * 215f * layerAlpha).toInt().coerceIn(0, 255)
        rect.set(mx - rx, my - ry * 0.45f, mx + rx, my + ry * 1.05f)
        nc.drawOval(rect, mouthPaint)
        tonguePaint.alpha = (yawn * 200f * layerAlpha).toInt().coerceIn(0, 255)
        rect.set(mx - rx * 0.62f, my + ry * 0.25f, mx + rx * 0.62f, my + ry * 0.95f)
        nc.drawOval(rect, tonguePaint)
    }

    if (lick > 0.05f) {
        val rx = 0.014f * w
        val ry = 0.011f * h
        val side = sin(lick * PI.toFloat()) * 0.014f * w
        tonguePaint.alpha = (lick * 225f * layerAlpha).toInt().coerceIn(0, 255)
        rect.set(mx + side - rx, my - ry * 0.3f, mx + side + rx, my + ry * 1.1f)
        nc.drawOval(rect, tonguePaint)
    }
}

private fun drawGentleCup(
    nc: android.graphics.Canvas,
    rect: RectF,
    bodyPaint: Paint,
    shadePaint: Paint,
    rimPaint: Paint,
    w: Float,
    h: Float,
    cupLiftY: Float,
    breathSin: Float,
    alpha: Float,
) {
    val cx = 0.50f * w
    val cy = (0.645f - cupLiftY - breathSin * 0.005f) * h
    val cw = 0.118f * w
    val ch = 0.115f * h
    val a = (alpha * 242f).toInt().coerceIn(0, 255)

    bodyPaint.alpha = a
    shadePaint.alpha = a
    rimPaint.alpha = (alpha * 195f).toInt().coerceIn(0, 255)
    rimPaint.strokeWidth = (w * 0.007f).coerceAtLeast(1.5f)

    // 极简暖白陶瓷杯（左上受光、右下柔和背光阴影，匹配雪山环境光）
    rect.set(cx - cw * 0.5f, cy - ch * 0.5f, cx + cw * 0.5f, cy + ch * 0.5f)
    nc.drawRoundRect(rect, cw * 0.24f, cw * 0.24f, bodyPaint)

    // 右侧柔和背光渐变面
    rect.set(cx + cw * 0.05f, cy - ch * 0.46f, cx + cw * 0.48f, cy + ch * 0.46f)
    nc.drawRoundRect(rect, cw * 0.18f, cw * 0.18f, shadePaint)

    // 杯口细微椭圆轮廓
    rect.set(cx - cw * 0.46f, cy - ch * 0.54f, cx + cw * 0.46f, cy - ch * 0.36f)
    nc.drawOval(rect, rimPaint)
}

@Composable
private fun GentleSleepZ(
    symbol: String,
    phase: Float,
    size: Dp,
    xFrac: Float,
    startYFrac: Float,
    fontSp: Int,
    globalAlpha: Float,
) {
    val sway = sin(phase * TWO_PI) * 0.022f
    val fade = when {
        phase < 0.22f -> smootherStep(0f, 0.22f, phase)
        else -> (1f - smootherStep(0.22f, 1f, phase)).coerceIn(0f, 1f)
    }
    val scale = 0.72f + phase * 0.32f

    Box(
        modifier = Modifier
            .fillMaxSize()
            .offset(
                x = size * (xFrac - 0.5f + sway),
                y = size * (startYFrac - phase * 0.17f),
            )
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                alpha = fade * globalAlpha
            },
        contentAlignment = Alignment.TopCenter,
    ) {
        BasicText(
            text = symbol,
            style = TextStyle(
                color = Color(0xFF4A6FA5),
                fontSize = fontSp.sp,
                fontWeight = FontWeight.Medium,
            ),
        )
    }
}

// =========================================================================
// 图像解码 & 边缘去白边融合（消除生硬抠图白边，自然融进雪山背景）
// =========================================================================

private fun decodeAndRefineBitmap(res: android.content.res.Resources, resId: Int): Bitmap? {
    val opts = BitmapFactory.Options().apply {
        inSampleSize = 2 // 1024 -> 512，高清且零卡顿
        inPreferredConfig = Bitmap.Config.ARGB_8888
        inMutable = true
    }
    val bmp = BitmapFactory.decodeResource(res, resId, opts) ?: return null
    val w = bmp.width
    val h = bmp.height
    val pixels = IntArray(w * h)
    bmp.getPixels(pixels, 0, w, 0, 0, w, h)

    for (i in pixels.indices) {
        val c = pixels[i]
        val a = (c ushr 24) and 0xFF
        if (a in 1..244) {
            val r = (c ushr 16) and 0xFF
            val g = (c ushr 8) and 0xFF
            val b = c and 0xFF
            val minCh = min(r, min(g, b))
            val maxCh = max(r, max(g, b))
            val luma = (r * 299 + g * 587 + b * 114) / 1000
            val sat = maxCh - minCh
            // 检测外轮廓的浅灰/白色抠图残边（高亮度、低饱和度且半透明），做柔和去白边
            if (luma > 165 && sat < 45) {
                val t = a / 244f
                val softenedAlpha = (t.pow(1.65f) * 244f).toInt().coerceIn(0, 255)
                val nr = (r * 0.84f).toInt().coerceIn(0, 255)
                val ng = (g * 0.80f).toInt().coerceIn(0, 255)
                val nb = (b * 0.76f).toInt().coerceIn(0, 255)
                pixels[i] = (softenedAlpha shl 24) or (nr shl 16) or (ng shl 8) or nb
            }
        }
    }
    bmp.setPixels(pixels, 0, w, 0, 0, w, h)
    return bmp
}

// =========================================================================
// 数学插值与包络工具函数
// =========================================================================

private fun moodWeight(target: PetMood, prev: PetMood, curr: PetMood, blend: Float): Float {
    val wPrev = if (prev == target) 1f - blend else 0f
    val wCurr = if (curr == target) blend else 0f
    return (wPrev + wCurr).coerceIn(0f, 1f)
}

private fun lerpPose(a: PoseParams, b: PoseParams, t: Float): PoseParams = PoseParams(
    bodyLiftY = lerp(a.bodyLiftY, b.bodyLiftY, t),
    bodyShiftX = lerp(a.bodyShiftX, b.bodyShiftX, t),
    scaleX = lerp(a.scaleX, b.scaleX, t),
    scaleY = lerp(a.scaleY, b.scaleY, t),
    bodyTiltZ = lerp(a.bodyTiltZ, b.bodyTiltZ, t),
    headYaw = lerp(a.headYaw, b.headYaw, t),
    headPitch = lerp(a.headPitch, b.headPitch, t),
    headRoll = lerp(a.headRoll, b.headRoll, t),
    eyeClose = lerp(a.eyeClose, b.eyeClose, t),
    eyeSmile = lerp(a.eyeSmile, b.eyeSmile, t),
    eyeHalf = lerp(a.eyeHalf, b.eyeHalf, t),
    earTwitchL = lerp(a.earTwitchL, b.earTwitchL, t),
    earTwitchR = lerp(a.earTwitchR, b.earTwitchR, t),
    earDroop = lerp(a.earDroop, b.earDroop, t),
    leftPawDx = lerp(a.leftPawDx, b.leftPawDx, t),
    leftPawDy = lerp(a.leftPawDy, b.leftPawDy, t),
    rightPawDx = lerp(a.rightPawDx, b.rightPawDx, t),
    rightPawDy = lerp(a.rightPawDy, b.rightPawDy, t),
    thumbSwipeDy = lerp(a.thumbSwipeDy, b.thumbSwipeDy, t),
    tailAmp = lerp(a.tailAmp, b.tailAmp, t),
    tailSpeed = lerp(a.tailSpeed, b.tailSpeed, t),
    breathScale = lerp(a.breathScale, b.breathScale, t),
    yawnAmount = lerp(a.yawnAmount, b.yawnAmount, t),
    lickAmount = lerp(a.lickAmount, b.lickAmount, t),
    cupAlpha = lerp(a.cupAlpha, b.cupAlpha, t),
    cupLiftY = lerp(a.cupLiftY, b.cupLiftY, t),
    sleepZAlpha = lerp(a.sleepZAlpha, b.sleepZAlpha, t),
    laptopClose = lerp(a.laptopClose, b.laptopClose, t),
    shadowShiftX = lerp(a.shadowShiftX, b.shadowShiftX, t),
)

private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t

private fun gaussian(u: Float, v: Float, cx: Float, cy: Float, sx: Float, sy: Float): Float {
    val du = (u - cx) / sx
    val dv = (v - cy) / sy
    return exp(-0.5f * (du * du + dv * dv))
}

private fun smoothStep(edge0: Float, edge1: Float, x: Float): Float {
    val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

private fun smootherStep(edge0: Float, edge1: Float, x: Float): Float {
    val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
    return t * t * t * (t * (t * 6f - 15f) + 10f)
}

/** 0 -> 1 -> 0 的钟形缓入缓出包络 */
private fun bellEnvelope(p: Float, start: Float, end: Float): Float {
    if (p <= start || p >= end) return 0f
    val t = (p - start) / (end - start)
    return sin(t * PI.toFloat()).pow(1.5f)
}

/** 0 -> 1(保持) -> 0 的平台缓入缓出包络 */
private fun plateauEnvelope(p: Float, inStart: Float, inEnd: Float, outStart: Float, outEnd: Float): Float {
    return when {
        p <= inStart || p >= outEnd -> 0f
        p < inEnd -> smootherStep(inStart, inEnd, p)
        p <= outStart -> 1f
        else -> 1f - smootherStep(outStart, outEnd, p)
    }
}

/** 单次自然滑屏曲线：缓起 -> 上滑 -> 柔和回落 */
private fun swipeCurve(p: Float, start: Float, end: Float): Float {
    if (p <= start || p >= end) return 0f
    val t = (p - start) / (end - start)
    return sin(t * PI.toFloat())
}

/** 单次 0.15 秒自然眨眼脉冲 */
private fun blinkPulse(t: Float, center: Float, halfWidth: Float): Float {
    val dist = abs(t - center)
    if (dist >= halfWidth) return 0f
    val x = 1f - dist / halfWidth
    return smootherStep(0f, 1f, x)
}

/** 耳朵偶发单次轻抖 */
private fun microEarTwitch(elapsedSec: Float, period: Float, triggerAt: Float): Float {
    val t = elapsedSec % period
    val dt = abs(t - triggerAt)
    if (dt > 0.22f) return 0f
    val env = 1f - dt / 0.22f
    return sin((t - triggerAt) * 24f) * env * env * 0.013f
}
