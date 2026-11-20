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
 * The fence from the logo, standing alone. Use it where the sheep's wool cluster
 * is too detailed to read (the lock screen at small sizes).
 */
@Composable
fun BaasshFenceMark(
    size: Dp,
    modifier: Modifier = Modifier,
) = MarkImage(R.drawable.baassh_fence, size, modifier)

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
