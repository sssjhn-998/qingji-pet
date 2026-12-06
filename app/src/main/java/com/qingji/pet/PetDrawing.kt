package com.qingji.pet

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Paint
import android.graphics.Path
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

/**
 * ============================================================
 * Live2D 级 2.5D 骨骼网格实时形变引擎（60/120fps，v8 原图零改动）
 * ------------------------------------------------------------
 * 告别“只会整体缩放摇晃的静态图片”：使用硬件加速 `Canvas.drawBitmapMesh`
 * 在 14×14 顶点网格上对红熊猫的每个身体部位进行独立 3D 骨骼形变：
 *  - 头部 2.5D 球面转头/点头：鼻尖与脸部中心位移大于轮廓，产生真实 3D 视差转头
 *  - 左右耳朵独立弹性抖动：非对称竖耳与轻颤
 *  - 真实眨眼：眼部网格收拢 + 随头部 3D 坐标联动的柔和闭眼弧线
 *  - 双爪交替敲键盘（TYPING）：左/右爪区域高频交替上下按压，头部微低看屏幕，电脑稳稳不动
 *  - 蓬松大尾巴独立波浪摇摆：从尾根到尾尖带相位延迟的真实摆尾
 *  - 胸腹局部 3D 呼吸起伏：身体柔和扩张，桌面笔记本保持锚定
 * ============================================================
 */
private const val MESH_COLS = 14
private const val MESH_ROWS = 14

@Composable
fun PetAvatar(state: PetUiState, size: Dp, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val sleeping = state.mood == PetMood.SLEEPING
    val happy = state.mood == PetMood.HAPPY
    val typing = !sleeping && !happy && state.actionPose == PetActionPose.TYPING
    val patrolling = !sleeping && !happy && state.actionPose == PetActionPose.PATROL
    val thinking = !sleeping && !happy && state.actionPose == PetActionPose.THINKING

    // 预解码 3 张 v8 位图（缩放到 512px 以兼顾高清细节与低内存、零卡顿）
    val idleBmp = remember { decodeMeshBitmap(context.resources, R.drawable.panda_idle) }
    val happyBmp = remember { decodeMeshBitmap(context.resources, R.drawable.panda_happy) }
    val sleepBmp = remember { decodeMeshBitmap(context.resources, R.drawable.panda_sleeping) }

    // 复用顶点数组与画笔，确保 60/120fps 渲染零 GC 分配
    val verts = remember { FloatArray((MESH_COLS + 1) * (MESH_ROWS + 1) * 2) }
    val meshPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    }
    val eyelidPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            color = android.graphics.Color.rgb(58, 28, 16)
        }
    }
    val eyelidFillPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = android.graphics.Color.rgb(176, 86, 42)
        }
    }
    val eyelidPath = remember { Path() }

    // 1) 原生 60/120fps 连续补帧时钟
    val infinite = rememberInfiniteTransition(label = "pet_live2d")
    val breathPhase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(tween(3400, easing = LinearEasing), RepeatMode.Restart),
        label = "breath",
    )
    // 尾巴摇摆周期（轻快自然）
    val tailPhase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(tween(1550, easing = LinearEasing), RepeatMode.Restart),
        label = "tail",
    )
    // 敲键盘双爪交替高频节奏（~5.5Hz）
    val typingPhase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(tween(360, easing = LinearEasing), RepeatMode.Restart),
        label = "typing",
    )
    // 巡逻步伐 / 开心弹跳
    val walkPhase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(tween(600, easing = LinearEasing), RepeatMode.Restart),
        label = "walk",
    )
    // 自主张望慢周期（待机时头部自然左右环顾）
    val lookPhase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(tween(7200, easing = LinearEasing), RepeatMode.Restart),
        label = "look",
    )
    // 耳朵偶发轻颤周期
    val earPhase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(tween(4200, easing = LinearEasing), RepeatMode.Restart),
        label = "ear",
    )
    val particlePhase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(2400, easing = LinearEasing), RepeatMode.Restart),
        label = "particle",
    )
    val particlePhase2 = (particlePhase + 0.34f) % 1f
    val particlePhase3 = (particlePhase + 0.67f) % 1f

    // 2) 各状态权重的弹簧插值
    val happyFactor by animateFloatAsState(
        targetValue = if (happy) 1f else 0f,
        animationSpec = spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMediumLow),
        label = "happy_f",
    )
    val sleepFactor by animateFloatAsState(
        targetValue = if (sleeping) 1f else 0f,
        animationSpec = tween(420, easing = FastOutSlowInEasing),
        label = "sleep_f",
    )
    val typingFactor by animateFloatAsState(
        targetValue = if (typing) 1f else 0f,
        animationSpec = spring(Spring.DampingRatioNoBouncy, Spring.StiffnessLow),
        label = "typing_f",
    )
    val patrolFactor by animateFloatAsState(
        targetValue = if (patrolling) 1f else 0f,
        animationSpec = spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessLow),
        label = "patrol_f",
    )
    val thinkingFactor by animateFloatAsState(
        targetValue = if (thinking) 1f else 0f,
        animationSpec = spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMediumLow),
        label = "thinking_f",
    )
    val smoothPatrolDir by animateFloatAsState(
        targetValue = if (patrolling) state.patrolDir else 0f,
        animationSpec = spring(Spring.DampingRatioNoBouncy, Spring.StiffnessLow),
        label = "patrol_dir",
    )
    val smoothBlink by animateFloatAsState(
        targetValue = if (state.blink > 0.5f && !sleeping && !happy) 1f else 0f,
        animationSpec = tween(85, easing = FastOutSlowInEasing),
        label = "blink_f",
    )
    val smoothDragTilt by animateFloatAsState(
        targetValue = state.dragTilt.coerceIn(-1f, 1f),
        animationSpec = spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMediumLow),
        label = "drag_f",
    )

    // 3) 计算 3D 骨骼参数（头部偏航/俯仰/歪头、耳朵抖动、双爪按压、尾巴摆动、胸腹呼吸）
    val breathSin = sin(breathPhase)
    val slowBreathSin = sin(breathPhase * 0.5f)
    val typingSin = sin(typingPhase)
    val walkHop = abs(sin(walkPhase))
    val happyHop = ((sin(walkPhase) + 1f) * 0.5f) * happyFactor

    // 头部 2.5D 球面转向：待机自然环顾、巡逻朝行进方向转头、敲键盘微低看屏幕、拖动顺势偏头
    val idleLookYaw = sin(lookPhase) * 0.45f * (1f - typingFactor) * (1f - patrolFactor) * (1f - sleepFactor)
    val headYaw = (idleLookYaw + smoothPatrolDir * 0.95f + smoothDragTilt * 0.8f + typingSin * 0.14f * typingFactor)
        .coerceIn(-1.2f, 1.2f)
    val headPitch = (
        breathSin * 0.14f * (1f - sleepFactor) +
            0.55f * typingFactor + abs(typingSin) * 0.15f * typingFactor -
            0.35f * happyFactor -
            0.22f * thinkingFactor
        ).coerceIn(-0.8f, 0.9f)
    val headRoll = (
        -0.16f * thinkingFactor +
            smoothDragTilt * 0.14f +
            sin(walkPhase) * 0.08f * patrolFactor +
            typingSin * 0.04f * typingFactor +
            sin(lookPhase * 0.5f) * 0.04f * (1f - sleepFactor)
        )

    // 耳朵独立弹性抖动（仅在每周期特定瞬间轻颤一下，生动不鬼畜）
    val earPulseL = if (sin(earPhase) > 0.88f) sin(earPhase * 12f) else 0f
    val earPulseR = if (sin(earPhase + 2.2f) > 0.88f) sin((earPhase + 2.2f) * 12f) else 0f
    val earTwitchL = earPulseL * 0.018f + happyHop * 0.015f + patrolFactor * walkHop * 0.01f
    val earTwitchR = earPulseR * 0.018f + happyHop * 0.015f + patrolFactor * walkHop * 0.01f

    // 双爪交替敲键盘位移（仅在 IDLE 态敲键盘时大幅按压，待机时极轻微呼吸联动）
    val leftPawLift = if (typingFactor > 0.02f) typingSin * 0.036f * typingFactor else 0f
    val rightPawLift = if (typingFactor > 0.02f) -typingSin * 0.036f * typingFactor else 0f

    // 尾巴摆动强度（开心/巡逻/敲键盘时摇得更欢快！）
    val tailAmp = when {
        sleeping -> 0.008f
        else -> 0.024f + happyFactor * 0.020f + patrolFactor * 0.018f + typingFactor * 0.012f
    }

    // 整体轻盈跃起与 3D 透视辅助
    val overallLiftFrac = if (sleeping) 0.01f * sleepFactor else (-walkHop * 0.045f * patrolFactor - happyHop * 0.082f)
    val liftAmount = (-overallLiftFrac).coerceAtLeast(0f)
    val shadowScale = (1f - liftAmount * 2.1f).coerceIn(0.66f, 1.04f)
    val shadowAlpha = (0.22f * (1f - liftAmount * 3.2f)).coerceIn(0.07f, 0.24f)

    val activeBitmap = when {
        sleeping -> sleepBmp
        happy -> happyBmp
        else -> idleBmp
    }
    val activeMood = state.mood

    Box(modifier = modifier.size(size), contentAlignment = Alignment.Center) {
        // ---- 底部 3D 立体接触阴影 ----
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .size(size * 0.58f * shadowScale, size * 0.085f * shadowScale)
                .offset(y = -size * 0.015f)
                .alpha(shadowAlpha)
                .background(
                    brush = Brush.radialGradient(
                        colors = listOf(Color(0xCC000000), Color(0x55000000), Color.Transparent),
                    ),
                    shape = CircleShape,
                ),
        )

        // ---- Live2D 2.5D 骨骼网格实时渲染层 ----
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    cameraDistance = 14f * density
                    translationY = size.toPx() * overallLiftFrac
                    rotationY = smoothDragTilt * 10f + smoothPatrolDir * 8f
                    rotationZ = smoothDragTilt * 6f
                    transformOrigin = TransformOrigin(0.5f, 0.85f)
                },
        ) {
            val w = this.size.width
            val h = this.size.height
            if (activeBitmap == null || w <= 0f || h <= 0f) return@Canvas

            // 逐顶点计算 2.5D 骨骼形变
            var idx = 0
            for (row in 0..MESH_ROWS) {
                val v = row.toFloat() / MESH_ROWS
                for (col in 0..MESH_COLS) {
                    val u = col.toFloat() / MESH_COLS
                    var dx = 0f
                    var dy = 0f

                    when (activeMood) {
                        PetMood.IDLE -> {
                            // A. 头部 2.5D 球面转头 + 点头 + 歪头（v < 0.50，颈部柔和过渡）
                            val headWeight = smoothStep(0.53f, 0.41f, v)
                            if (headWeight > 0.001f) {
                                // 脸部中心深度权重：鼻子/眼睛区域(0.50, 0.34)位移更大，产生真 3D 球面转头视差！
                                val faceDepth = gaussian(u, v, 0.50f, 0.34f, 0.19f, 0.16f)
                                dx += headYaw * (0.016f + 0.036f * faceDepth) * headWeight
                                dy += headPitch * (0.012f + 0.026f * faceDepth) * headWeight

                                // 绕颈部支点(0.50, 0.47)做歪头旋转
                                val rx = u - 0.50f
                                val ry = v - 0.47f
                                dx += (-ry * headRoll) * headWeight
                                dy += (rx * headRoll) * headWeight

                                // 头部随胸腹呼吸轻盈起伏
                                dy += -breathSin * 0.009f * headWeight
                            }

                            // B. 左右耳朵独立弹性抖动
                            val leftEarW = gaussian(u, v, 0.34f, 0.14f, 0.09f, 0.09f)
                            val rightEarW = gaussian(u, v, 0.69f, 0.18f, 0.09f, 0.09f)
                            dx -= earTwitchL * 0.8f * leftEarW
                            dy -= earTwitchL * 1.1f * leftEarW
                            dx += earTwitchR * 0.8f * rightEarW
                            dy -= earTwitchR * 1.1f * rightEarW

                            // C. 真实眨眼：眼部顶点向眼眶中心线垂直微收
                            if (smoothBlink > 0.01f) {
                                val lEyeW = gaussian(u, v, 0.438f, 0.325f, 0.048f, 0.042f)
                                val rEyeW = gaussian(u, v, 0.573f, 0.335f, 0.048f, 0.042f)
                                dy += (0.325f - v) * 0.62f * smoothBlink * lEyeW
                                dy += (0.335f - v) * 0.62f * smoothBlink * rEyeW
                            }

                            // D. 胸腹 & 栗子围兜局部 3D 呼吸扩张（笔记本保持锚定不动）
                            val chestW = gaussian(u, v, 0.50f, 0.58f, 0.18f, 0.14f)
                            dx += (u - 0.50f) * breathSin * 0.065f * chestW
                            dy += (v - 0.60f) * breathSin * 0.055f * chestW - breathSin * 0.006f * chestW

                            // E. 双爪交替敲键盘（左爪 0.36,0.74 / 右爪 0.61,0.78）
                            if (typingFactor > 0.01f) {
                                val lPawW = gaussian(u, v, 0.37f, 0.72f, 0.095f, 0.095f)
                                val rPawW = gaussian(u, v, 0.61f, 0.76f, 0.10f, 0.095f)
                                dy += leftPawLift * lPawW
                                dx += cos(typingPhase) * 0.012f * typingFactor * lPawW
                                dy += rightPawLift * rPawW
                                dx -= cos(typingPhase) * 0.012f * typingFactor * rPawW
                            }

                            // F. 蓬松条纹大尾巴独立波浪摆动（u > 0.70, v ∈ [0.52, 0.88]）
                            if (u > 0.66f && v > 0.48f && v < 0.90f) {
                                val tailRootDist = ((u - 0.68f) / 0.28f).coerceIn(0f, 1f)
                                val tailVMask = smoothStep(0.48f, 0.58f, v) * smoothStep(0.90f, 0.80f, v)
                                val tailWeight = tailRootDist * tailRootDist * tailVMask
                                val wave = sin(tailPhase - tailRootDist * 2.2f)
                                dy += wave * tailAmp * tailWeight
                                dx += cos(tailPhase - tailRootDist * 1.6f) * (tailAmp * 0.45f) * tailWeight
                            }
                        }

                        PetMood.HAPPY -> {
                            // 开心捧手机：头部轻快摇摆 + 双爪捧手机俏皮晃动 + 耳朵雀跃
                            val headW = smoothStep(0.55f, 0.40f, v)
                            val faceDepth = gaussian(u, v, 0.50f, 0.34f, 0.20f, 0.18f)
                            dx += sin(walkPhase * 0.5f) * (0.018f + 0.025f * faceDepth) * headW
                            dy += -happyHop * 0.022f * headW
                            // 双爪与手机区域(0.50, 0.70)轻微节奏摇晃
                            val phoneW = gaussian(u, v, 0.50f, 0.70f, 0.22f, 0.18f)
                            dy += sin(walkPhase) * 0.018f * phoneW
                            dx += cos(walkPhase * 0.5f) * 0.012f * phoneW
                        }

                        PetMood.SLEEPING -> {
                            // 睡觉打盹：仅胸背与盖在身上的大尾巴缓慢深呼吸起伏
                            val bodyW = gaussian(u, v, 0.52f, 0.58f, 0.28f, 0.22f)
                            dy += -slowBreathSin * 0.022f * bodyW
                            dx += (u - 0.52f) * slowBreathSin * 0.035f * bodyW
                        }
                    }

                    verts[idx++] = (u + dx) * w
                    verts[idx++] = (v + dy) * h
                }
            }

            drawIntoCanvas { canvas ->
                val nc = canvas.nativeCanvas
                // 将 512px 位图按形变后的 14×14 网格实时绘制到 Canvas（全硬件加速）
                nc.drawBitmapMesh(activeBitmap, MESH_COLS, MESH_ROWS, verts, 0, null, 0, meshPaint)

                // 真实眨眼时，在跟随头部 3D 视差偏移后的眼眶位置绘制柔和闭眼弧线
                if (activeMood == PetMood.IDLE && smoothBlink > 0.25f) {
                    val blinkAlpha = ((smoothBlink - 0.25f) / 0.75f).coerceIn(0f, 1f)
                    val eyeFaceDepth = 0.92f
                    val eyeShiftX = (headYaw * (0.016f + 0.036f * eyeFaceDepth) - (0.33f - 0.47f) * headRoll) * w
                    val eyeShiftY = (headPitch * (0.012f + 0.026f * eyeFaceDepth) - breathSin * 0.009f) * h

                    drawSoftEyelid(
                        nc = nc,
                        path = eyelidPath,
                        fillPaint = eyelidFillPaint,
                        strokePaint = eyelidPaint,
                        cx = 0.438f * w + eyeShiftX,
                        cy = 0.325f * h + eyeShiftY,
                        rx = 0.036f * w,
                        ry = 0.032f * h,
                        alpha = blinkAlpha,
                    )
                    drawSoftEyelid(
                        nc = nc,
                        path = eyelidPath,
                        fillPaint = eyelidFillPaint,
                        strokePaint = eyelidPaint,
                        cx = 0.573f * w + eyeShiftX,
                        cy = 0.335f * h + eyeShiftY,
                        rx = 0.036f * w,
                        ry = 0.032f * h,
                        alpha = blinkAlpha,
                    )
                }
            }
        }

        // ---- 敲键盘动效：笔记本屏幕柔光 + 上飘键帽/代码星点 ----
        if (typingFactor > 0.05f) {
            val glowAlpha = (0.14f + abs(typingSin) * 0.16f) * typingFactor
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .offset(x = size * 0.06f, y = -size * 0.14f)
                    .size(size * 0.36f, size * 0.26f)
                    .alpha(glowAlpha)
                    .background(
                        brush = Brush.radialGradient(colors = listOf(Color(0xFF64D2FF), Color.Transparent)),
                        shape = CircleShape,
                    ),
            )
            FloatingParticle("✦", Color(0xFF007AFF), particlePhase, size, 0.24f, 0.56f, 12, typingFactor)
            FloatingParticle("·", Color(0xFFFF9500), particlePhase2, size, 0.34f, 0.52f, 16, typingFactor)
            FloatingParticle("✦", Color(0xFF34C759), particlePhase3, size, 0.18f, 0.50f, 10, typingFactor)
        }

        // ---- 开心动效：上飘暖色小星星与小爱心 ----
        if (happyFactor > 0.15f) {
            FloatingParticle("✦", Color(0xFFFF9500), particlePhase, size, 0.22f, 0.32f, 14, happyFactor)
            FloatingParticle("♥", Color(0xFFFF3B30), particlePhase2, size, 0.78f, 0.28f, 13, happyFactor)
        }

        // ---- 思考动效：顶部 Apple 蓝脉动思考圆点 ----
        if (thinkingFactor > 0.1f) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .offset(y = size * 0.03f)
                    .alpha(thinkingFactor),
            ) {
                for (i in 0..2) {
                    val dotPhase = (particlePhase * 3f + i * 0.33f) % 1f
                    val dotScale = 0.7f + sin(dotPhase * PI.toFloat()) * 0.55f
                    Box(
                        modifier = Modifier
                            .size(5.dp)
                            .graphicsLayer { scaleX = dotScale; scaleY = dotScale }
                            .background(Color(0xFF007AFF), CircleShape),
                    )
                }
            }
        }

        // ---- 睡觉动效：60fps 丝滑正弦上飘 zZ ----
        if (sleeping) {
            FloatingParticle("z", Color(0xFF007AFF), particlePhase, size, 0.68f, 0.20f, 24, 1f)
            FloatingParticle("z", Color(0xFF5AC8FA), (particlePhase + 0.5f) % 1f, size, 0.80f, 0.18f, 16, 1f)
        }
    }
}

private fun decodeMeshBitmap(res: android.content.res.Resources, resId: Int): Bitmap? {
    val opts = BitmapFactory.Options().apply {
        inSampleSize = 2 // 1024 -> 512，保持清晰且大幅降低内存占用
        inPreferredConfig = Bitmap.Config.ARGB_8888
    }
    return BitmapFactory.decodeResource(res, resId, opts)
}

private fun drawSoftEyelid(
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
    fillPaint.alpha = (alpha * 235).toInt()
    strokePaint.alpha = (alpha * 230).toInt()
    strokePaint.strokeWidth = (rx * 0.26f).coerceAtLeast(2f)
    // 先用红棕色毛发底色柔和遮盖眼珠，再画一条弯弯的可爱闭眼睫毛弧线
    nc.drawOval(cx - rx, cy - ry, cx + rx, cy + ry, fillPaint)
    path.reset()
    path.moveTo(cx - rx * 0.78f, cy + ry * 0.08f)
    path.quadTo(cx, cy + ry * 0.55f, cx + rx * 0.78f, cy + ry * 0.08f)
    nc.drawPath(path, strokePaint)
}

private fun gaussian(u: Float, v: Float, cx: Float, cy: Float, sx: Float, sy: Float): Float {
    val du = (u - cx) / sx
    val dv = (v - cy) / sy
    return exp(-0.5f * (du * du + dv * dv))
}

private fun smoothStep(edge0: Float, edge1: Float, x: Float): Float {
    val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

@Composable
private fun FloatingParticle(
    symbol: String,
    color: Color,
    phase: Float,
    size: Dp,
    xFrac: Float,
    startYFrac: Float,
    fontSp: Int,
    globalAlpha: Float,
) {
    val sway = sin(phase * 2f * PI.toFloat()) * 0.032f
    val fade = when {
        phase < 0.20f -> phase / 0.20f
        else -> (1f - (phase - 0.20f) / 0.80f).coerceIn(0f, 1f)
    }
    val scale = 0.68f + phase * 0.42f

    Box(
        modifier = Modifier
            .fillMaxSize()
            .offset(
                x = size * (xFrac - 0.5f + sway),
                y = size * (startYFrac - phase * 0.22f),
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
                color = color,
                fontSize = fontSp.sp,
                fontWeight = FontWeight.SemiBold,
            ),
        )
    }
}
