package io.github.sobakah.jewelcase.mobile.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.TopAppBarColors
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.sobakah.jewelcase.mobile.ui.player.CoverTheme
import io.github.sobakah.jewelcase.mobile.ui.player.LocalCoverColors
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Where a page's cover and header are, for [DiscSheen] (the page's coordinates). Read while
 * drawing only, so scrolling redraws the sheen without composing the page again.
 */
@Stable
class SheenState {
    internal var page: LayoutCoordinates? = null
    internal var center by mutableStateOf<Offset?>(null)
    internal var coverRadius by mutableStateOf(0f)
    internal var bottom by mutableStateOf(0f)

    /** On the page's large cover or picture: the rings and the sheen centre on it. */
    fun Modifier.sheenCover(): Modifier = onGloballyPositioned { cover ->
        val page = page?.takeIf { it.isAttached } ?: return@onGloballyPositioned
        val topLeft = page.localPositionOf(cover, Offset.Zero)
        center = topLeft + Offset(cover.size.width / 2f, cover.size.height / 2f)
        coverRadius = minOf(cover.size.width, cover.size.height) / 2f
    }

    /** On the header the sheen lies behind: it fades out at the header's lower edge. */
    fun Modifier.sheenHeader(): Modifier = onGloballyPositioned { header ->
        val page = page?.takeIf { it.isAttached } ?: return@onGloballyPositioned
        bottom = page.localPositionOf(header, Offset.Zero).y + header.size.height
    }
}

/**
 * A page's header with the sheen behind it: [content] marks its cover with `sheenCover()`.
 * The sheen goes when the header leaves the list (scrolled far away).
 */
@Composable
fun SheenHeader(state: SheenState, modifier: Modifier = Modifier, content: @Composable SheenState.() -> Unit) {
    DisposableEffect(state) {
        onDispose {
            state.center = null
            state.bottom = 0f
        }
    }
    Box(with(state) { modifier.sheenHeader() }) { state.content() }
}

/**
 * An album, artist or playlist page in its cover's colours (as the player, DESIGN.md §7.1),
 * with the [DiscSheen] behind its header. The page's bar should be [sheenBarColors], in a
 * [CoverPageLayout], so the sheen shows through it up to the status bar.
 */
@Composable
fun CoverPage(coverKey: String?, imageUrl: String?, content: @Composable BoxScope.(SheenState) -> Unit) {
    CoverTheme(coverKey, imageUrl) {
        val sheen = remember { SheenState() }
        Surface(color = MaterialTheme.colorScheme.background) {
            Box(Modifier.fillMaxSize().onGloballyPositioned { sheen.page = it }) {
                DiscSheen(sheen, Modifier.fillMaxSize())
                content(sheen)
            }
        }
    }
}

/** A cover page's bar: clear, over the list ([CoverPageLayout]). */
@Composable
fun sheenBarColors(): TopAppBarColors =
    TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent, scrolledContainerColor = Color.Transparent)

/**
 * A cover page's [bar] (and what goes with it, such as a banner) over its list: the list runs
 * on behind the bar, so a cover scrolled up stays in sight under it (the owner, 2026-11-26)
 * instead of being cut off at the bar's edge. Once the list has [scrolled], a fade in the
 * sheen's tint lies behind the bar and a little below it, so its buttons stay readable over a
 * light cover. [content] gets the bar's height, to start its list below it.
 */
@Composable
fun CoverPageLayout(
    scrolled: Boolean,
    bar: @Composable ColumnScope.() -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable (top: Dp) -> Unit
) {
    val tint = sheenTint()
    val shown by animateFloatAsState(
        if (scrolled) 1f else 0f,
        MaterialTheme.motionScheme.defaultEffectsSpec(),
        label = "fade"
    )
    SubcomposeLayout(modifier.fillMaxSize()) { constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val bars = subcompose(CoverSlot.Bar) {
            Column(
                Modifier.fillMaxWidth().testTag(COVER_BAR_TAG).drawBehind {
                    if (shown > 0f) drawBarFade(tint, shown, BAR_FADE.toPx())
                },
                content = bar
            )
        }.map { it.measure(loose) }
        val top = bars.maxOfOrNull { it.height } ?: 0
        val body = subcompose(CoverSlot.Content) { content(top.toDp()) }.map { it.measure(constraints) }
        layout(constraints.maxWidth, constraints.maxHeight) {
            body.forEach { it.place(0, 0) }
            bars.forEach { it.place(0, 0) }
        }
    }
}

private enum class CoverSlot { Bar, Content }

/** Pull to refresh on a cover page: the indicator comes out below the bar ([top]), not behind it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BoxScope.CoverPageIndicator(state: PullToRefreshState, refreshing: Boolean, top: Dp) {
    PullToRefreshDefaults.Indicator(
        state = state,
        isRefreshing = refreshing,
        modifier = Modifier.align(Alignment.TopCenter).padding(top = top)
    )
}

/** The test tag of a [CoverPageLayout]'s bar. */
const val COVER_BAR_TAG = "cover-bar"

/** How far the fade reaches below the bar. */
private val BAR_FADE = 28.dp

/**
 * The fade behind a cover page's bar: nearly the tint under the status bar, half of it at the
 * bar's lower edge, nothing [below] it. [shown] (0 to 1) fades it in when the list scrolls.
 */
internal fun DrawScope.drawBarFade(tint: Color, shown: Float, below: Float) {
    val height = size.height + below
    val edge = size.height / height
    drawRect(
        Brush.verticalGradient(
            0f to tint.copy(alpha = BAR_FADE_TOP * shown),
            edge to tint.copy(alpha = BAR_FADE_EDGE * shown),
            1f to tint.copy(alpha = 0f),
            endY = height
        ),
        size = Size(size.width, height)
    )
}

private const val BAR_FADE_TOP = 0.88f
private const val BAR_FADE_EDGE = 0.55f

/** The cover's colour at a low tone, as a case's tray behind the disc: the sheen's ground. */
@Composable
fun sheenTint(): Color = lerp(MaterialTheme.colorScheme.background, MaterialTheme.colorScheme.primary, 0.22f)

/**
 * The look behind a page's header, a nod to the disc in a jewel case (the owner's choice
 * of 2026-11-25 over Oto Music's streaks): the cover's colours fading into the page, fine
 * concentric grooves centred on the cover like a CD's data side, and the "bow tie" of light a
 * disc throws: two opposite wedges of colour, here in hues near the cover's, turning a little
 * as the page scrolls. It fades out at the header's lower edge.
 */
@Composable
fun DiscSheen(state: SheenState, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    // Deep rather than pale: the cover's colour at a low tone, as a case's tray behind the disc.
    val tint = sheenTint()
    val groove = scheme.onSurface
    val cover = LocalCoverColors.current
    val hues = remember(scheme.primary, scheme.tertiary, cover) { sheenHues(scheme.primary, scheme.tertiary, cover) }
    Canvas(modifier.graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }) {
        val center = state.center ?: return@Canvas
        val bottom = state.bottom.coerceAtLeast(center.y + state.coverRadius)
        if (bottom <= 0f) return@Canvas
        val fadeStart = (bottom - 160.dp.toPx()).coerceAtLeast(0f)

        // The cover's colours, from behind the status bar to the header's end.
        drawRect(Brush.verticalGradient(0f to tint, 1f to tint.copy(alpha = 0f), startY = fadeStart, endY = bottom))
        drawRect(tint, size = size.copy(height = fadeStart))

        // The grooves: thin rings, brighter and dimmer in bands as a disc's tracks are.
        val outer = hypot(size.width, maxOf(center.y, bottom - center.y)) + 8.dp.toPx()
        val step = 3.dp.toPx()
        val stroke = Stroke(width = 0.7.dp.toPx())
        var r = state.coverRadius + 6.dp.toPx()
        var i = 0
        while (r < outer) {
            val band = 0.5f + 0.5f * sin(i * 0.37f) * sin(i * 0.071f)
            drawCircle(groove.copy(alpha = 0.025f + 0.05f * band), r, center, style = stroke)
            r += step
            i++
        }

        // The bow tie of light, turning with the scroll (the cover's place on the page).
        val turn = (center.y / size.height) * 40f
        rotate(turn - 30f, center) {
            val clear = Color.Transparent
            drawCircle(
                Brush.sweepGradient(
                    0.00f to clear,
                    0.04f to hues[0],
                    0.09f to hues[1],
                    0.14f to hues[2],
                    0.19f to hues[3],
                    0.24f to clear,
                    0.50f to clear,
                    0.54f to hues[0],
                    0.59f to hues[1],
                    0.64f to hues[2],
                    0.69f to hues[3],
                    0.74f to clear,
                    1.00f to clear,
                    center = center
                ),
                outer,
                center
            )
        }
        // The light is strongest near the disc and fades away from it.
        drawCircle(
            Brush.radialGradient(
                0f to Color.Black,
                0.35f to Color.Black,
                1f to Color.Black.copy(alpha = 0.15f),
                center = center,
                radius = outer
            ),
            outer,
            center,
            blendMode = BlendMode.DstIn
        )
        // Everything ends at the header's lower edge.
        drawRect(
            Brush.verticalGradient(0f to Color.Black, 1f to Color.Transparent, startY = fadeStart, endY = bottom),
            blendMode = BlendMode.DstIn
        )
        drawRect(Color.Transparent, topLeft = Offset(0f, bottom), blendMode = BlendMode.Clear)
    }
}

/**
 * Four colours for the wedges. A disc's rainbow is a spread of hues (here around the scheme's);
 * with the cover's main colours known ([cover], `LocalCoverColors`), the light takes mostly
 * those, lifted to light tones, with a little of the rainbow left (the owner, 2026-11-25: the
 * cover's colours should count for more; a white, black or grey cover showed only a rainbow).
 * So a grey cover shines silvery with a hint of colour, a colourful one in its own colours.
 */
internal fun sheenHues(primary: Color, tertiary: Color, cover: List<Color> = emptyList()): List<Color> {
    val hsv = FloatArray(3)
    android.graphics.Color.colorToHSV(primary.toArgb(), hsv)
    val third = FloatArray(3)
    android.graphics.Color.colorToHSV(tertiary.toArgb(), third)
    val saturation = maxOf(hsv[1], 0.55f)
    fun hue(shift: Float) =
        Color(android.graphics.Color.HSVToColor(floatArrayOf((hsv[0] + shift + 360f) % 360f, saturation, 1f)))
    val rainbow = listOf(
        hue(-50f),
        hue(0f),
        Color(android.graphics.Color.HSVToColor(floatArrayOf(third[0], maxOf(third[1], 0.45f), 1f))),
        hue(70f)
    )
    val alphas = listOf(0.20f, 0.36f, 0.30f, 0.18f)
    return rainbow.mapIndexed { i, colour ->
        val mixed = if (cover.isEmpty()) colour else lerp(colour, lifted(cover[i % cover.size]), COVER_SHARE)
        mixed.copy(alpha = alphas[i])
    }
}

/** A cover's colour as light on the page: its hue and saturation, at least [LIFTED_VALUE] bright. */
private fun lifted(colour: Color): Color {
    val hsv = FloatArray(3)
    android.graphics.Color.colorToHSV(colour.toArgb(), hsv)
    hsv[2] = maxOf(hsv[2], LIFTED_VALUE)
    return Color(android.graphics.Color.HSVToColor(hsv))
}

/** How much of a wedge's light is the cover's colour (the rest the rainbow's). */
private const val COVER_SHARE = 0.7f
private const val LIFTED_VALUE = 0.92f
