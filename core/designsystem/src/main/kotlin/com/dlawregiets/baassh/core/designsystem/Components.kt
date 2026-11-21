package com.dlawregiets.baassh.core.designsystem

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp

@Composable
fun BaasshButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    primary: Boolean = true,
    enabled: Boolean = true,
    icon: ImageVector? = null,
) {
    val background = if (primary) BaasshColors.Cyan else BaasshColors.SurfaceRaised
    val textColor = if (primary) BaasshColors.Void else BaasshColors.TextSoft
    Row(
        modifier = modifier
            .height(44.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(background)
            .border(
                BorderStroke(1.dp, if (primary) Color.Transparent else BaasshColors.LineStrong),
                RoundedCornerShape(12.dp),
            )
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = textColor, modifier = Modifier.size(16.dp))
            Spacer(Modifier.size(7.dp))
        }
        Text(
            text = text,
            color = textColor,
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun BaasshCard(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(BaasshColors.Surface)
            .border(1.dp, BaasshColors.Line, RoundedCornerShape(16.dp))
            .padding(14.dp),
    ) {
        content()
    }
}

@Composable
fun BaasshChip(
    text: String,
    color: Color = BaasshColors.Muted,
    background: Color = BaasshColors.SurfaceRaised,
    modifier: Modifier = Modifier,
) {
    Text(
        text = text.uppercase(),
        color = color,
        style = MaterialTheme.typography.labelSmall,
        modifier = modifier
            .clip(RoundedCornerShape(5.dp))
            .background(background)
            .padding(horizontal = 6.dp, vertical = 3.dp),
    )
}

@Composable
fun BaasshSectionLabel(text: String, trailing: String? = null) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 2.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text.uppercase(), color = BaasshColors.Dim, style = MaterialTheme.typography.labelSmall)
        if (trailing != null) {
            Text(trailing, color = BaasshColors.Muted, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
fun BaasshStatus(label: String, color: Color = BaasshColors.Lime) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .size(6.dp)
                .clip(RoundedCornerShape(50))
                .background(color),
        )
        Spacer(Modifier.size(5.dp))
        Text(label, color = color, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
fun BaasshKeycap(
    text: String,
    active: Boolean = false,
    modifier: Modifier = Modifier,
    height: Dp = 30.dp,
    fontSize: TextUnit? = null,
) {
    Box(
        modifier = modifier
            .semantics { if (active) stateDescription = "Active" }
            .size(width = height * 1.6f, height = height)
            .clip(RoundedCornerShape(7.dp))
            .background(if (active) BaasshColors.Cyan else BaasshColors.SurfaceRaised)
            .border(
                1.dp,
                if (active) BaasshColors.Cyan else BaasshColors.LineStrong,
                RoundedCornerShape(7.dp),
            ),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = if (active) BaasshColors.Void else BaasshColors.TextSoft,
            style = if (fontSize != null) {
                MaterialTheme.typography.labelSmall.copy(fontSize = fontSize)
            } else {
                MaterialTheme.typography.labelSmall
            },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
    }
}
