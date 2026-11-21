package com.example.besoplayer.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

@Composable
fun ScaledButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    colors: ButtonColors = ButtonDefaults.buttonColors(),
    shape: androidx.compose.ui.graphics.Shape = ButtonDefaults.shape,
    content: @Composable RowScope.() -> Unit
) {
    var isFocused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (isFocused) 1.08f else 1f, label = "scale")
    
    Button(
        onClick = onClick,
        modifier = modifier
            .scale(scale)
            .onFocusChanged { isFocused = it.isFocused }
            .then(if (isFocused) Modifier.border(2.dp, Color.White, shape) else Modifier),
        enabled = enabled,
        colors = colors,
        shape = shape,
        content = content
    )
}

@Composable
fun ScaledOutlinedButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    colors: ButtonColors = ButtonDefaults.outlinedButtonColors(),
    shape: androidx.compose.ui.graphics.Shape = ButtonDefaults.shape,
    border: BorderStroke? = ButtonDefaults.outlinedButtonBorder,
    content: @Composable RowScope.() -> Unit
) {
    var isFocused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (isFocused) 1.08f else 1f, label = "scale")
    
    OutlinedButton(
        onClick = onClick,
        modifier = modifier
            .scale(scale)
            .onFocusChanged { isFocused = it.isFocused }
            .then(if (isFocused) Modifier.border(2.dp, Color.White, shape) else Modifier),
        enabled = enabled,
        colors = colors,
        shape = shape,
        border = if (isFocused) BorderStroke(2.dp, Color.White) else border,
        content = content
    )
}

@Composable
fun ScaledIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    colors: IconButtonColors = IconButtonDefaults.iconButtonColors(),
    autoHighlight: Boolean = true,
    content: @Composable () -> Unit
) {
    var isFocused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (isFocused) 1.25f else 1f, label = "scale")
    
    CompositionLocalProvider(
        LocalContentColor provides if (isFocused && autoHighlight) Color.White else LocalContentColor.current
    ) {
        IconButton(
            onClick = onClick,
            modifier = modifier
                .scale(scale)
                .onFocusChanged { isFocused = it.isFocused }
                // 21/11/2026 : un voile blanc à 25 % ne se voyait presque pas sur la télé (curseur « perdu »).
                // Même repère que les cartes et le menu : couleur principale et contour blanc.
                .then(
                    if (isFocused) Modifier
                        .background(MaterialTheme.colorScheme.primary, RoundedCornerShape(50))
                        .border(2.dp, Color.White, RoundedCornerShape(50))
                    else Modifier
                ),
            enabled = enabled,
            colors = colors,
            content = content
        )
    }
}

@Composable
fun ScaledTextButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    colors: ButtonColors = ButtonDefaults.textButtonColors(),
    shape: androidx.compose.ui.graphics.Shape = ButtonDefaults.shape,
    content: @Composable RowScope.() -> Unit
) {
    var isFocused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (isFocused) 1.1f else 1f, label = "scale")
    
    TextButton(
        onClick = onClick,
        modifier = modifier
            .scale(scale)
            .onFocusChanged { isFocused = it.isFocused }
            .then(if (isFocused) Modifier.background(Color.White.copy(alpha = 0.1f), shape) else Modifier),
        enabled = enabled,
        colors = colors,
        shape = shape,
        content = content
    )
}
