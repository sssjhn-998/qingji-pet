package com.qingji.pet

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Paint
import android.graphics.RectF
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
import androidx.compose.foundation.Image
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.PI
import kotlin.math.sin

/**
 * ============================================================
 * 纯粹逐帧图片播放器（全 14 套 Veo 3.1 原生 16fps 透明 WebP 序列）
 * ------------------------------------------------------------
 * - 全部 14 套动作均为 127 帧原生 16fps 绿幕抠像透明序列（零重影、零局部放大、零网格变形）
 * - 采用 Dispatchers.IO 后台异步解码 + 应用级 LRU 缓存（最多保留 2 套动作），
 *   切换动作主线程 0ms 阻塞、绝不卡顿，并在后台低内存稳定常驻
 * - 动作之间采用 0.65~0.80 秒平滑淡入淡出过渡，绝不硬切
 * ============================================================
 */
private const val TWO_PI = (2.0 * PI).toFloat()

private object SharedFrameCache {
    private const val MAX_CACHED_ACTIONS = 2
    private val lock = Any()
    private val cache = LinkedHashMap<PetActionType, List<Bitmap>>(4, 0.75f, true)

    fun peek(action: PetActionType): List<Bitmap>? = synchronized(lock) { cache[action] }

    suspend fun load(context: Context, action: PetActionType): List<Bitmap> {
        peek(action)?.let { return it }
        val decoded = withContext(Dispatchers.IO) {
            decodeAssetsFolder(context.applicationContext, action.name.lowercase(Locale.ROOT))
        }
        val finalList = if (decoded.isNotEmpty()) {
            decoded
        } else {
            withContext(Dispatchers.IO) {
                val resId = when (action.baseMood) {
                    PetMood.IDLE -> R.drawable.panda_idle
                    PetMood.HAPPY -> R.drawable.panda_happy
                    PetMood.SLEEPING -> R.drawable.panda_sleeping
                }
                val opts = BitmapFactory.Options().apply {
                    inSampleSize = 4
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }
                listOfNotNull(BitmapFactory.decodeResource(context.resources, resId, opts))
            }
        }
        synchronized(lock) {
            cache[action] = finalList
            while (cache.size > MAX_CACHED_ACTIONS) {
                val eldest = cache.keys.firstOrNull() ?: break
                cache.remove(eldest)
            }
        }
        return finalList
    }

    private fun decodeAssetsFolder(context: Context, folderName: String): List<Bitmap> {
        val dir = "frames/$folderName"
        val names = try {
            context.assets.list(dir)
                ?.filter { it.endsWith(".webp", ignoreCase = true) || it.endsWith(".png", ignoreCase = true) }
                ?.sorted()
                ?: emptyList()
        } catch (_: Exception) {
            emptyList()
        }
        if (names.isEmpty()) return emptyList()
        // 超过 64 帧时按步长 2 抽帧（约 8~10fps 依然丝滑，内存与解码耗时直接减半）
        val sampledNames = if (names.size > 64) names.filterIndexed { idx, _ -> idx % 2 == 0 } else names
        // 探测首帧尺寸，若大于 320px 则按 inSampleSize=2 解码，大幅减少 GC 卡顿
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        try {
            context.assets.open("$dir/${sampledNames.first()}").use { s ->
                BitmapFactory.decodeStream(s, null, boundsOpts)
            }
        } catch (_: Exception) {}
        val sampleSize = if (boundsOpts.outWidth > 320 || boundsOpts.outHeight > 320) 2 else 1

        val opts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val list = ArrayList<Bitmap>(sampledNames.size)
        for (name in sampledNames) {
            try {
                context.assets.open("$dir/$name").use { stream ->
                    BitmapFactory.decodeStream(stream, null, opts)?.let { list.add(it) }
                }
            } catch (_: Exception) {
                // skip broken frame
            }
        }
        return list
    }
}

@Composable
fun PetAvatar(state: PetUiState, size: Dp, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val drawPaint = remember { Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG) }
    val destRect = remember { RectF() }

    val smoothDragTilt by animateFloatAsState(
        targetValue = state.dragTilt.coerceIn(-1f, 1f),
        animationSpec = spring(Spring.DampingRatioNoBouncy, Spring.StiffnessLow),
        label = "drag_tilt",
    )

    // 异步帧状态机：新动作在 IO 线程解码就绪后才开始平滑淡入，UI 主线程零卡顿
    var currentAction by remember { mutableStateOf(state.action) }
    var previousAction by remember { mutableStateOf(state.action) }
    var currFrames by remember { mutableStateOf<List<Bitmap>>(SharedFrameCache.peek(state.action).orEmpty()) }
    var prevFrames by remember { mutableStateOf<List<Bitmap>>(emptyList()) }
    var transitionProgress by remember { mutableFloatStateOf(1f) }
    var transitionDurationSec by remember { mutableFloatStateOf(0.70f) }
    var elapsedSec by remember { mutableFloatStateOf(0f) }
    var currCycleSec by remember { mutableFloatStateOf(0f) }
    var prevCycleSec by remember { mutableFloatStateOf(0f) }

    // 首次加载与动作切换：始终在 Dispatchers.IO 后台解码
    LaunchedEffect(state.action) {
        val target = state.action
        val loaded = SharedFrameCache.load(context, target)
        if (currFrames.isEmpty()) {
            currentAction = target
            previousAction = target
            currFrames = loaded
            prevFrames = emptyList()
            currCycleSec = 0f
            transitionProgress = 1f
        } else if (target != currentAction) {
            previousAction = currentAction
            prevFrames = currFrames
            prevCycleSec = currCycleSec
            currentAction = target
            currFrames = loaded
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
        var accumSec = 0f
        while (true) {
            withFrameNanos { frameNanos ->
                if (lastNanos == 0L) {
                    lastNanos = frameNanos
                    return@withFrameNanos
                }
                val dt = ((frameNanos - lastNanos) / 1_000_000_000f).coerceIn(0f, 0.08f)
                lastNanos = frameNanos
                accumSec += dt
                // 节流刷新：过渡期 ~30fps，平稳播放期 ~18fps，彻底消除 120Hz 高频重组导致的 App 卡顿
                val minStep = if (transitionProgress < 1f) 0.033f else 0.055f
                if (accumSec < minStep) return@withFrameNanos
                val step = accumSec
                accumSec = 0f
                elapsedSec += step
                currCycleSec += step
                if (transitionProgress < 1f) {
                    prevCycleSec += step
                    transitionProgress = (transitionProgress + step / transitionDurationSec).coerceAtMost(1f)
                    if (transitionProgress >= 1f) {
                        prevFrames = emptyList()
                    }
                }
            }
        }
    }

    val isSleepingVisible = currentAction == PetActionType.SLEEPING ||
        (previousAction == PetActionType.SLEEPING && transitionProgress < 1f)

    Box(modifier = modifier.size(size), contentAlignment = Alignment.Center) {
        // ---- 1. 脚下柔和静态接触投影 ----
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

        // ---- 2. 纯粹逐帧绘制层（仅在 Draw 阶段读取时钟状态，零重组开销）----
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
            val blend = smootherStep(0f, 1f, transitionProgress)

            drawIntoCanvas { canvas ->
                val nc = canvas.nativeCanvas

                if (blend < 0.999f && prevFrames.isNotEmpty()) {
                    drawPureFrame(
                        nc = nc,
                        frames = prevFrames,
                        cycleSec = prevCycleSec,
                        cycleDurationSec = previousAction.cycleDurationMs / 1000f,
                        destRect = destRect,
                        paint = drawPaint,
                        layerAlpha = 1f - blend,
                    )
                }

                if (currFrames.isNotEmpty()) {
                    drawPureFrame(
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
        if (isSleepingVisible) {
            val blend = smootherStep(0f, 1f, transitionProgress)
            val sleepZAlpha = (
                (if (previousAction == PetActionType.SLEEPING && blend < 0.999f) 1f - blend else 0f) +
                    (if (currentAction == PetActionType.SLEEPING) blend else 0f)
                ).coerceIn(0f, 1f)
            if (sleepZAlpha > 0.02f) {
                val zPhase1 = (elapsedSec * 0.24f) % 1f
                val zPhase2 = (zPhase1 + 0.50f) % 1f
                GentleSleepZ("z", zPhase1, size, 0.67f, 0.20f, 15, sleepZAlpha * 0.72f)
                GentleSleepZ("Z", zPhase2, size, 0.76f, 0.16f, 12, sleepZAlpha * 0.58f)
            }
        }
    }
}

/**
 * 侧边栏专用「探头小熊猫」建模渲染：
 * - 使用独立的侧身探头图（panda_peek.png），只露出圆圆的小脑袋、尖耳朵与一点围兜；
 * - 停靠左边栏时自动水平镜像，停靠右边栏时朝左探头；
 * - 附带 60fps 轻柔呼吸与好奇微探动效，绝不挡屏幕空间。
 */
@Composable
fun PetPeekAvatar(dockSide: Int, size: Dp, modifier: Modifier = Modifier) {
    val infinite = rememberInfiniteTransition(label = "peek_60fps")
    val phase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = TWO_PI,
        animationSpec = infiniteRepeatable(tween(3200, easing = LinearEasing), RepeatMode.Restart),
        label = "peek_phase",
    )
    val peekBob = sin(phase) * 0.035f
    val peekTilt = sin(phase * 0.5f) * 3.2f
    val mirrorX = if (dockSide < 0) -1f else 1f

    Box(
        modifier = modifier.size(size),
        contentAlignment = if (dockSide < 0) Alignment.CenterStart else Alignment.CenterEnd,
    ) {
        Image(
            painter = painterResource(R.drawable.panda_peek),
            contentDescription = "侧边栏探头红熊猫",
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = mirrorX * (1f + sin(phase) * 0.015f)
                    scaleY = 1f - sin(phase) * 0.012f
                    translationX = size.toPx() * peekBob * (-mirrorX)
                    rotationZ = peekTilt * mirrorX
                    transformOrigin = TransformOrigin(if (dockSide < 0) 0f else 1f, 0.5f)
                },
        )
    }
}

private fun drawPureFrame(
    nc: android.graphics.Canvas,
    frames: List<Bitmap>,
    cycleSec: Float,
    cycleDurationSec: Float,
    destRect: RectF,
    paint: Paint,
    layerAlpha: Float,
) {
    if (frames.isEmpty() || layerAlpha <= 0.005f) return
    val p = ((cycleSec / cycleDurationSec) % 1f + 1f) % 1f
    val idx = (p * frames.size).toInt().coerceIn(0, frames.lastIndex)
    paint.alpha = (layerAlpha * 255f).toInt().coerceIn(0, 255)
    nc.drawBitmap(frames[idx], null, destRect, paint)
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

private fun smootherStep(edge0: Float, edge1: Float, x: Float): Float {
    val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
    return t * t * t * (t * (t * 6f - 15f) + 10f)
}
