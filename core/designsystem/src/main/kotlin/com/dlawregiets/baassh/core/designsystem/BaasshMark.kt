package com.dlawregiets.baassh.core.designsystem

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
) {
    Image(
        painter = painterResource(R.drawable.baassh_sheep),
        contentDescription = null,
        modifier = modifier.size(size),
    )
}
