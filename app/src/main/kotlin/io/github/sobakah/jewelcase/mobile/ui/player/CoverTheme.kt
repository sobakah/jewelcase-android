package io.github.sobakah.jewelcase.mobile.ui.player

import android.content.Context
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import coil3.SingletonImageLoader
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import com.materialkolor.DynamicMaterialExpressiveTheme
import com.materialkolor.PaletteStyle
import com.materialkolor.ktx.themeColorOrNull
import io.github.sobakah.jewelcase.mobile.ui.covers.CoverKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The player's colours from the song's cover (DESIGN.md §7.1): Material Color Utilities'
 * content scheme (MaterialKolor's `PaletteStyle.Content`), seeded with the cover's theme colour,
 * light or dark as the system is, animated from one song's to the next. Until a cover's colour
 * is known, the last one stays; without any, the app's own colour is the seed. Also the
 * colours of album, artist and playlist pages (`CoverPage`). MaterialKolor's
 * expressive theme needs `ExperimentalMaterial3ExpressiveApi`.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun CoverTheme(coverKey: String?, imageUrl: String?, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val model: Any? = coverKey?.let(::CoverKey) ?: imageUrl
    val appSeed = MaterialTheme.colorScheme.primary
    // A page opened again starts in its colours (no fade from the app's).
    var look by remember { mutableStateOf(model?.let { synchronized(looks) { looks[it] } }) }
    LaunchedEffect(model) {
        look = model?.let { coverLook(context, it) } ?: if (model == null) null else look
    }
    DynamicMaterialExpressiveTheme(
        seedColor = look?.seed ?: appSeed,
        motionScheme = MotionScheme.expressive(),
        isDark = isSystemInDarkTheme(),
        style = PaletteStyle.Content,
        animate = true
    ) {
        CompositionLocalProvider(LocalCoverColors provides look?.colors.orEmpty(), content = content)
    }
}

/** A cover's theme colour (the scheme's seed) and its main colours ([coverPalette]). */
private class CoverLook(val seed: Color, val colors: List<Color>)

/**
 * The main colours of the cover whose [CoverTheme] this is, the most common first (empty: not
 * known yet, or no cover): the pages' sheen mixes them into its light.
 */
val LocalCoverColors = staticCompositionLocalOf { emptyList<Color>() }

/** The look of a cover (a library cover key or Spotify's image), from a small copy. */
private suspend fun coverLook(context: Context, model: Any): CoverLook? = withContext(Dispatchers.IO) {
    // Read-only in the memory cache: the small copy mustn't stand in for the full cover.
    val request = ImageRequest.Builder(context).data(model).size(SEED_SIZE).allowHardware(false)
        .memoryCachePolicy(CachePolicy.READ_ONLY).build()
    val result = SingletonImageLoader.get(context).execute(request) as? SuccessResult ?: return@withContext null
    val bitmap = result.image.toBitmap()
    val pixels = IntArray(bitmap.width * bitmap.height)
    bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
    val colors = coverPalette(pixels).map(::Color)
    // A cover without a clear colour (mostly white, black or grey) has no theme colour: its most
    // common colour seeds a quiet scheme then, and its colours still reach the sheen.
    val seed = bitmap.asImageBitmap().themeColorOrNull() ?: colors.firstOrNull() ?: return@withContext null
    CoverLook(seed, colors).also { synchronized(looks) { looks.put(model, it) } }
}

/** The covers' looks found while the app runs: pages opened again start in theirs. */
private val looks = android.util.LruCache<Any, CoverLook>(LOOKS_KEPT)
private const val LOOKS_KEPT = 200

private const val SEED_SIZE = 112
