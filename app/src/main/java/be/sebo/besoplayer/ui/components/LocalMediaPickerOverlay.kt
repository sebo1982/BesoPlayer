package be.sebo.besoplayer.ui.components

import android.Manifest
import android.content.Context
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.OpenableColumns
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderSpecial
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SdStorage
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import be.sebo.besoplayer.data.model.PlaylistItem
import be.sebo.besoplayer.util.DeviceUtils
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val VIDEO_EXTENSIONS = setOf(
    "mp4", "mkv", "avi", "mov", "wmv", "flv", "ts", "m3u8",
    "m4v", "3gp", "webm", "mpg", "mpeg", "vob", "ogv", "divx", "asf", "rm", "rmvb"
)

private fun formatFileSize(bytes: Long): String {
    if (bytes <= 0) return "0 o"
    val units = arrayOf("o", "Ko", "Mo", "Go", "To")
    val digitGroups = (Math.log10(bytes.toDouble()) / Math.log10(1024.0)).toInt()
    val value = bytes / Math.pow(1024.0, digitGroups.toDouble())
    return String.format(Locale.getDefault(), "%.1f %s", value, units[digitGroups])
}

private fun formatDate(timestamp: Long): String {
    val sdf = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault())
    return sdf.format(Date(timestamp))
}

private fun getFileNameFromUri(context: Context, uri: Uri): String {
    var name = "Média local"
    if (uri.scheme == "content") {
        try {
            context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (nameIndex != -1 && cursor.moveToFirst()) {
                    val displayName = cursor.getString(nameIndex)
                    if (!displayName.isNullOrBlank()) {
                        name = displayName
                    }
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    } else if (uri.scheme == "file") {
        uri.path?.let { path ->
            val file = File(path)
            if (file.name.isNotBlank()) {
                name = file.name
            }
        }
    }
    return name
}

@Composable
fun LocalMediaPickerOverlay(
    onDismiss: () -> Unit,
    onMediaSelected: (PlaylistItem) -> Unit
) {
    val context = LocalContext.current
    val isTv = remember { DeviceUtils.isTv(context) }
    val configuration = LocalConfiguration.current
    val isPortrait = configuration.orientation == Configuration.ORIENTATION_PORTRAIT

    // Launcher pour le sélecteur de document système (SAF)
    // OpenDocument plutôt que GetContent : l'accès au fichier peut être conservé,
    // pour relire la vidéo depuis l'historique après un redémarrage.
    val safLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        uri?.let {
            try {
                context.contentResolver.takePersistableUriPermission(it, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (e: Exception) {
                android.util.Log.w("LocalMediaPicker", "Accès durable au fichier refusé par le système")
            }
            val name = getFileNameFromUri(context, it)
            val localItem = PlaylistItem(
                // Même identifiant pour le même fichier : pas de doublon dans l'historique
                id = "local_${it.toString().hashCode()}",
                title = name,
                url = it.toString(),
                isMovie = true,
                group = "Médias locaux",
                logo = null
            )
            onMediaSelected(localItem)
        }
    }

    // Ouvre le sélecteur de fichiers du système. Certaines télés Android n'en ont pas :
    // on le dit au lieu de fermer l'appli, et l'explorateur intégré reste disponible.
    val openSystemPicker: () -> Unit = {
        try {
            safLauncher.launch(arrayOf("video/*"))
        } catch (e: android.content.ActivityNotFoundException) {
            android.widget.Toast.makeText(
                context,
                "Pas de sélecteur de fichiers sur cet appareil : choisis la vidéo dans la liste.",
                android.widget.Toast.LENGTH_LONG
            ).show()
        }
    }

    // Gestion de la permission de stockage
    var hasPermission by remember {
        mutableStateOf(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                ContextCompat.checkSelfPermission(context, Manifest.permission.READ_MEDIA_VIDEO) == android.content.pm.PackageManager.PERMISSION_GRANTED
            } else {
                ContextCompat.checkSelfPermission(context, Manifest.permission.READ_EXTERNAL_STORAGE) == android.content.pm.PackageManager.PERMISSION_GRANTED
            }
        )
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        val granted = permissions.values.any { it }
        if (granted) {
            hasPermission = true
        }
    }

    // Détermination du dossier initial
    val defaultPath = remember {
        val extStorage = Environment.getExternalStorageDirectory()
        if (extStorage != null && extStorage.exists()) extStorage.absolutePath else "/storage/emulated/0"
    }

    var currentPath by remember { mutableStateOf(defaultPath) }

    // Obtenir la liste des racines/raccourcis de stockage
    val storageRoots = remember {
        val list = mutableListOf<Pair<String, String>>()
        val primary = Environment.getExternalStorageDirectory()
        if (primary != null && primary.exists()) {
            list.add("Stockage interne" to primary.absolutePath)
        }
        val movies = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES)
        if (movies != null && movies.exists()) {
            list.add("Vidéos" to movies.absolutePath)
        }
        val downloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        if (downloads != null && downloads.exists()) {
            list.add("Téléchargements" to downloads.absolutePath)
        }

        // Détecter les cartes SD et clés USB externes dans /storage
        try {
            val storageDir = File("/storage")
            if (storageDir.exists() && storageDir.isDirectory) {
                storageDir.listFiles()?.forEach { file ->
                    if (file.isDirectory && file.canRead() &&
                        file.name != "emulated" && file.name != "self" && file.name != "knox-emulated"
                    ) {
                        list.add("Support externe (${file.name})" to file.absolutePath)
                    }
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        list
    }

    // Fichiers et dossiers du répertoire courant
    val currentFolderContent = remember(currentPath, hasPermission) {
        val dirs = mutableListOf<File>()
        val videoFiles = mutableListOf<File>()

        try {
            val folder = File(currentPath)
            if (folder.exists() && folder.isDirectory && folder.canRead()) {
                val files = folder.listFiles() ?: emptyArray()
                for (file in files) {
                    if (file.isHidden) continue
                    if (file.isDirectory) {
                        dirs.add(file)
                    } else if (file.isFile) {
                        val ext = file.extension.lowercase()
                        if (VIDEO_EXTENSIONS.contains(ext)) {
                            videoFiles.add(file)
                        }
                    }
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }

        dirs.sortBy { it.name.lowercase() }
        videoFiles.sortBy { it.name.lowercase() }
        dirs to videoFiles
    }

    val (directories, videoFiles) = currentFolderContent
    val parentFile = remember(currentPath) { File(currentPath).parentFile }
    val isAtRoot = remember(currentPath) {
        parentFile == null || !parentFile.canRead() || currentPath == "/" || currentPath == "/storage"
    }

    BackHandler {
        if (!isAtRoot && parentFile != null && parentFile.canRead()) {
            currentPath = parentFile.absolutePath
        } else {
            onDismiss()
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .padding(if (isTv) 24.dp else if (isPortrait) 8.dp else 16.dp),
            shape = RoundedCornerShape(16.dp),
            color = Color(0xFF141414),
            contentColor = Color.White
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(if (isPortrait) 12.dp else 20.dp)
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Default.FolderSpecial,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(32.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Média local",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                color = Color.White,
                                maxLines = 1
                            )
                            if (!isPortrait) {
                                Text(
                                    text = "Explorer les fichiers vidéo du support",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color.Gray,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.End
                    ) {
                        if (!isPortrait) {
                            ScaledOutlinedButton(
                                onClick = openSystemPicker,
                                modifier = Modifier.padding(end = 8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.VideoLibrary,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Sélecteur médias", fontSize = 13.sp)
                            }
                        }

                        ScaledIconButton(onClick = onDismiss) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Fermer",
                                tint = Color.White
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                // Bar des raccourcis de stockage
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    item {
                        ScaledOutlinedButton(
                            onClick = openSystemPicker,
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.15f),
                                contentColor = Color.White
                            ),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f))
                        ) {
                            Icon(
                                imageVector = Icons.Default.VideoLibrary,
                                 contentDescription = null,
                                modifier = Modifier.size(16.dp),
                                tint = MaterialTheme.colorScheme.primary
                            )
                                                               Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Sélecteur médias",
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                    items(storageRoots) { (label, path) ->
                        val isSelected = currentPath == path || currentPath.startsWith(path)
                        ScaledOutlinedButton(
                            onClick = { currentPath = path },
                            border = if (isSelected) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null,
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.2f) else Color.Transparent,
                                contentColor = Color.White
                            )
                        ) {
                            val icon = when {
                                label.contains("Vidéos") -> Icons.Default.Movie
                                label.contains("Téléchargements") -> Icons.Default.Folder
                                label.contains("externe") || label.contains("USB") -> Icons.Default.SdStorage
                                else -> Icons.Default.Smartphone
                            }
                            Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(label, fontSize = 12.sp)
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                // Fil d'Ariane (Chemin d'accès courant)
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = Color(0xFF222222),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Text(
                            text = "📁 $currentPath",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                // Alerte si la permission de stockage est requise
                if (!hasPermission) {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 12.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Autorisation de lecture des fichiers requise pour parcourir les dossiers.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            ScaledButton(
                                onClick = {
                                    val perms = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                        arrayOf(Manifest.permission.READ_MEDIA_VIDEO)
                                    } else {
                                        arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
                                    }
                                    permissionLauncher.launch(perms)
                                }
                            ) {
                                Text("Autoriser", fontSize = 12.sp)
                            }
                        }
                    }
                }

                // Liste du contenu du dossier
                if (directories.isEmpty() && videoFiles.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(
                                imageVector = Icons.Default.Movie,
                                contentDescription = null,
                                tint = Color.Gray,
                                modifier = Modifier.size(48.dp)
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = "Aucun fichier vidéo trouvé dans ce dossier",
                                color = Color.Gray,
                                style = MaterialTheme.typography.bodyMedium
                            )
                            Spacer(modifier = Modifier.height(12.dp))
                            if (!isAtRoot && parentFile != null) {
                                ScaledButton(onClick = { currentPath = parentFile.absolutePath }) {
                                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Dossier parent")
                                }
                            }
                        }
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        // Option Dossier parent (..)
                        if (!isAtRoot && parentFile != null) {
                            item {
                                FileBrowserItemRow(
                                    title = ".. (Dossier parent)",
                                    subtitle = parentFile.absolutePath,
                                    icon = Icons.AutoMirrored.Filled.ArrowBack,
                                    iconColor = MaterialTheme.colorScheme.primary,
                                    onClick = { currentPath = parentFile.absolutePath }
                                )
                            }
                        }

                        // Dossiers
                        items(directories) { dir ->
                            FileBrowserItemRow(
                                title = dir.name,
                                subtitle = "Dossier",
                                icon = Icons.Default.Folder,
                                iconColor = Color(0xFFFFCA28),
                                onClick = { currentPath = dir.absolutePath }
                            )
                        }

                        // Fichiers vidéo
                        items(videoFiles) { file ->
                            val sizeStr = formatFileSize(file.length())
                            val dateStr = formatDate(file.lastModified())
                            FileBrowserItemRow(
                                title = file.name,
                                subtitle = "$sizeStr • $dateStr",
                                icon = Icons.Default.PlayCircle,
                                iconColor = MaterialTheme.colorScheme.primary,
                                onClick = {
                                    val localItem = PlaylistItem(
                                        id = "local_${file.absolutePath.hashCode()}",
                                        title = file.name,
                                        url = file.absolutePath,
                                        isMovie = true,
                                        group = "Médias locaux",
                                        logo = null
                                    )
                                    onMediaSelected(localItem)
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FileBrowserItemRow(
    title: String,
    subtitle: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    iconColor: Color,
    onClick: () -> Unit
) {
    var isFocused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (isFocused) 1.02f else 1f, label = "scale")

    // Curseur de la télé (08/12/2026, voir CurseurTv) : ligne BLANCHE, texte et icône NOIRS sous le curseur.
    // Avant : gris un peu plus clair avec un fin contour lavande, peu visible de loin.
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(8.dp),
        color = if (isFocused) CurseurTv.fond else Color(0xFF1E1E1E),
        border = null,
        modifier = Modifier
            .fillMaxWidth()
            .scale(scale)
            .onFocusChanged { isFocused = it.isFocused }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (isFocused) CurseurTv.texte else iconColor,
                modifier = Modifier.size(28.dp)
            )
            Spacer(modifier = Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = if (isFocused) FontWeight.Bold else FontWeight.SemiBold,
                    color = if (isFocused) CurseurTv.texte else Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (isFocused) CurseurTv.texteDiscret else Color.Gray,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
