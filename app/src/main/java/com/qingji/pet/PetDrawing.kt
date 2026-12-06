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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * ============================================================
 * 宠物绘制与 60/120fps 生动 3D 动作模块（v8 红熊猫三态原图不改动）
 * ------------------------------------------------------------
 * 类似 Muse 桌宠的生动表现力，全部由 Compose 原生 vsync 驱动：
 *  - TYPING（敲键盘办公）：前倾高频节奏微弹 + 笔记本柔光反射 + 飘浮键帽/代码星点
 *  - PATROL（左右巡逻张望）：轻快弹跳步态 + 3D 左右转头张望（±14°）+ 俏皮倾斜
 *  - THINKING（思考执行中）：好奇歪头 + 顶部 Apple 蓝脉动思考圆点
 *  - HAPPY（开心玩手机）：弹性小跳 + 暖色小星星/爱心上飘
 *  - SLEEPING（打盹睡觉）：深缓呼吸 + 60fps 丝滑正弦摆动 zZ
 *  - 拖动：随拖动方向平滑 3D 侧倾，松手弹簧回正
 * ============================================================
 */
@Composable
fun PetAvatar(state: PetUiState, size: Dp, modifier: Modifier = Modifier) {
    val sleeping = state.mood == PetMood.SLEEPING
    val happy = state.mood == PetMood.HAPPY
    val typing = !sleeping && !happy && state.actionPose == PetActionPose.TYPING
    val patrolling = !sleeping && !happy && state.actionPose == PetActionPose.PATROL
    val thinking = !sleeping && !happy && state.actionPose == PetActionPose.THINKING

    // 1) 原生 60/120fps 连续补帧时钟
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
    // 敲键盘高频节奏（约 5.5Hz，像双爪哒哒打字）
    val typingPhase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 360, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "typing_phase",
    )
    // 巡逻轻快步伐 + 开心弹跳（约 1.6Hz）
    val walkPhase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 620, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "walk_phase",
    )
    // 粒子上飘周期（zZ / 敲键盘星点 / 开心星星）
    val particlePhase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2400, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "particle_phase",
    )
    val particlePhase2 = (particlePhase + 0.34f) % 1f
    val particlePhase3 = (particlePhase + 0.67f) % 1f

    // 2) 各动作权重的弹簧插值（丝滑过渡，无硬切）
    val happyFactor by animateFloatAsState(
        targetValue = if (happy) 1f else 0f,
        animationSpec = spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMediumLow),
        label = "happy_factor",
    )
    val sleepFactor by animateFloatAsState(
        targetValue = if (sleeping) 1f else 0f,
        animationSpec = tween(480, easing = FastOutSlowInEasing),
        label = "sleep_factor",
    )
    val typingFactor by animateFloatAsState(
        targetValue = if (typing) 1f else 0f,
        animationSpec = spring(Spring.DampingRatioNoBouncy, Spring.StiffnessLow),
        label = "typing_factor",
    )
    val patrolFactor by animateFloatAsState(
        targetValue = if (patrolling) 1f else 0f,
        animationSpec = spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessLow),
        label = "patrol_factor",
    )
    val thinkingFactor by animateFloatAsState(
        targetValue = if (thinking) 1f else 0f,
        animationSpec = spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMediumLow),
        label = "thinking_factor",
    )
    val smoothPatrolDir by animateFloatAsState(
        targetValue = if (patrolling) state.patrolDir else 0f,
        animationSpec = spring(Spring.DampingRatioNoBouncy, Spring.StiffnessLow),
        label = "patrol_dir",
    )
    val smoothBlink by animateFloatAsState(
        targetValue = if (state.blink > 0.5f && !sleeping) 1f else 0f,
        animationSpec = tween(95, easing = FastOutSlowInEasing),
        label = "smooth_blink",
    )
    val smoothDragTilt by animateFloatAsState(
        targetValue = state.dragTilt.coerceIn(-1f, 1f),
        animationSpec = spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMediumLow),
        label = "smooth_drag_tilt",
    )

    // 3) 3D 运动学合成
    val breathSin = sin(breathPhase)
    val breathCos = cos(breathPhase)
    val slowBreathSin = sin(breathPhase * 0.5f)
    val typingTap = sin(typingPhase)
    val walkHop = abs(sin(walkPhase))
    val happyHop = ((sin(walkPhase) + 1f) * 0.5f) * happyFactor

    // 纵向运动：待机轻浮 + 敲键盘高频微弹 + 巡逻弹跳步 + 开心跳跃
    val floatFrac = if (sleeping) {
        slowBreathSin * 0.008f + 0.015f * sleepFactor
    } else {
        breathSin * 0.014f * (1f - typingFactor * 0.6f) -
            abs(typingTap) * 0.016f * typingFactor -
            walkHop * 0.048f * patrolFactor -
            happyHop * 0.088f
    }

    // 体积守恒挤压拉伸（圆润 Q 弹感）
    val breathScaleY = 1f + (if (sleeping) slowBreathSin * 0.018f else breathSin * 0.020f)
    val breathScaleX = 1f - (if (sleeping) slowBreathSin * 0.012f else breathSin * 0.013f)
    val typingSquashY = 1f - abs(typingTap) * 0.022f * typingFactor
    val typingSquashX = 1f + abs(typingTap) * 0.015f * typingFactor
    val patrolSquashY = 1f + (walkHop - 0.35f) * 0.05f * patrolFactor
    val patrolSquashX = 1f - (walkHop - 0.35f) * 0.03f * patrolFactor
    val blinkSquashY = 1f - smoothBlink * 0.045f
    val blinkSquashX = 1f + smoothBlink * 0.025f
    val happyScaleY = 1f + happyHop * 0.068f
    val happyScaleX = 1f - happyHop * 0.034f

    val finalScaleX = breathScaleX * typingSquashX * patrolSquashX * blinkSquashX * happyScaleX
    val finalScaleY = breathScaleY * typingSquashY * patrolSquashY * blinkSquashY * happyScaleY * (1f - 0.02f * sleepFactor)

    // 3D 透视旋转（敲键盘前倾轻晃、巡逻左右转头张望、思考歪头、拖动弹性侧倾）
    val rotZ = smoothDragTilt * 10f +
        typingTap * 2.4f * typingFactor +
        sin(walkPhase) * 5.2f * patrolFactor +
        breathCos * 1.4f * (1f - sleepFactor) -
        8.5f * thinkingFactor +
        sin(walkPhase * 0.5f) * 3.5f * happyFactor

    val rotY = smoothDragTilt * 14f +
        smoothPatrolDir * 15f +
        typingTap * 3.5f * typingFactor +
        breathCos * 4.5f * (1f - sleepFactor)

    val rotX = breathSin * 2.5f * (1f - sleepFactor) +
        6.5f * typingFactor -
        happyHop * 5.5f +
        sleepFactor * 3f

    // 底部 3D 柔和接触阴影：随高度实时缩放与淡化
    val liftAmount = (-floatFrac).coerceAtLeast(0f)
    val shadowScale = (1f - liftAmount * 2.2f).coerceIn(0.65f, 1.05f)
    val shadowAlpha = (0.22f * (1f - liftAmount * 3.5f)).coerceIn(0.07f, 0.24f)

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

        // ---- 敲键盘动效：笔记本屏幕柔光 + 上飘键帽/星点粒子 ----
        if (typingFactor > 0.05f) {
            val glowAlpha = (0.14f + abs(typingTap) * 0.14f) * typingFactor
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .offset(x = size * 0.08f, y = -size * 0.14f)
                    .size(size * 0.34f, size * 0.24f)
                    .alpha(glowAlpha)
                    .background(
                        brush = Brush.radialGradient(
                            colors = listOf(Color(0xFF64D2FF), Color.Transparent),
                        ),
                        shape = CircleShape,
                    ),
            )
            FloatingParticle(
                symbol = "✦",
                color = Color(0xFF007AFF),
                phase = particlePhase,
                size = size,
                xFrac = 0.24f,
                startYFrac = 0.56f,
                fontSp = 12,
                globalAlpha = typingFactor,
            )
            FloatingParticle(
                symbol = "·",
                color = Color(0xFFFF9500),
                phase = particlePhase2,
                size = size,
                xFrac = 0.34f,
                startYFrac = 0.52f,
                fontSp = 16,
                globalAlpha = typingFactor,
            )
            FloatingParticle(
                symbol = "✦",
                color = Color(0xFF34C759),
                phase = particlePhase3,
                size = size,
                xFrac = 0.18f,
                startYFrac = 0.50f,
                fontSp = 10,
                globalAlpha = typingFactor,
            )
        }

        // ---- 开心动效：上飘暖色小星星与小爱心 ----
        if (happyFactor > 0.15f) {
            FloatingParticle(
                symbol = "✦",
                color = Color(0xFFFF9500),
                phase = particlePhase,
                size = size,
                xFrac = 0.22f,
                startYFrac = 0.32f,
                fontSp = 14,
                globalAlpha = happyFactor,
            )
            FloatingParticle(
                symbol = "♥",
                color = Color(0xFFFF3B30),
                phase = particlePhase2,
                size = size,
                xFrac = 0.78f,
                startYFrac = 0.28f,
                fontSp = 13,
                globalAlpha = happyFactor,
            )
        }

        // ---- 思考动效：顶部 Apple 蓝脉动思考圆点 ----
        if (thinkingFactor > 0.1f) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .offset(y = size * 0.04f)
                    .alpha(thinkingFactor),
            ) {
                for (i in 0..2) {
                    val dotPhase = (particlePhase * 3f + i * 0.33f) % 1f
                    val dotScale = 0.7f + sin(dotPhase * PI.toFloat()) * 0.55f
                    Box(
                        modifier = Modifier
                            .size(5.dp)
                            .graphicsLayer {
                                scaleX = dotScale
                                scaleY = dotScale
                            }
                            .background(Color(0xFF007AFF), CircleShape),
                    )
                }
            }
        }

        // ---- 睡觉动效：60fps 丝滑正弦上飘 zZ ----
        if (sleeping) {
            FloatingParticle(
                symbol = "z",
                color = Color(0xFF007AFF),
                phase = particlePhase,
                size = size,
                xFrac = 0.68f,
                startYFrac = 0.20f,
                fontSp = 24,
                globalAlpha = 1f,
            )
            FloatingParticle(
                symbol = "z",
                color = Color(0xFF5AC8FA),
                phase = (particlePhase + 0.5f) % 1f,
                size = size,
                xFrac = 0.80f,
                startYFrac = 0.18f,
                fontSp = 16,
                globalAlpha = 1f,
            )
        }
    }
}

/** 60fps 丝滑上飘、正弦轻摇并渐入渐出的通用微粒子（zZ / 敲键盘星点 / 开心爱心）。 */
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
