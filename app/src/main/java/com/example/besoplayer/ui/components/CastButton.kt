package com.example.besoplayer.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.mediarouter.app.MediaRouteButton
import com.google.android.gms.cast.framework.CastButtonFactory
import android.view.ContextThemeWrapper
import android.util.Log

@Composable
fun CastButton(
    modifier: Modifier = Modifier,
    color: androidx.compose.ui.graphics.Color = androidx.compose.ui.graphics.Color.White
) {
    AndroidView(
        factory = { context ->
            // Utiliser un ContextThemeWrapper pour s'assurer d'avoir un thème AppCompat solide
            val themedContext = ContextThemeWrapper(context, androidx.appcompat.R.style.Theme_AppCompat_NoActionBar)
            MediaRouteButton(themedContext).apply {
                try {
                    CastButtonFactory.setUpMediaRouteButton(themedContext, this)
                } catch (e: Exception) {
                    Log.e("CastButton", "Error setting up MediaRouteButton", e)
                }
            }
        },
        modifier = modifier
    )
}
