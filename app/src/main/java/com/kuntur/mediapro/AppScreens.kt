package com.kuntur.mediapro

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.exoplayer.ExoPlayer
import com.kuntur.mediapro.data.FavoritesManager
import com.kuntur.mediapro.data.M3uPlaylistParser
import com.kuntur.mediapro.data.MediaItem
import com.kuntur.mediapro.data.PlaylistCatalog
import com.kuntur.mediapro.player.DrmHelper
import com.kuntur.mediapro.player.PlayerHolder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL

private val NavyS = Color(0xFF0A1628)
private val NavyMidS = Color(0xFF132337)
private val CardBgS = Color(0xFF1A2D45)
private val GoldS = Color(0xFFE8B923)

enum class AppSection { HOME, BROWSE, PLAYER, FAVORITES, SETTINGS, TRANSLATOR }

@Composable
fun AppRoot(player: ExoPlayer) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var showSplash by remember { mutableStateOf(true) }
    var section by remember { mutableStateOf(AppSection.HOME) }
    var currentItem by remember { mutableStateOf<MediaItem?>(null) }
    var playErrorMessage by remember { mutableStateOf<String?>(null) }
    var browseInitialPage by remember { mutableStateOf(0) }
    var showPlaylistDialog by remember { mutableStateOf(false) }
    var playlistUrl by remember { mutableStateOf("") }
    var playlistMessage by remember { mutableStateOf<String?>(null) }
    var importingPlaylist by remember { mutableStateOf(false) }
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)

    LaunchedEffect(Unit) { delay(1200); showSplash = false }
    LaunchedEffect(Unit) {
        try {
            PlaylistCatalog.savedSources(context).forEach { source ->
                try { importPlaylistItems(loadPlaylist(source)); yield() } catch (_: Throwable) {}
            }
        } catch (_: Throwable) {}
    }

    if (showSplash) { SplashScreen(); return }

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet(drawerContainerColor = NavyMidS) {
                Spacer(Modifier.height(24.dp))
                Text("Kuntur Media Pro", color = GoldS, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 20.dp))
                Spacer(Modifier.height(12.dp))
                NavigationDrawerItem(icon = { Icon(Icons.Default.Home, null, tint = GoldS) }, label = { Text("Inicio", color = Color.White) }, selected = section == AppSection.HOME, onClick = { section = AppSection.HOME; scope.launch { drawerState.close() } }, modifier = Modifier.padding(horizontal = 12.dp))
                NavigationDrawerItem(icon = { Icon(Icons.Default.Mic, null, tint = GoldS) }, label = { Text("Traductor", color = Color.White) }, selected = section == AppSection.TRANSLATOR, onClick = { section = AppSection.TRANSLATOR; scope.launch { drawerState.close() } }, modifier = Modifier.padding(horizontal = 12.dp))
                NavigationDrawerItem(icon = { Icon(Icons.Default.Settings, null, tint = GoldS) }, label = { Text("Configuraciones", color = Color.White) }, selected = section == AppSection.SETTINGS, onClick = { section = AppSection.SETTINGS; scope.launch { drawerState.close() } }, modifier = Modifier.padding(horizontal = 12.dp))
                Spacer(Modifier.weight(1f))
                Text("Fuentes autorizadas únicamente", color = Color.White.copy(0.4f), fontSize = 11.sp, modifier = Modifier.padding(20.dp))
            }
        }
    ) {
        if (showPlaylistDialog) {
            AlertDialog(
                onDismissRequest = { if (!importingPlaylist) showPlaylistDialog = false },
                title = { Text("Agregar lista IPTV (M3U)") },
                text = {
                    Column {
                        Text("Pegue el enlace HTTPS directo de una lista M3U autorizada. La importación se procesa en segundo plano.", fontSize = 13.sp)
                        Spacer(Modifier.height(10.dp))
                        OutlinedTextField(value = playlistUrl, onValueChange = { playlistUrl = it }, singleLine = true, label = { Text("URL M3U") }, enabled = !importingPlaylist)
                        playlistMessage?.let { Spacer(Modifier.height(8.dp)); Text(it, color = if (it.startsWith("Lista")) Color(0xFF4CAF50) else MaterialTheme.colorScheme.error, fontSize = 12.sp) }
                    }
                },
                confirmButton = {
                    Button(enabled = !importingPlaylist && playlistUrl.startsWith("https://", true), onClick = {
                        importingPlaylist = true; playlistMessage = null
                        scope.launch {
                            try {
                                val imported = loadPlaylist(playlistUrl.trim())
                                if (imported.isEmpty()) error("La lista respondió correctamente, pero no contiene entradas M3U compatibles.")
                                val (r, c, m) = importPlaylistItems(imported)
                                PlaylistCatalog.saveSource(context, playlistUrl.trim())
                                val total = r + c + m
                                playlistMessage = if (total == 0) "La lista ya estaba importada; no hay enlaces nuevos." else "Lista importada: $r radios · $c canales · $m películas."
                            } catch (error: Exception) {
                                playlistMessage = "No se pudo importar: ${error.message?.take(110) ?: "revise la URL"}"
                            } finally { importingPlaylist = false }
                        }
                    }) { if (importingPlaylist) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) else Text("Importar") }
                },
                dismissButton = { TextButton(onClick = { if (!importingPlaylist) showPlaylistDialog = false }) { Text("Cerrar") } }
            )
        }
        if (playErrorMessage != null) {
            AlertDialog(onDismissRequest = { playErrorMessage = null }, title = { Text("Error de reproducción") }, text = { Text(playErrorMessage!!) },
                confirmButton = { Button(onClick = { playErrorMessage = null }, colors = ButtonDefaults.buttonColors(containerColor = GoldS)) { Text("Aceptar", color = NavyS) } })
        }

        fun startPlayback(item: MediaItem) {
            currentItem = item
            section = AppSection.PLAYER
            try { PlayerHolder.ensureService(context) } catch (_: Throwable) {}
            try {
                val live = DrmHelper.isLikelyLiveOrRadio(item.streamUrl, item.category)
                val mi = DrmHelper.createClearMediaItem(item.streamUrl, item.title, isLive = live)
                player.stop(); player.clearMediaItems(); player.setMediaItem(mi); player.prepare(); player.playWhenReady = true; player.play()
            } catch (e: Exception) {
                playErrorMessage = e.message?.take(120) ?: "No se pudo iniciar la reproducción."
            }
        }

        when (section) {
            AppSection.PLAYER -> if (currentItem != null) {
                PlayerScreen(item = currentItem!!, player = player, onBack = { section = AppSection.BROWSE }, onStop = { try { player.stop(); player.clearMediaItems() } catch (_: Exception) {}; section = AppSection.BROWSE }, onToggleFavorite = { FavoritesManager.toggle(context, currentItem!!.id) })
            } else { section = AppSection.HOME }
            AppSection.FAVORITES -> FavoritesScreen(onPlay = { startPlayback(it) }, onBack = { section = AppSection.HOME })
            AppSection.SETTINGS -> SettingsScreen(
                onBack = { section = AppSection.HOME },
                onClearAll = { PlaylistCatalog.clearImported(context) },
                onRemoveOne = { url -> PlaylistCatalog.removeSource(context, url) }
            )
            AppSection.TRANSLATOR -> TranslatorScreen(onBack = { section = AppSection.HOME })
            AppSection.BROWSE -> BrowsePagerScreen(initialPage = browseInitialPage, onPlay = { startPlayback(it) }, onBack = { section = AppSection.HOME })
            AppSection.HOME -> HomeHub(
                radioCount = try { PlaylistCatalog.radios.size } catch (_: Throwable) { 0 },
                channelCount = try { PlaylistCatalog.channels.size } catch (_: Throwable) { 0 },
                movieCount = try { PlaylistCatalog.movies.size } catch (_: Throwable) { 0 },
                onMenu = { scope.launch { drawerState.open() } },
                onRadios = { browseInitialPage = 0; section = AppSection.BROWSE },
                onChannels = { browseInitialPage = 1; section = AppSection.BROWSE },
                onMovies = { browseInitialPage = 2; section = AppSection.BROWSE },
                onFavorites = { section = AppSection.FAVORITES },
                onAddPlaylist = { playlistUrl = ""; playlistMessage = null; showPlaylistDialog = true }
            )
        }
    }
}

@Composable
fun SplashScreen() {
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(NavyS, NavyMidS))), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("K", color = GoldS, fontSize = 64.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(16.dp))
            Text("Kuntur Media Pro", color = GoldS, fontSize = 28.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            Text("TV · IPTV · Radios · Películas", color = Color.White.copy(0.7f), fontSize = 14.sp)
            Spacer(Modifier.height(32.dp))
            CircularProgressIndicator(color = GoldS, strokeWidth = 3.dp)
        }
    }
}

@Composable
fun HomeHub(
    radioCount: Int,
    channelCount: Int,
    movieCount: Int,
    onMenu: () -> Unit,
    onRadios: () -> Unit,
    onChannels: () -> Unit,
    onMovies: () -> Unit,
    onFavorites: () -> Unit,
    onAddPlaylist: () -> Unit
) {
    Column(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(NavyS, NavyMidS))).padding(20.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onMenu) { Icon(Icons.Default.Menu, contentDescription = "Menú", tint = GoldS) }
            Column(Modifier.weight(1f)) {
                Text("Kuntur Media Pro", color = GoldS, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                Text("Tu entretenimiento en un solo lugar", color = Color.White.copy(0.6f), fontSize = 13.sp)
            }
        }
        Spacer(Modifier.height(20.dp))
        SectionCard("TV en vivo e IPTV", "$channelCount canales + tus listas M3U", Icons.Default.Tv, onChannels)
        Spacer(Modifier.height(12.dp))
        SectionCard("Radios", "$radioCount emisoras en directo", Icons.Default.Radio, onRadios)
        Spacer(Modifier.height(12.dp))
        SectionCard("Películas", "$movieCount títulos", Icons.Default.Movie, onMovies)
        Spacer(Modifier.height(12.dp))
        SectionCard("Favoritos", "Sus contenidos guardados", Icons.Default.Favorite, onFavorites)
        Spacer(Modifier.height(20.dp))
        Button(
            onClick = onAddPlaylist,
            modifier = Modifier.fillMaxWidth().height(52.dp),
            colors = ButtonDefaults.buttonColors(containerColor = GoldS),
            shape = RoundedCornerShape(14.dp)
        ) {
            Text("+ Agregar lista IPTV (M3U)", color = NavyS, fontWeight = FontWeight.Bold, fontSize = 15.sp)
        }
        Text("Las listas se guardan permanentemente.", color = Color.White.copy(0.45f), fontSize = 11.sp, modifier = Modifier.padding(top = 8.dp))
    }
}

@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onClearAll: () -> Unit,
    onRemoveOne: (String) -> Unit
) {
    val context = LocalContext.current
    var showClearConfirm by remember { mutableStateOf(false) }
    var sources by remember { mutableStateOf(try { PlaylistCatalog.savedSources(context) } catch (_: Throwable) { emptyList() }) }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            title = { Text("Eliminar todas las listas") },
            text = { Text("¿Continuar?") },
            confirmButton = {
                Button(
                    onClick = { onClearAll(); sources = emptyList(); showClearConfirm = false },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFC62828))
                ) { Text("Eliminar todo", color = Color.White) }
            },
            dismissButton = { TextButton(onClick = { showClearConfirm = false }) { Text("Cancelar", color = GoldS) } }
        )
    }

    Column(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(NavyS, NavyMidS))).padding(20.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) {
                Icon(Icons.Default.Home, null, tint = GoldS, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Inicio", color = GoldS)
            }
            Spacer(Modifier.weight(1f))
            Icon(Icons.Default.Settings, null, tint = GoldS)
        }
        Spacer(Modifier.height(8.dp))
        Text("Configuraciones", color = GoldS, fontSize = 26.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(16.dp))
        Card(modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = CardBgS), shape = RoundedCornerShape(14.dp)) {
            Column(Modifier.padding(16.dp)) {
                Text("Versión 2.9", color = Color.White, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(8.dp))
                Text("Aplicación de entretenimiento IPTV", color = Color.White.copy(0.65f), fontSize = 12.sp)
            }
        }
        Spacer(Modifier.height(16.dp))
        Text("Listas importadas", color = Color.White, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(8.dp))
        if (sources.isEmpty()) {
            Text("No hay listas M3U guardadas.", color = Color.White.copy(0.45f), fontSize = 13.sp)
        } else {
            Card(modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = CardBgS), shape = RoundedCornerShape(14.dp)) {
                Column(Modifier.padding(8.dp)) {
                    sources.forEach { url ->
                        Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(url, color = Color.White.copy(0.75f), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            IconButton(onClick = {
                                onRemoveOne(url)
                                sources = try { PlaylistCatalog.savedSources(context) } catch (_: Throwable) { emptyList() }
                            }) {
                                Icon(Icons.Default.Delete, null, tint = Color(0xFFE53935))
                            }
                        }
                    }
                }
            }
        }
        if (sources.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            Button(
                onClick = { showClearConfirm = true },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFC62828))
            ) { Text("Eliminar todas las listas", color = Color.White) }
        }
        Spacer(Modifier.height(12.dp))
        Text("Utilice únicamente fuentes autorizadas.", color = Color.White.copy(0.4f), fontSize = 12.sp)
    }
}

@Composable
fun SectionCard(title: String, subtitle: String, icon: ImageVector, onClick: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = CardBgS),
        shape = RoundedCornerShape(16.dp)
    ) {
        Row(Modifier.padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = GoldS, modifier = Modifier.size(28.dp))
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                Text(subtitle, color = Color.White.copy(0.5f), fontSize = 13.sp)
            }
            Icon(Icons.Default.PlayArrow, null, tint = GoldS)
        }
    }
}

@Composable
fun BrowsePagerScreen(initialPage: Int, onPlay: (MediaItem) -> Unit, onBack: () -> Unit) {
    var page by remember { mutableStateOf(initialPage.coerceIn(0, 2)) }
    val titles = listOf("Radios", "Canales", "Películas")
    val items = when (page) {
        0 -> try { PlaylistCatalog.radios.toList() } catch (_: Throwable) { emptyList() }
        1 -> try { PlaylistCatalog.channels.toList() } catch (_: Throwable) { emptyList() }
        else -> try { PlaylistCatalog.movies.toList() } catch (_: Throwable) { emptyList() }
    }
    Column(Modifier.fillMaxSize().background(NavyS)) {
        Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text("← Inicio", color = GoldS) }
            Text(titles[page], color = Color.White, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            titles.forEachIndexed { i, title ->
                FilterChip(
                    selected = page == i,
                    onClick = { page = i },
                    label = { Text(title) },
                    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = GoldS, selectedLabelColor = NavyS)
                )
            }
        }
        LazyColumn(contentPadding = PaddingValues(12.dp), modifier = Modifier.fillMaxSize()) {
            items(items, key = { it.id }) { item -> MediaRow(item = item, onPlay = onPlay) }
        }
    }
}

@Composable
fun FavoritesScreen(onPlay: (MediaItem) -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    val favIds = remember { try { FavoritesManager.getIds(context) } catch (_: Throwable) { emptySet() } }
    val all = try { PlaylistCatalog.radios + PlaylistCatalog.channels + PlaylistCatalog.movies } catch (_: Throwable) { emptyList() }
    val favItems = all.filter { it.id in favIds }
    Column(Modifier.fillMaxSize().background(NavyS).padding(12.dp)) {
        TextButton(onClick = onBack) { Text("← Inicio", color = GoldS) }
        Text("Favoritos", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(12.dp))
        if (favItems.isEmpty()) Text("Sin favoritos aún.", color = Color.White.copy(0.5f))
        else LazyColumn { items(favItems, key = { it.id }) { MediaRow(item = it, onPlay = onPlay) } }
    }
}

private suspend fun importPlaylistItems(items: List<MediaItem>): Triple<Int, Int, Int> =
    withContext(Dispatchers.Default) { PlaylistCatalog.importItems(items) }

private suspend fun loadPlaylist(sourceUrl: String): List<MediaItem> = withContext(Dispatchers.IO) {
    require(sourceUrl.startsWith("https://", ignoreCase = true)) { "Use un enlace HTTPS directo a la lista M3U." }
    val connection = (URL(sourceUrl).openConnection() as HttpURLConnection).apply {
        connectTimeout = 12_000
        readTimeout = 20_000
        instanceFollowRedirects = true
        requestMethod = "GET"
        setRequestProperty("User-Agent", "KunturMediaPro/3.0")
        setRequestProperty("Accept", "application/vnd.apple.mpegurl, audio/x-mpegurl, application/x-mpegURL, text/plain, */*")
    }
    try {
        connection.connect()
        val status = connection.responseCode
        if (status !in 200..299) {
            val detail = when (status) {
                401 -> "HTTP 401: el servidor requiere autenticación."
                403 -> "HTTP 403: el proveedor denegó el acceso a esta lista."
                404 -> "HTTP 404: el enlace no existe o fue cambiado por el proveedor."
                in 500..599 -> "HTTP $status: el servidor de la lista no está disponible."
                else -> "HTTP $status: el servidor rechazó la solicitud."
            }
            error(detail)
        }
        val declaredLength = connection.contentLengthLong
        require(declaredLength <= 64L * 1024L * 1024L || declaredLength < 0L) { "La lista supera el límite de 64 MB." }
        val contentType = connection.contentType.orEmpty().lowercase()
        InputStreamReader(connection.inputStream, Charsets.UTF_8).use { reader ->
            val content = reader.readText()
            val trimmed = content.trimStart()
            if (trimmed.startsWith("<!DOCTYPE", ignoreCase = true) ||
                trimmed.startsWith("<html", ignoreCase = true) ||
                contentType.contains("text/html")
            ) {
                error("El servidor devolvió una página HTML en lugar de una lista M3U. Verifique que la URL sea directa al archivo .m3u.")
            }
            if (!trimmed.startsWith("#EXTM3U", ignoreCase = true) &&
                !trimmed.contains("#EXTINF", ignoreCase = true)
            ) {
                error("El contenido no parece una lista M3U válida (falta #EXTM3U o #EXTINF).")
            }
            M3uPlaylistParser.parse(content)
        }
    } finally {
        connection.disconnect()
    }
}
