package io.github.engmohamedhosny.routerpage.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.engmohamedhosny.routerpage.ui.theme.RouterPageTheme

/** Test tag of one picture's tile. */
fun routerArtTileTag(image: RouterImage): String = "router-art-${image.id}"

/**
 * Every router picture, one scrolling row per desktop group. Only the tiles on screen are composed,
 * so only their bitmaps are decoded.
 *
 * @param tileBackground the fill of a tile
 * @param label a tile's spoken name, from its 1-based number across all groups
 * @param bleed lets a row run to the screen's edge past the caller's padding
 */
@Composable
fun RouterArtPicker(
    selected: RouterImage,
    onSelect: (RouterImage) -> Unit,
    tileSize: Dp,
    tileRadius: Dp,
    tileBackground: Color,
    label: @Composable (Int) -> String,
    modifier: Modifier = Modifier,
    bleed: Modifier = Modifier,
) {
    val palette = RouterPageTheme.palette
    val shape = RoundedCornerShape(tileRadius)
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        RouterArtGroup.entries.forEach { group ->
            val images = RouterImage.entries.filter { it.group == group }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(group.name, style = rpStyle(11.5f, FontWeight.Bold, palette.muted))
                // the chosen picture is in view when the picker opens
                val state = rememberLazyListState((images.indexOf(selected) - 1).coerceAtLeast(0))
                LazyRow(
                    state = state,
                    modifier = bleed.fillMaxWidth(),
                    contentPadding = PaddingValues(end = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    itemsIndexed(images, key = { _, image -> image.id }) { _, image ->
                        val isSelected = image == selected
                        val description = label(image.ordinal + 1)
                        Box(
                            Modifier
                                .size(tileSize)
                                .testTag(routerArtTileTag(image))
                                .clip(shape)
                                .background(tileBackground)
                                .border(
                                    if (isSelected) 2.dp else 1.dp,
                                    if (isSelected) palette.accent else palette.glassLine,
                                    shape,
                                )
                                .clickable(role = Role.RadioButton) { onSelect(image) }
                                .semantics {
                                    this.selected = isSelected
                                    contentDescription = description
                                }
                                .padding(5.dp),
                        ) {
                            RouterArt(image, Modifier.fillMaxSize())
                        }
                    }
                }
            }
        }
    }
}
