package com.example.besoplayer.ui.components

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp

@androidx.media3.common.util.UnstableApi
@Composable
fun TvTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    isError: Boolean = false,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    singleLine: Boolean = true,
    trailingIcon: @Composable (() -> Unit)? = null
) {
    val viewModel = com.example.besoplayer.viewmodel.LocalPlayerViewModel.current
    var isFocused by remember { mutableStateOf(false) }

    if (isFocused && viewModel != null) {
        val remoteInput by viewModel.remoteText.collectAsState(initial = null)
        LaunchedEffect(Unit) {
            viewModel.setImeActive(true)
        }
        DisposableEffect(Unit) {
            onDispose { viewModel.setImeActive(false) }
        }

        LaunchedEffect(remoteInput) {
            remoteInput?.let { onValueChange(it) }
        }
        
        LaunchedEffect(value) {
            viewModel.updateCurrentInputText(value)
        }
    }

    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { 
            Text(
                text = label,
                color = if (isFocused) Color.White else Color.Gray,
                fontWeight = if (isFocused) FontWeight.Bold else FontWeight.Normal
            )
        },
        modifier = modifier
            .fillMaxWidth()
            .onFocusChanged { state -> isFocused = state.isFocused }
            .border(
                width = if (isFocused) 3.dp else 1.dp,
                color = if (isFocused) Color.White else Color.White.copy(alpha = 0.2f),
                shape = RoundedCornerShape(8.dp)
            ),
        shape = RoundedCornerShape(8.dp),
        isError = isError,
        visualTransformation = visualTransformation,
        keyboardOptions = keyboardOptions,
        keyboardActions = keyboardActions,
        singleLine = singleLine,
        trailingIcon = trailingIcon,
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = Color.White,
            unfocusedBorderColor = Color.Transparent,
            focusedTextColor = Color.White,
            unfocusedTextColor = Color.White,
            cursorColor = MaterialTheme.colorScheme.primary,
            focusedContainerColor = Color.White.copy(alpha = 0.15f),
            unfocusedContainerColor = Color.Transparent
        )
    )
}
