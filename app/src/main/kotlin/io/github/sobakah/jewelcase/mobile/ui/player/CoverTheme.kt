package io.github.sobakah.jewelcase.mobile.ui.player

import android.content.Context
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
    var seed by remember { mutableStateOf(model?.let { synchronized(seeds) { seeds[it] } }) }
    LaunchedEffect(model) {
        seed = model?.let { coverSeed(context, it) } ?: if (model == null) null else seed
    }
    DynamicMaterialExpressiveTheme(
        seedColor = seed ?: appSeed,
        motionScheme = MotionScheme.expressive(),
        isDark = isSystemInDarkTheme(),
        style = PaletteStyle.Content,
        animate = true,
        content = content
    )
}

/** The theme colour of a cover (a library cover key or Spotify's image), from a small copy. */
private suspend fun coverSeed(context: Context, model: Any): Color? = withContext(Dispatchers.IO) {
    // Read-only in the memory cache: the small copy mustn't stand in for the full cover.
    val request = ImageRequest.Builder(context).data(model).size(SEED_SIZE).allowHardware(false)
        .memoryCachePolicy(CachePolicy.READ_ONLY).build()
    val result = SingletonImageLoader.get(context).execute(request) as? SuccessResult ?: return@withContext null
    result.image.toBitmap().asImageBitmap().themeColorOrNull()?.also { synchronized(seeds) { seeds.put(model, it) } }
}

/** The covers' colours found while the app runs: pages opened again start in theirs. */
private val seeds = android.util.LruCache<Any, Color>(SEEDS_KEPT)
private const val SEEDS_KEPT = 200

private const val SEED_SIZE = 112
