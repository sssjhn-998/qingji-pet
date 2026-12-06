package com.qingji.pet

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Paint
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
import java.util.Locale
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/**
 * ============================================================
 * 纯粹逐帧图片播放器（Frame-by-Frame Sprite Renderer）
 * ------------------------------------------------------------
 * - 彻底取消所有网格扭曲、局部放大、整体缩放拉伸与程序手绘五官
 * - 自动从 assets/frames/<action_id>/ 加载真实绘制的逐帧透明 PNG 序列
 * - 动作内部逐帧顺序循环播放（相邻帧极短柔融避免闪烁）
 * - 动作之间采用 0.65~0.80 秒平滑淡入淡出（Cross-Fade），绝不硬切
 * - 仅保留脚下柔和接触阴影与睡觉时的淡雅 zZ，零廉价贴纸特效
 * ============================================================
 */
private const val TWO_PI = (2.0 * PI).toFloat()

private class FrameAssetCache(private val context: Context) {
    private val actionFrames = mutableMapOf<PetActionType, List<Bitmap>>()
    private val fallbackIdle by lazy { decodeAndRefineResource(context, R.drawable.panda_idle) }
    private val fallbackHappy by lazy { decodeAndRefineResource(context, R.drawable.panda_happy) }
    private val fallbackSleep by lazy { decodeAndRefineResource(context, R.drawable.panda_sleeping) }

    fun framesFor(action: PetActionType): List<Bitmap> {
        return actionFrames.getOrPut(action) {
            val loaded = loadAssetsFolder(action.name.lowercase(Locale.ROOT))
            if (loaded.isNotEmpty()) {
                loaded
            } else {
                // 若该动作尚未补齐独立帧序列：IDLE 类动作优先复用真实绘制的待机呼吸帧序列，其余回退三态原图
                when (action.baseMood) {
                    PetMood.IDLE -> {
                        val idleSeq = if (action != PetActionType.IDLE_BREATHE) {
                            framesFor(PetActionType.IDLE_BREATHE)
                        } else emptyList()
                        idleSeq.ifEmpty { listOfNotNull(fallbackIdle) }
                    }
                    PetMood.HAPPY -> listOfNotNull(fallbackHappy)
                    PetMood.SLEEPING -> listOfNotNull(fallbackSleep)
                }
            }
        }
    }

    private fun loadAssetsFolder(folderName: String): List<Bitmap> {
        val dir = "frames/$folderName"
        val names = try {
            context.assets.list(dir)
                ?.filter { it.endsWith(".png", ignoreCase = true) || it.endsWith(".webp", ignoreCase = true) }
                ?.sorted()
                ?: emptyList()
        } catch (_: Exception) {
            emptyList()
        }
        val list = ArrayList<Bitmap>(names.size)
        for (name in names) {
            try {
                context.assets.open("$dir/$name").use { stream ->
                    BitmapFactory.decodeStream(stream)?.let { list.add(it) }
                }
            } catch (_: Exception) {
                // skip broken asset
            }
        }
        return list
    }
}

@Composable
fun PetAvatar(state: PetUiState, size: Dp, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val cache = remember { FrameAssetCache(context.applicationContext) }
    val drawPaint = remember { Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG) }
    val destRect = remember { RectF() }

    // 拖动时仅保留极克制的倾斜反馈（零放大、零缩放）
    val smoothDragTilt by animateFloatAsState(
        targetValue = state.dragTilt.coerceIn(-1f, 1f),
        animationSpec = spring(Spring.DampingRatioNoBouncy, Spring.StiffnessLow),
        label = "drag_tilt",
    )

    // 动作切换状态机（动作间 0.65~0.80 秒平滑淡入淡出）
    var currentAction by remember { mutableStateOf(state.action) }
    var previousAction by remember { mutableStateOf(state.action) }
    var transitionProgress by remember { mutableFloatStateOf(1f) }
    var transitionDurationSec by remember { mutableFloatStateOf(0.70f) }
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
            transitionDurationSec = if (
                previousAction.baseMood != currentAction.baseMood ||
                currentAction == PetActionType.SLEEPING ||
                previousAction == PetActionType.SLEEPING
            ) 0.80f else 0.65f
        }
    }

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

    val blend = smootherStep(0f, 1f, transitionProgress)
    val currFrames = cache.framesFor(currentAction)
    val prevFrames = if (blend < 0.999f) cache.framesFor(previousAction) else emptyList()

    val sleepZAlpha = (
        (if (previousAction == PetActionType.SLEEPING) 1f - blend else 0f) +
            (if (currentAction == PetActionType.SLEEPING) blend else 0f)
        ).coerceIn(0f, 1f)

    Box(modifier = modifier.size(size), contentAlignment = Alignment.Center) {
        // ---- 1. 脚下柔和静态接触投影（融进雪山背景，零缩放跳动）----
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .size(size * 0.66f, size * 0.105f)
                .offset(x = size * 0.022f, y = -size * 0.014f)
                .alpha(0.14f)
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
                .size(size * 0.46f, size * 0.064f)
                .offset(x = size * 0.016f, y = -size * 0.022f)
                .alpha(0.18f)
                .background(
                    brush = Brush.radialGradient(
                        colors = listOf(Color(0xAA16202E), Color(0x4416202E), Color.Transparent),
                    ),
                    shape = CircleShape,
                ),
        )

        // ---- 2. 纯粹逐帧图片绘制层（零网格形变、零局部放大、零 scale 变形）----
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    rotationZ = smoothDragTilt * 4f
                    transformOrigin = TransformOrigin(0.5f, 0.88f)
                },
        ) {
            val w = this.size.width
            val h = this.size.height
            if (w <= 0f || h <= 0f) return@Canvas
            destRect.set(0f, 0f, w, h)

            drawIntoCanvas { canvas ->
                val nc = canvas.nativeCanvas

                // 旧动作逐帧渐隐
                if (blend < 0.999f && prevFrames.isNotEmpty()) {
                    drawActionSequenceFrame(
                        nc = nc,
                        frames = prevFrames,
                        cycleSec = prevCycleSec,
                        cycleDurationSec = previousAction.cycleDurationMs / 1000f,
                        destRect = destRect,
                        paint = drawPaint,
                        layerAlpha = 1f - blend,
                    )
                }

                // 当前动作逐帧渐显与循环播放
                if (currFrames.isNotEmpty()) {
                    drawActionSequenceFrame(
                        nc = nc,
                        frames = currFrames,
                        cycleSec = currCycleSec,
                        cycleDurationSec = currentAction.cycleDurationMs / 1000f,
                        destRect = destRect,
                        paint = drawPaint,
                        layerAlpha = blend,
                    )
                }
            }
        }

        // ---- 3. 仅睡觉时头顶极慢淡飘 zZ ----
        if (sleepZAlpha > 0.02f) {
            val zPhase1 = (elapsedSec * 0.24f) % 1f
            val zPhase2 = (zPhase1 + 0.50f) % 1f
            GentleSleepZ("z", zPhase1, size, 0.67f, 0.20f, 15, sleepZAlpha * 0.72f)
            GentleSleepZ("Z", zPhase2, size, 0.76f, 0.16f, 12, sleepZAlpha * 0.58f)
        }
    }
}

/**
 * 纯逐帧绘制：按循环时长等分每帧停留时间，并在帧尾最后 12% 做极短柔融过渡消除硬闪。
 */
private fun drawActionSequenceFrame(
    nc: android.graphics.Canvas,
    frames: List<Bitmap>,
    cycleSec: Float,
    cycleDurationSec: Float,
    destRect: RectF,
    paint: Paint,
    layerAlpha: Float,
) {
    if (frames.isEmpty() || layerAlpha <= 0.005f) return
    if (frames.size == 1) {
        paint.alpha = (layerAlpha * 255f).toInt().coerceIn(0, 255)
        nc.drawBitmap(frames[0], null, destRect, paint)
        return
    }

    val p = ((cycleSec / cycleDurationSec) % 1f + 1f) % 1f
    val fPos = p * frames.size
    val idxA = fPos.toInt() % frames.size
    // 高帧率（>=16帧，光流补帧序列）直接纯逐帧清晰绘制；低帧率时在帧尾极短柔融
    if (frames.size >= 16) {
        paint.alpha = (layerAlpha * 255f).toInt().coerceIn(0, 255)
        nc.drawBitmap(frames[idxA], null, destRect, paint)
        return
    }
    val idxB = (idxA + 1) % frames.size
    val frac = fPos - idxA
    val microFade = if (frac > 0.84f) smootherStep(0.84f, 1f, frac) else 0f

    if (microFade <= 0.005f) {
        paint.alpha = (layerAlpha * 255f).toInt().coerceIn(0, 255)
        nc.drawBitmap(frames[idxA], null, destRect, paint)
    } else {
        paint.alpha = (layerAlpha * (1f - microFade) * 255f).toInt().coerceIn(0, 255)
        nc.drawBitmap(frames[idxA], null, destRect, paint)
        paint.alpha = (layerAlpha * microFade * 255f).toInt().coerceIn(0, 255)
        nc.drawBitmap(frames[idxB], null, destRect, paint)
    }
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

    Box(
        modifier = Modifier
            .fillMaxSize()
            .offset(
                x = size * (xFrac - 0.5f + sway),
                y = size * (startYFrac - phase * 0.17f),
            )
            .alpha(fade * globalAlpha),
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

/** 兜底三态原图解码 + 轻量去白边柔化 */
private fun decodeAndRefineResource(context: Context, resId: Int): Bitmap? {
    val opts = BitmapFactory.Options().apply {
        inSampleSize = 2
        inPreferredConfig = Bitmap.Config.ARGB_8888
        inMutable = true
    }
    val bmp = BitmapFactory.decodeResource(context.resources, resId, opts) ?: return null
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

private fun smootherStep(edge0: Float, edge1: Float, x: Float): Float {
    val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
    return t * t * t * (t * (t * 6f - 15f) + 10f)
}
