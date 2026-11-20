package com.dlawregiets.baassh.core.designsystem

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp

/** The BaaSSH sheep mark. Decorative unless a caller supplies a description. */
@Composable
fun BaasshMark(
    size: Dp,
    modifier: Modifier = Modifier,
) = MarkImage(R.drawable.baassh_sheep, size, modifier)

/**
 * Black-and-white sheep outline mark: wool cloud, head, ear, and legs. Wool
 * fill is white so internal overlaps render clean against the stroke; draw it
 * on a white tile. Use it on a light tile where the full-color sheep is too
 * muddy to read — notably the lock screen.
 */
@Composable
fun BaasshSheepOutlineMark(
    size: Dp,
    modifier: Modifier = Modifier,
) = MarkImage(R.drawable.baassh_sheep_outline, size, modifier)

@Composable
private fun MarkImage(
    @DrawableRes res: Int,
    size: Dp,
    modifier: Modifier,
) {
    Image(
        painter = painterResource(res),
        contentDescription = null,
        modifier = modifier.size(size),
    )
}
