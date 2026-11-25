package io.github.sobakah.jewelcase.mobile.ui.components

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.sobakah.jewelcase.mobile.ui.covers.Cover

/**
 * The sheet for choosing a picture: an artist's (`ArtistPictureSheet`) and a playlist's cover
 * (`PlaylistCoverSheet`), the same for both (the owner, 2026-11-25): a title, *Automatic* as a
 * radio row, sections of pictures in rows, and a photo of one's own last.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PictureSheet(title: String, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        val scroll = rememberScrollState()
        val atTop = { scroll.value == 0 }
        Column(
            Modifier.sheetScroll(rememberSheetScroll(atTop), atTop)
                .verticalScroll(scroll)
                .navigationBarsPadding()
                .padding(bottom = 16.dp)
        ) {
            Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 24.dp))
            content()
        }
    }
}

/** *Automatic* at the top of a [PictureSheet], marked while nothing else is chosen. */
@Composable
fun AutomaticChoice(title: String, body: String, selected: Boolean, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = { Text(body) },
        leadingContent = { RadioButton(selected = selected, onClick = null) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.clickable(onClick = onClick)
    )
}

@Composable
fun PictureSection(title: String) {
    Text(
        title,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 16.dp, bottom = 8.dp).semantics { heading() }
    )
}

@Composable
fun PictureNote(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 24.dp)
    )
}

@Composable
fun PictureAsking() {
    Row(Modifier.padding(horizontal = 24.dp)) { DelayedLoadingIndicator() }
}

/** One picture to choose: a library cover ([coverKey]) or an image's address ([url]). */
data class PictureChoice(
    val id: String,
    val url: String? = null,
    val coverKey: String? = null,
    val label: String? = null
)

/**
 * Pictures in a row, scrolled sideways; the chosen one ringed. [shape]: round for artists, a
 * rounded square for covers.
 */
@Composable
fun PictureChoices(
    choices: List<PictureChoice>,
    chosen: String?,
    shape: Shape,
    placeholder: Int,
    onChoose: (PictureChoice) -> Unit
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 24.dp)
    ) {
        choices.forEach { choice ->
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.width(96.dp).clip(MaterialTheme.shapes.medium).clickable { onChoose(choice) }
            ) {
                val ring = if (choice.id == chosen) {
                    Modifier.border(3.dp, MaterialTheme.colorScheme.primary, shape)
                } else {
                    Modifier
                }
                Cover(
                    choice.coverKey,
                    shape,
                    Modifier.size(88.dp).then(ring),
                    imageUrl = choice.url,
                    placeholder = placeholder
                )
                choice.label?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
            }
        }
    }
}

/** *Choose From Your Photos…* at the end of a [PictureSheet]. */
@Composable
fun OwnPictureButton(label: String, onClick: () -> Unit) {
    OutlinedButton(onClick = onClick, modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp)) {
        Text(label)
    }
}
