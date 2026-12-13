package com.example.wifitransfer

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import kotlinx.coroutines.delay
import kotlin.math.roundToInt
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * TV 版 EVA Entry Plug / MAGI 的设计令牌。
 * 硬约束：禁止 teal/cyan/mint（HSL 160–200）；一屏彩色 ≤3 且语义唯一。
 * 语义映射：橙=可操作 / 绿=在线 / 紫=身份 / 红=错误（仅错误出现）。
 */
object Eva {

    // ---- 底色与线（无彩色） ----
    val BG0 = Color(0xFF050507)
    val BG1 = Color(0xFF0B0B0D)
    val BG2 = Color(0xFF131318)
    val LINE = Color(0xFF26262C)
    val LINE_SOFT = Color(0xFF1A1A20)
    /** 未填充进度段：比背景明显亮一档，否则进度条看着"只有一半长" */
    val SEG_OFF = Color(0xFF242424)

    // ---- 前景文字（白阶）----
    // 注：契约原始 --text-3:#5A5A64 在 #050507 上仅 2.99:1，达不到验收要求的 4.5:1，
    // 故按验收条件修正为 #7E7E88(5.07:1)；TEXT2 同步提亮到 #A0A0AA(7.86:1) 以保层次。
    val TEXT = Color(0xFFF5F5F7)        // 18.70:1
    val TEXT2 = Color(0xFFA0A0AA)       // 7.86:1
    val TEXT3 = Color(0xFF7E7E88)       // 5.07:1

    // ---- 三个语义色 ----
    val ORANGE = Color(0xFFFF8A00)      // 可操作 / 警示
    val ORANGE_DIM = Color(0xFFB35F00)
    val GREEN = Color(0xFF7CFF6B)       // 在线
    val PURPLE = Color(0xFF9B6BD6)      // 身份（MAGI / NERV 层）

    // 错误色：只在失败态使用，正常界面不出现
    val RED = Color(0xFFFF3B30)

    // ---- 字体 ----
    // 全部来自 res/font，**不依赖任何系统字体族**（SansSerif / Serif / Default 一律不用）。
    // 每个族都把 Regular/Medium/Bold 三个字重显式映射到同一文件：
    // Compose 在 FontFamily 里找不到请求的字重时会走系统 fallback，落到 ROM 的默认衬线体——
    // 这就是"正文 / RECEIVE NODE / 01 变成宋体"的根因，所以这里必须覆盖全字重。

    /** 英文标签：Chakra Petch Medium */
    val LABEL = FontFamily(
        Font(R.font.chakra_petch_medium, FontWeight.Normal),
        Font(R.font.chakra_petch_medium, FontWeight.Medium),
        Font(R.font.chakra_petch_medium, FontWeight.Bold),
    )

    /** 数值 / IP / ID：Share Tech Mono */
    val MONO = FontFamily(
        Font(R.font.share_tech_mono, FontWeight.Normal),
        Font(R.font.share_tech_mono, FontWeight.Medium),
        Font(R.font.share_tech_mono, FontWeight.Bold),
    )

    /**
     * 中文/日文正文：打包的 Noto Sans SC Medium 子集（7529 字形，覆盖 GB2312 全部 6763 汉字 + 假名）。
     * 之前用 FontFamily.SansSerif，在部分 ROM 上会被解析成衬线体。
     */
    val HAN = FontFamily(
        Font(R.font.noto_sans_sc_medium, FontWeight.Normal),
        Font(R.font.noto_sans_sc_medium, FontWeight.Medium),
        Font(R.font.noto_sans_sc_medium, FontWeight.Bold),
    )

    // ---- 几何 ----
    /** 全屏唯一一种切角：左上 14px，其余直角 */
    val CUT: Shape = CutTopLeftShape(14.dp)
    val SHAPE = CUT

    const val GUTTER = 20         // 左右边距 dp
    const val GAP = 16            // 卡片间距 dp
    const val CUT_DP = 14

    // ---- 字号（倍率 28 / 11 = 2.55 ≥ 2.2） ----
    const val LABEL_SP = 11       // 标签
    const val BODY_SP = 15        // 中文正文
    const val VALUE_SP = 28       // 主数值
    const val VALUE_SM_SP = 26    // header 主标题

    /** 标签字距 .14em；正文 .06em */
    val LABEL_TRACK = 1.54.sp
    val BODY_TRACK = 0.9.sp

    // ---- 动效：机械快停，无回弹 ----
    /** 快进快停。禁止 ease-in-out / spring —— 回弹是"活泼"，不是"机械" */
    val EASE = CubicBezierEasing(0.2f, 0f, 0f, 1f)
    const val T1 = 120   // 交互 / 闪烁
    const val T2 = 240   // 状态切换
    const val T3 = 480   // 页面推入
    /** 入场编排总时长，挂载后播一次，之后不再重播 */
    const val BOOT_MS = 1200L
}

private class CutTopLeftShape(private val cut: Dp) : Shape {
    override fun createOutline(
        size: Size,
        layoutDirection: LayoutDirection,
        density: Density,
    ): Outline {
        val c = with(density) { cut.toPx() }.coerceAtMost(minOf(size.width, size.height) / 2f)
        val path = Path().apply {
            moveTo(0f, c)
            lineTo(c, 0f)
            lineTo(size.width, 0f)
            lineTo(size.width, size.height)
            lineTo(0f, size.height)
            close()
        }
        return Outline.Generic(path)
    }
}

/** 中日文字符检测：命中则改用打包的 Noto Sans SC，避免 Chakra Petch 缺字形出现豆腐块 */
private fun hasCjk(text: String): Boolean = text.any { c ->
    c.code in 0x3000..0x30FF ||   // 日文标点 / 平假名 / 片假名
    c.code in 0x3400..0x4DBF ||   // 汉字扩展 A
    c.code in 0x4E00..0x9FFF ||   // 汉字基本区
    c.code in 0xFF00..0xFFEF      // 全角标点与半角片假名
}

// ============================ 动效基础设施 ============================

/**
 * 系统"减少动态效果"开关。关闭时所有动画直接落到终态，不播任何过渡。
 * 对应 Web 的 prefers-reduced-motion。
 */
@Composable
fun rememberMotionEnabled(): Boolean {
    val context = LocalContext.current
    return remember(context) {
        runCatching {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f,
            ) != 0f
        }.getOrDefault(true)
    }
}

/**
 * 入场编排：挂载后播一次，约 [Eva.BOOT_MS] 后整体结束，之后不再重播。
 * 视线从上往下走：标题揭示 → 分隔线生长 → 各区块依次升起。
 */
@Stable
class BootState(val active: Boolean, val motion: Boolean)

@Composable
fun rememberBoot(): BootState {
    val motion = rememberMotionEnabled()
    var active by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) {
        delay(Eva.BOOT_MS)
        active = false
    }
    return BootState(active = active && motion, motion = motion)
}

/** 入场进度 0→1：带 delay 的机械缓动；编排结束后恒为 1 */
@Composable
fun bootProgress(boot: BootState, delayMs: Int, durationMs: Int = Eva.T2): Float {
    if (!boot.active) return 1f
    val p by animateFloatAsState(
        targetValue = 1f,
        animationSpec = tween(durationMs, delayMillis = delayMs, easing = Eva.EASE),
        label = "boot",
    )
    return p
}

/**
 * 硬闪（steps(1) 语义）：不做渐变，直接在两个值之间跳变。
 * 周期 [periodMs]，占空比 50%。EVA 的继电器感就来自这里。
 */
@Composable
fun hardBlink(periodMs: Int, low: Float = 0.15f, enabled: Boolean = true): Float {
    if (!enabled) return 1f
    val motion = rememberMotionEnabled()
    if (!motion) return 1f
    var on by remember { mutableStateOf(true) }
    LaunchedEffect(periodMs) {
        while (true) {
            delay(periodMs / 2L)
            on = !on
        }
    }
    return if (on) 1f else low
}

/**
 * 状态变化时闪 N 次后停（120ms × N），不常驻闪。
 * [key] 变化触发一次，播完保持 1。
 */
@Composable
fun flashOnChange(key: Any?, times: Int = 3): Float {
    val motion = rememberMotionEnabled()
    if (!motion) return 1f
    var dim by remember { mutableStateOf(false) }
    LaunchedEffect(key) {
        repeat(times) {
            dim = true
            delay(Eva.T1.toLong())
            dim = false
            delay(Eva.T1.toLong())
        }
    }
    return if (dim) 0.25f else 1f
}

/**
 * 数字滚动：从 0 滚到 [target]，ease-out 三次方曲线（快进快停）。
 * 配 tabular-nums 语义：等宽字体下数字宽度恒定，跳动不抖。
 */
@Composable
fun countUp(target: Int, durationMs: Int = 600): Int {
    val motion = rememberMotionEnabled()
    val anim = remember { Animatable(0f) }
    LaunchedEffect(target) {
        anim.animateTo(target.toFloat(), tween(durationMs, easing = Eva.EASE))
    }
    return if (motion) anim.value.roundToInt() else target
}

// ============================ 背景 ============================

/** 纯黑底 + 3px 间距 / 4% 不透明度的水平扫描线，永远垫在最底层 */
fun DrawScope.drawEvaBackground() {
    drawRect(Eva.BG0)
    val gap = 3.dp.toPx()
    val stroke = 0.5.dp.toPx()
    val paint = Eva.TEXT3.copy(alpha = 0.04f)
    var y = 0f
    while (y < size.height) {
        drawLine(paint, Offset(0f, y), Offset(size.width, y), strokeWidth = stroke)
        y += gap
    }
}

// ============================ 基础排版 ============================

/** 11sp / 全大写 / .14em —— 所有微标签唯一入口 */
@Composable
fun MicroLabel(
    text: String,
    color: Color = Eva.TEXT3,
    modifier: Modifier = Modifier,
    maxLines: Int = 1,
) {
    val upper = remember(text) { text.uppercase() }
    val family = remember(upper) { if (hasCjk(upper)) Eva.HAN else Eva.LABEL }
    Text(
        text = upper,
        color = color,
        fontFamily = family,
        fontSize = Eva.LABEL_SP.sp,
        fontWeight = FontWeight.Medium,
        letterSpacing = Eva.LABEL_TRACK,
        lineHeight = 14.sp,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier,
    )
}

/** 24–32sp 等宽粗体 —— 所有数值唯一入口，制造字号跳跃 */
@Composable
fun BigValue(
    text: String,
    color: Color = Eva.TEXT,
    fontSize: Int = Eva.VALUE_SP,
    modifier: Modifier = Modifier,
) {
    Text(
        text = text,
        color = color,
        fontFamily = Eva.MONO,
        fontSize = fontSize.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 0.5.sp,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier,
    )
}

/** 中文正文：Noto Sans SC 500 / 15sp / .06em */
@Composable
fun BodyText(
    text: String,
    color: Color = Eva.TEXT,
    modifier: Modifier = Modifier,
    maxLines: Int = 2,
) {
    Text(
        text = text,
        color = color,
        fontFamily = Eva.HAN,
        fontSize = Eva.BODY_SP.sp,
        fontWeight = FontWeight.Medium,
        letterSpacing = Eva.BODY_TRACK,
        lineHeight = 21.sp,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier,
    )
}

/** 细白分隔线：纯黑底上 1px，不用彩色框线 */
@Composable
fun Hairline(color: Color = Eva.LINE, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(1.dp).background(color))
}

// ============================ 状态与读数 ============================

/** 方块状态点（EVA 用方形，不用圆点）。pulsing = 硬闪 steps(1)，不做呼吸渐变 */
@Composable
fun StatusDot(color: Color, pulsing: Boolean = false, size: Dp = 6.dp) {
    val alpha = hardBlink(periodMs = 2400, low = 0.15f, enabled = pulsing)
    Box(Modifier.size(size).background(color.copy(alpha = alpha)))
}

/**
 * 扫描扫光：2dp 轨道 + 64dp 橙色渐变光带，1.6s 线性常驻循环。
 * 只用 translateX（transform），不碰 left/width，避免掉帧。
 */
@Composable
fun SweepBar(color: Color, modifier: Modifier = Modifier) {
    val motion = rememberMotionEnabled()
    val inf = rememberInfiniteTransition(label = "sweep")
    val pos by inf.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(1600, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "sweepPos",
    )
    Box(
        modifier
            .height(2.dp)
            .background(Eva.LINE_SOFT)
            .clipToBounds()
            .drawBehind {
                if (!motion) return@drawBehind
                val band = 64.dp.toPx()
                // 光带从轨道左侧外一路推到右侧外，translateX 等价实现
                val x = -band + (size.width + band) * pos
                drawRect(
                    brush = Brush.horizontalGradient(
                        colors = listOf(
                            Color.Transparent,
                            color.copy(alpha = 0.55f),
                            Color.Transparent,
                        ),
                        startX = x,
                        endX = x + band,
                    ),
                    topLeft = Offset(x, 0f),
                    size = Size(band, size.height),
                )
            },
    )
}

/**
 * 分段读数条：固定 28 段，直角无圆角。
 * - 逐段点亮（30ms × 段数），不是平滑推进
 * - 每 6 段一道 1px 刻度线，上方标 25 / 50 / 75
 * - 未填充段用 #242424，不用与背景同色的 #1A1A20
 */
@Composable
fun SegmentBar(progress: Float, color: Color, modifier: Modifier = Modifier) {
    val motion = rememberMotionEnabled()
    val target = progress.coerceIn(0f, 1f)
    val anim = remember { Animatable(0f) }
    LaunchedEffect(target) {
        // 30ms × 已点亮段数：进度变化越快，点亮越快
        val segs = (target * 28).toInt().coerceAtLeast(1)
        anim.animateTo(target, tween(segs * 30, easing = Eva.EASE))
    }
    val p = if (motion) anim.value else target

    Column(modifier.fillMaxWidth()) {
        // 刻度数字（8sp，等宽），位于条上方，按 25/50/75 定位
        BoxWithConstraints(Modifier.fillMaxWidth().height(10.dp)) {
            val w = constraints.maxWidth.toFloat()
            listOf(0.25f to "25", 0.5f to "50", 0.75f to "75").forEach { (f, label) ->
                Text(
                    text = label,
                    color = Eva.TEXT3,
                    fontFamily = Eva.MONO,
                    fontSize = 8.sp,
                    maxLines = 1,
                    modifier = Modifier.offset { IntOffset((w * f).toInt(), 0) },
                )
            }
        }
        Box(
            Modifier
                .fillMaxWidth()
                .height(8.dp)
                .drawBehind {
                    val n = 28
                    val gap = 3.dp.toPx()
                    val seg = ((size.width - gap * (n - 1)) / n).coerceAtLeast(1f)
                    for (i in 0 until n) {
                        val x = i * (seg + gap)
                        val filled = (i + 1).toFloat() / n <= p + 1e-4f
                        drawRect(
                            color = if (filled) color else Eva.SEG_OFF,
                            topLeft = Offset(x, 0f),
                            size = Size(seg, size.height),
                        )
                        // 每 6 段一道刻度线（跳过首尾）
                        if (i > 0 && i % 6 == 0) {
                            drawRect(
                                color = Eva.TEXT2,
                                topLeft = Offset(x - gap / 2f, 0f),
                                size = Size(1.dp.toPx(), size.height),
                            )
                        }
                    }
                },
        )
    }
}

// ============================ 交互控件 ============================

/**
 * 唯一主按钮：56dp 高、全宽、橙实心、纯黑字。
 * 按压有弹簧缩放 + 底色压暗，松手回弹。
 */
@Composable
fun PrimaryButton(
    text: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) 0.985f else 1f,
        animationSpec = tween(Eva.T1, easing = Eva.EASE),
        label = "pressScale",
    )
    val bg by animateColorAsState(
        targetValue = when {
            !enabled -> Eva.BG2
            pressed -> Eva.ORANGE_DIM
            else -> Eva.ORANGE
        },
        animationSpec = tween(Eva.T1, easing = Eva.EASE),
        label = "pressBg",
    )
    val fg = if (enabled) Eva.BG0 else Eva.TEXT3
    val family = remember(text) { if (hasCjk(text)) Eva.HAN else Eva.LABEL }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(56.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(Eva.SHAPE)
            .background(bg)
            .then(if (enabled) Modifier else Modifier.border(1.dp, Eva.LINE, Eva.SHAPE))
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = fg,
            fontFamily = family,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            letterSpacing = 1.8.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
    }
}

/**
 * 设备行发送按钮（行内动作，不是文字标签）。
 * 40dp 高、最小 96dp 宽、橙描边 + 8% 橙底；按压转实心橙 + 缩放，是"现在该点这里"的明确信号。
 * 禁用态（未选文件 / 传输中）保留同尺寸与占位，只降为中性灰，避免布局跳动。
 */
@Composable
fun TargetButton(
    text: String,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) 0.985f else 1f,
        animationSpec = tween(Eva.T1, easing = Eva.EASE),
        label = "targetScale",
    )
    val fill by animateFloatAsState(
        targetValue = if (pressed && enabled) 1f else 0f,
        animationSpec = tween(Eva.T1, easing = Eva.EASE),
        label = "targetFill",
    )
    val edge = if (enabled) Eva.ORANGE else Eva.LINE
    val content = when {
        !enabled -> Eva.TEXT3
        fill > 0.5f -> Eva.BG0
        else -> Eva.ORANGE
    }
    val bg = when {
        !enabled -> Color.Transparent
        else -> Eva.ORANGE.copy(alpha = 0.08f + 0.92f * fill)
    }
    val family = remember(text) { if (hasCjk(text)) Eva.HAN else Eva.LABEL }

    Row(
        modifier = modifier
            .widthIn(min = 88.dp)
            .height(40.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(Eva.SHAPE)
            .background(bg)
            .border(1.dp, edge, Eva.SHAPE)
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                onClick = onClick,
            )
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Text(
            text = text,
            color = content,
            fontFamily = family,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            letterSpacing = 1.4.sp,
            maxLines = 1,
        )
        Spacer(Modifier.width(6.dp))
        Canvas(modifier = Modifier.size(width = 5.dp, height = 8.dp)) {
            val arrow = Path().apply {
                moveTo(0f, 0f)
                lineTo(size.width, size.height / 2f)
                lineTo(0f, size.height)
                close()
            }
            drawPath(arrow, color = content)
        }
    }
}

/**
 * 迷你动作按钮：32dp 高、无填充、1px 中性描边。
 * 用于"更换载荷"这类次要操作，不与发送动作争夺视觉重量。
 */
@Composable
fun MiniButton(
    text: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val bg by animateColorAsState(
        targetValue = if (pressed) Eva.BG2 else Color.Transparent,
        animationSpec = tween(Eva.T1, easing = Eva.EASE),
        label = "miniBg",
    )
    val edge = if (pressed) Eva.TEXT3 else Eva.LINE
    val content = if (enabled) Eva.TEXT2 else Eva.TEXT3
    val family = remember(text) { if (hasCjk(text)) Eva.HAN else Eva.LABEL }

    Box(
        modifier = modifier
            .height(32.dp)
            .widthIn(min = 64.dp)
            .clip(Eva.SHAPE)
            .background(bg)
            .border(1.dp, edge, Eva.SHAPE)
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                onClick = onClick,
            )
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = content,
            fontFamily = family,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            letterSpacing = 1.2.sp,
            maxLines = 1,
        )
    }
}

/** 次级文字按钮：无底无框，11sp 标签，按压降透明度 */
@Composable
fun GhostButton(
    text: String,
    color: Color = Eva.ORANGE,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val alpha by animateFloatAsState(
        targetValue = if (pressed) 0.45f else 1f,
        animationSpec = tween(Eva.T1, easing = Eva.EASE),
        label = "ghostAlpha",
    )
    Box(
        modifier
            .clip(Eva.SHAPE)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(vertical = 10.dp, horizontal = 2.dp),
    ) {
        MicroLabel(text, color.copy(alpha = alpha))
    }
}

// ============================ 日志与遥测 ============================

/**
 * 日志面板：等宽、TEXT3 灰、只显示最近 [rows] 行。
 * 新行从底部 translateY 插入（240ms 机械缓动），不做打字机效果 —— 日志不是终端。
 */
@Composable
fun LogPanel(
    entries: List<LogEntry>,
    rows: Int = 4,
    modifier: Modifier = Modifier,
    title: String = "LOG",
) {
    val visible = remember(entries) { entries.takeLast(rows) }
    Column(modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MicroLabel(title, Eva.TEXT3)
            MicroLabel("${entries.size.toString().padStart(2, '0')} EVT", Eva.TEXT3)
        }
        Hairline(Eva.LINE)
        Spacer(Modifier.height(6.dp))
        if (visible.isEmpty()) {
            Text(
                text = "-- NO EVENT --",
                color = Eva.TEXT3,
                fontFamily = Eva.MONO,
                fontSize = 11.sp,
                maxLines = 1,
            )
        } else {
            visible.forEach { e ->
                // key 用时间+内容，保证新行插入时只动画新增项
                key(e.time + e.tag + e.text) {
                    val p by animateFloatAsState(
                        targetValue = 1f,
                        animationSpec = tween(Eva.T2, easing = Eva.EASE),
                        label = "logIn",
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .graphicsLayer {
                                alpha = p
                                translationY = (1f - p) * 8.dp.toPx()
                            }
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = e.time,
                            color = Eva.TEXT3,
                            fontFamily = Eva.MONO,
                            fontSize = 11.sp,
                            maxLines = 1,
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = e.tag,
                            color = when (e.tag) {
                                "ERR" -> Eva.RED
                                "TX" -> Eva.ORANGE
                                "RX" -> Eva.GREEN
                                else -> Eva.PURPLE
                            },
                            fontFamily = Eva.MONO,
                            fontSize = 11.sp,
                            maxLines = 1,
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = e.text,
                            color = Eva.TEXT2,
                            fontFamily = Eva.MONO,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
}

/**
 * 遥测条：右对齐、10sp、灰。
 * 测不到的字段显示 "--"，绝不编造数值（丢包率在应用层不可测，恒为 "--"）。
 */
@Composable
fun TelemetryBar(t: Telemetry, modifier: Modifier = Modifier) {
    val rate = if (t.rateBytesPerSec > 0) {
        "${FileHelper.formatSize(t.rateBytesPerSec)}/s"
    } else "--"
    // 五个字段单行必然溢出（10sp 等宽约 6dp/字符 + 间距 > 320dp 可用宽），
    // 故固定两行均分，避免自动换行后最后一项孤悬一行。
    val line1 = listOf(
        "CONN" to (t.connectMs?.let { "${it}ms" } ?: "--"),
        "RATE" to rate,
        "LOSS" to (t.lossPct?.let { "${it}%" } ?: "--"),
    )
    val line2 = listOf(
        "CHUNK" to if (t.chunks > 0) {
            "${t.chunk.toString().padStart(2, '0')}/${t.chunks}"
        } else "--",
        "CIPHER" to t.cipher,
    )
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        listOf(line1, line2).forEach { line ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                line.forEachIndexed { i, (k, v) ->
                    if (i > 0) Spacer(Modifier.width(14.dp))
                    Text(
                        text = k,
                        color = Eva.TEXT3,
                        fontFamily = Eva.MONO,
                        fontSize = 10.sp,
                        maxLines = 1,
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = v,
                        color = Eva.TEXT2,
                        fontFamily = Eva.MONO,
                        fontSize = 10.sp,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

// ============================ 容器 ============================

/**
 * 单层容器：1px #26262C 描边 + 左上 14px 斜切。
 * 契约禁止嵌套 —— 内部不要再套 Panel/边框。
 */
@Composable
fun EvaPanel(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(Eva.SHAPE)
            .background(Eva.BG1)
            .border(1.dp, Eva.LINE, Eva.SHAPE)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        content = content,
    )
}
