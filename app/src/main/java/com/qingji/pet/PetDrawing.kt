package com.qingji.pet

import androidx.compose.animation.Crossfade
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
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * ============================================================
 * 宠物绘制与 60/120fps 补帧动画模块（v8 红熊猫三态原图不改动）
 * ------------------------------------------------------------
 * 使用 Compose 原生 vsync 驱动的 InfiniteTransition + Spring 弹簧插值：
 *  - 待机：丝滑 60/120fps 立体呼吸（X/Y 反相微弹，像圆润 3D 软绒玩偶）、
 *    轻微 3D 空间偏转（cameraDistance + rotationY/X）、底部柔和接触阴影联动。
 *  - 状态切换：240ms Crossfade 柔和过渡 + 弹簧挤压回弹，不生硬闪切。
 *  - 开心：弹性跃起 + 轻盈左右摇摆。
 *  - 睡觉：更慢的深呼吸节奏 + 60fps 丝滑上飘摆动 zZ。
 *  - 拖动：随拖动方向平滑 3D 侧倾，松手弹簧回正。
 * ============================================================
 */
@Composable
fun PetAvatar(state: PetUiState, size: Dp, modifier: Modifier = Modifier) {
    val sleeping = state.mood == PetMood.SLEEPING
    val happy = state.mood == PetMood.HAPPY

    // 1) 原生 60/120fps 连续补帧时钟（摆脱服务层 120ms 离散刷新）
    val infinite = rememberInfiniteTransition(label = "pet_60fps")
    val breathPhase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 3600, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "breath_phase",
    )
    val happyBouncePhase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 720, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "happy_bounce",
    )
    val zPhase1 by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2800, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "z_phase_1",
    )
    val zPhase2 = (zPhase1 + 0.5f) % 1f

    // 2) 状态驱动的弹簧补帧插值（平滑过渡，彻底告别阶梯跳变）
    val happyFactor by animateFloatAsState(
        targetValue = if (happy) 1f else 0f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMediumLow,
        ),
        label = "happy_factor",
    )
    val sleepFactor by animateFloatAsState(
        targetValue = if (sleeping) 1f else 0f,
        animationSpec = tween(durationMillis = 480, easing = FastOutSlowInEasing),
        label = "sleep_factor",
    )
    val smoothBlink by animateFloatAsState(
        targetValue = if (state.blink > 0.5f && !sleeping) 1f else 0f,
        animationSpec = tween(durationMillis = 95, easing = FastOutSlowInEasing),
        label = "smooth_blink",
    )
    val smoothStep by animateFloatAsState(
        targetValue = if (sleeping) 0f else state.stepOffset,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMedium,
        ),
        label = "smooth_step",
    )
    val smoothDragTilt by animateFloatAsState(
        targetValue = state.dragTilt.coerceIn(-1f, 1f),
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMediumLow,
        ),
        label = "smooth_drag_tilt",
    )

    // 3) 3D 圆润质感运动学合成
    val breathSin = sin(breathPhase)
    val breathCos = cos(breathPhase)
    val slowBreathSin = sin(breathPhase * 0.5f)
    val happyHop = ((sin(happyBouncePhase) + 1f) * 0.5f) * happyFactor // 0..1 弹性小跳

    // 纵向浮动：待机轻浮、睡觉微沉、开心弹跳
    val floatFrac = if (sleeping) {
        slowBreathSin * 0.008f + 0.015f * sleepFactor
    } else {
        breathSin * 0.016f - happyHop * 0.085f
    }

    // 体积守恒挤压拉伸（圆润 Q 弹感：纵向微拉时横向微收，反之亦然）
    val breathScaleY = 1f + (if (sleeping) slowBreathSin * 0.018f else breathSin * 0.022f)
    val breathScaleX = 1f - (if (sleeping) slowBreathSin * 0.012f else breathSin * 0.014f)
    val blinkSquashY = 1f - smoothBlink * 0.045f
    val blinkSquashX = 1f + smoothBlink * 0.025f
    val happyScaleY = 1f + happyHop * 0.065f
    val happyScaleX = 1f - happyHop * 0.032f

    val finalScaleX = breathScaleX * blinkSquashX * happyScaleX
    val finalScaleY = breathScaleY * blinkSquashY * happyScaleY * (1f - 0.02f * sleepFactor)

    // 3D 透视微转：让红熊猫拥有立体圆润的纵深感
    val rotZ = smoothDragTilt * 10f + smoothStep * 4.5f + breathCos * 1.4f * (1f - sleepFactor) +
        sin(happyBouncePhase * 0.5f) * 3.5f * happyFactor
    val rotY = smoothDragTilt * 14f + breathCos * 4.5f * (1f - sleepFactor) + smoothStep * 6f
    val rotX = breathSin * 2.8f * (1f - sleepFactor) - happyHop * 5f + sleepFactor * 3f

    // 底部 3D 柔和接触投影：随高度实时缩放与淡化
    val liftAmount = (-floatFrac).coerceAtLeast(0f)
    val shadowScale = (1f - liftAmount * 2.2f).coerceIn(0.68f, 1.05f)
    val shadowAlpha = (0.22f * (1f - liftAmount * 3.5f)).coerceIn(0.07f, 0.24f)

    Box(modifier = modifier.size(size), contentAlignment = Alignment.Center) {
        // ---- 底部 3D 立体接触阴影（双层柔和渐变）----
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .size(size * 0.58f * shadowScale, size * 0.085f * shadowScale)
                .offset(y = -size * 0.015f)
                .alpha(shadowAlpha)
                .background(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            Color(0xCC000000),
                            Color(0x55000000),
                            Color.Transparent,
                        ),
                    ),
                    shape = CircleShape,
                ),
        )

        // ---- 熊猫本体：240ms 平滑 Crossfade + 3D graphicsLayer 补帧 ----
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    cameraDistance = 14f * density
                    translationY = size.toPx() * floatFrac
                    scaleX = finalScaleX
                    scaleY = finalScaleY
                    rotationZ = rotZ
                    rotationY = rotY
                    rotationX = rotX
                    transformOrigin = TransformOrigin(0.5f, 0.82f)
                },
        ) {
            Crossfade(
                targetState = state.mood,
                animationSpec = tween(durationMillis = 240, easing = FastOutSlowInEasing),
                label = "pet_mood_crossfade",
            ) { mood ->
                val resId = when (mood) {
                    PetMood.HAPPY -> R.drawable.panda_happy
                    PetMood.SLEEPING -> R.drawable.panda_sleeping
                    PetMood.IDLE -> R.drawable.panda_idle
                }
                Image(
                    painter = painterResource(resId),
                    contentDescription = "红熊猫宠物团团",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }

        // ---- 睡觉：60fps 丝滑正弦上飘 zZ ----
        if (sleeping) {
            FloatingZ(
                phase = zPhase1,
                size = size,
                xFrac = 0.68f,
                fontSp = 26,
            )
            FloatingZ(
                phase = zPhase2,
                size = size,
                xFrac = 0.80f,
                fontSp = 18,
            )
        }
    }
}

/** 60fps 丝滑上飘、轻摇并渐入渐出的“z”。 */
@Composable
private fun FloatingZ(phase: Float, size: Dp, xFrac: Float, fontSp: Int) {
    val sway = sin(phase * 2f * PI.toFloat()) * 0.03f
    val alpha = when {
        phase < 0.18f -> phase / 0.18f
        else -> (1f - (phase - 0.18f) / 0.82f).coerceIn(0f, 1f)
    }
    val scale = 0.72f + phase * 0.38f

    Box(
        modifier = Modifier
            .fillMaxSize()
            .offset(
                x = size * (xFrac - 0.5f + sway),
                y = size * (0.18f - phase * 0.16f),
            )
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                this.alpha = alpha
            },
        contentAlignment = Alignment.TopCenter,
    ) {
        BasicText(
            text = "z",
            style = TextStyle(
                color = Color(0xFF007AFF),
                fontSize = fontSp.sp,
                fontWeight = FontWeight.SemiBold,
            ),
        )
    }
}
