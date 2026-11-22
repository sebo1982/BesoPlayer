package be.sebo.besoplayer.ui

import androidx.annotation.OptIn
import androidx.compose.runtime.Composable
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.media3.common.util.UnstableApi
import be.sebo.besoplayer.ui.screens.MainPlayerScreen
import be.sebo.besoplayer.viewmodel.PlayerViewModel

@OptIn(UnstableApi::class)
@Composable
fun VideoPlayerScreen(
    viewModel: PlayerViewModel = hiltViewModel()
) {
    // Rediriger vers l'écran principal unifié qui gère la navigation et le player
    MainPlayerScreen(viewModel = viewModel)
}
