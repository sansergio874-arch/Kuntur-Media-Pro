package com.kuntur.mediapro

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
import com.kuntur.mediapro.data.MediaItem
import com.kuntur.mediapro.data.MediaRepository
import com.kuntur.mediapro.data.PlaylistCatalog
import com.kuntur.mediapro.player.DrmHelper
import com.kuntur.mediapro.player.PlayerHolder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.InputStreamReader
import java.io.FilterReader
import java.io.IOException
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

    LaunchedEffect(Unit) { delay(900); showSplash = false }
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            try { PlaylistCatalog.loadFromDisk(context) } catch (_: Throwable) {}
        }
    }

    if (showSplash) { SplashScreen(); return }

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet(drawerContainerColor = NavyMidS) {
                Spacer(Modifier.height(24.dp))
                Text("Kuntur Media Pro", color = GoldS, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 20.dp))
                Spacer(Modifier.height(12.dp))
                NavigationDrawerItem(
                    icon = { Icon(Icons.Default.Home, null, tint = GoldS) },
                    label = { Text("Inicio", color = Color.White) },
                    selected = section == AppSection.HOME,
                    onClick = { section = AppSection.HOME; scope.launch { drawerState.close() } },
                    modifier = Modifier.padding(horizontal = 12.dp)
                )
                NavigationDrawerItem(
                    icon = { Icon(Icons.Default.Settings, null, tint = GoldS) },
                    label = { Text("Configuraciones", color = Color.White) },
                    selected = section == AppSection.SETTINGS,
                    onClick = { section = AppSection.SETTINGS; scope.launch { drawerState.close() } },
                    modifier = Modifier.padding(horizontal = 12.dp)
                )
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
                        Text("Pegue el enlace M3U / m3u_plus (http o https). Listas grandes (100k+) se guardan en el teléfono sin cerrar la app.", fontSize = 13.sp)
                        Spacer(Modifier.height(10.dp))
                        OutlinedTextField(value = playlistUrl, onValueChange = { playlistUrl = it }, singleLine = true, label = { Text("URL M3U") }, enabled = !importingPlaylist)
                        playlistMessage?.let {
                            Spacer(Modifier.height(8.dp))
                            Text(it, color = if (it.startsWith("Lista")) Color(0xFF4CAF50) else MaterialTheme.colorScheme.error, fontSize = 12.sp)
                        }
                        if (importingPlaylist) {
                            Spacer(Modifier.height(10.dp))
                            Text("Importando… puede tardar varios minutos en listas muy grandes.", color = Color.White.copy(0.6f), fontSize = 12.sp)
                        }
                    }
                },
                confirmButton = {
                    Button(
                        enabled = !importingPlaylist && (playlistUrl.startsWith("https://", true) || playlistUrl.startsWith("http://", true)),
                        onClick = {
                            importingPlaylist = true; playlistMessage = null
                            scope.launch {
                                try {
                                    val (r, c, m) = importPlaylistStreaming(context, playlistUrl.trim())
                                    val total = r + c + m
                                    playlistMessage = if (total == 0) {
                                        "No se encontraron entradas en la lista."
                                    } else {
                                        "Lista guardada: $total canales ($r radios · $c TV · $m películas). Ya no se volverá a descargar."
                                    }
                                } catch (error: Exception) {
                                    playlistMessage = "No se pudo importar: ${error.message?.take(120) ?: "revise la URL"}"
                                } finally { importingPlaylist = false }
                            }
                        }
                    ) { if (importingPlaylist) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) else Text("Importar") }
                },
                dismissButton = { TextButton(onClick = { if (!importingPlaylist) showPlaylistDialog = false }) { Text("Cerrar") } }
            )
        }
        if (playErrorMessage != null) {
            AlertDialog(
                onDismissRequest = { playErrorMessage = null },
                title = { Text("Error de reproducción") },
                text = { Text(playErrorMessage!!) },
                confirmButton = {
                    Button(onClick = { playErrorMessage = null }, colors = ButtonDefaults.buttonColors(containerColor = GoldS)) {
                        Text("Aceptar", color = NavyS)
                    }
                }
            )
        }

        fun startPlayback(item: MediaItem) {
            try {
                if (item.streamUrl.isBlank()) {
                    playErrorMessage = "Este canal no tiene enlace de reproducción."
                    return
                }
                currentItem = item
                section = AppSection.PLAYER
                try { PlayerHolder.ensureService(context) } catch (_: Throwable) {}
                try {
                    val live = DrmHelper.isLikelyLiveOrRadio(item.streamUrl, item.category)
                    val mediaSource = DrmHelper.createMediaSource(
                        context = context,
                        videoUrl = item.streamUrl,
                        title = item.title,
                        isLive = live,
                        headers = item.requestHeaders
                    )
                    player.playWhenReady = false
                    player.stop()
                    player.clearMediaItems()
                    player.setMediaSource(mediaSource)
                    player.prepare()
                    player.playWhenReady = true
                    player.play()
                } catch (e: Throwable) {
                    playErrorMessage = e.message?.take(120) ?: "No se pudo iniciar la reproducción."
                }
            } catch (e: Throwable) {
                playErrorMessage = e.message?.take(80) ?: "Error al abrir el canal."
            }
        }

        when (section) {
            AppSection.PLAYER -> if (currentItem != null) {
                PlayerScreen(
                    item = currentItem!!,
                    player = player,
                    onBack = { section = AppSection.BROWSE },
                    onStop = {
                        try { player.stop(); player.clearMediaItems() } catch (_: Throwable) {}
                        section = AppSection.BROWSE
                    },
                    onToggleFavorite = {
                        try { FavoritesManager.toggle(context, currentItem!!.id) } catch (_: Throwable) {}
                    }
                )
            } else { section = AppSection.HOME }
            AppSection.FAVORITES -> FavoritesScreen(onPlay = { startPlayback(it) }, onBack = { section = AppSection.HOME })
            AppSection.SETTINGS -> SettingsScreen(
                onBack = { section = AppSection.HOME },
                onClearAll = { PlaylistCatalog.clearImported(context) },
                onRemoveOne = { url -> PlaylistCatalog.removeSource(context, url) }
            )
            AppSection.TRANSLATOR -> { section = AppSection.HOME }
            AppSection.BROWSE -> BrowsePagerScreen(initialPage = browseInitialPage, onPlay = { startPlayback(it) }, onBack = { section = AppSection.HOME })
            AppSection.HOME -> HomeHub(
                radioCount = MediaRepository.radios.size + PlaylistCatalog.dbRadioCount.value,
                channelCount = MediaRepository.channels.size + PlaylistCatalog.dbChannelCount.value,
                movieCount = MediaRepository.movies.size + PlaylistCatalog.dbMovieCount.value,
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
        Text("Listas grandes se guardan en el teléfono (SQLite).", color = Color.White.copy(0.45f), fontSize = 11.sp, modifier = Modifier.padding(top = 8.dp))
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
    val scope = rememberCoroutineScope()
    var sources by remember { mutableStateOf<List<String>>(emptyList()) }
    var loadingSources by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) {
        sources = withContext(Dispatchers.IO) { PlaylistCatalog.savedSources(context) }
        loadingSources = false
    }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            title = { Text("Eliminar todas las listas") },
            text = { Text("¿Continuar?") },
            confirmButton = {
                Button(
                    onClick = {
                        scope.launch {
                            withContext(Dispatchers.IO) { onClearAll() }
                            sources = emptyList()
                            showClearConfirm = false
                        }
                    },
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
                Text("Versión 3.1 · Kuntur Player", color = Color.White, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(8.dp))
                Text("Soporte listas m3u_plus grandes (SQLite)", color = Color.White.copy(0.65f), fontSize = 12.sp)
            }
        }
        Spacer(Modifier.height(16.dp))
        Text("Listas importadas", color = Color.White, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(8.dp))
        if (loadingSources) {
            CircularProgressIndicator(color = GoldS)
        } else if (sources.isEmpty()) {
            Text("No hay listas M3U guardadas.", color = Color.White.copy(0.45f), fontSize = 13.sp)
        } else {
            Card(modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = CardBgS), shape = RoundedCornerShape(14.dp)) {
                Column(Modifier.padding(8.dp)) {
                    sources.forEach { url ->
                        Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(url, color = Color.White.copy(0.75f), fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            IconButton(onClick = {
                                scope.launch {
                                    withContext(Dispatchers.IO) { onRemoveOne(url) }
                                    sources = withContext(Dispatchers.IO) { PlaylistCatalog.savedSources(context) }
                                }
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
    val context = LocalContext.current
    var page by remember { mutableStateOf(initialPage.coerceIn(0, 2)) }
    var search by remember { mutableStateOf("") }
    var items by remember { mutableStateOf<List<MediaItem>>(emptyList()) }
    var loadingMore by remember { mutableStateOf(false) }
    var offset by remember { mutableStateOf(0) }
    var endReached by remember { mutableStateOf(false) }
    val titles = listOf("Radios", "Canales", "Películas")
    val categories = listOf("Radio", "TV", "Película")
    val pageSize = 80

    suspend fun reload(reset: Boolean) {
        if (loadingMore) return
        if (reset) {
            offset = 0
            endReached = false
            items = emptyList()
        }
        loadingMore = true
        try {
            val requestOffset = if (reset) 0 else offset
            val pageItems = withContext(Dispatchers.IO) {
                PlaylistCatalog.queryPage(context, categories[page], requestOffset, pageSize, search)
            }
            items = if (reset) pageItems else items + pageItems
            offset = requestOffset + pageItems.size
            if (pageItems.size < pageSize) endReached = true
        } catch (_: Exception) {
            endReached = true
        } finally {
            loadingMore = false
        }
    }

    LaunchedEffect(page, search) {
        endReached = false
        offset = 0
        items = emptyList()
        reload(true)
    }

    Column(Modifier.fillMaxSize().background(NavyS)) {
        Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text("← Inicio", color = GoldS) }
            Text(titles[page], color = Color.White, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        }
        OutlinedTextField(
            value = search,
            onValueChange = { search = it },
            singleLine = true,
            label = { Text("Buscar canal") },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)
        )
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
            item {
                if (!endReached) {
                    LaunchedEffect(items.size, endReached) {
                        if (!loadingMore && items.isNotEmpty()) reload(false)
                    }
                    if (loadingMore) {
                        Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(color = GoldS, strokeWidth = 2.dp)
                        }
                    }
                } else if (items.isEmpty()) {
                    Text("Sin resultados. Importe una lista M3U desde Inicio.", color = Color.White.copy(0.5f), modifier = Modifier.padding(16.dp))
                }
            }
        }
    }
}

@Composable
fun FavoritesScreen(onPlay: (MediaItem) -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    var favItems by remember { mutableStateOf<List<MediaItem>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) {
        loading = true
        favItems = withContext(Dispatchers.IO) {
            val ids = try { FavoritesManager.getIds(context) } catch (_: Throwable) { emptySet() }
            PlaylistCatalog.favoriteItems(context, ids)
        }
        loading = false
    }
    Column(Modifier.fillMaxSize().background(NavyS).padding(12.dp)) {
        TextButton(onClick = onBack) { Text("← Inicio", color = GoldS) }
        Text("Favoritos", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(12.dp))
        when {
            loading -> CircularProgressIndicator(color = GoldS)
            favItems.isEmpty() -> Text("Sin favoritos aún.", color = Color.White.copy(0.5f))
            else -> LazyColumn { items(favItems, key = { it.id }) { MediaRow(item = it, onPlay = onPlay) } }
        }
    }
}

private suspend fun importPlaylistStreaming(context: android.content.Context, sourceUrl: String): Triple<Int, Int, Int> =
    withContext(Dispatchers.IO) {
        val url = sourceUrl.trim()
        require(url.startsWith("https://", true) || url.startsWith("http://", true)) {
            "Use un enlace http:// o https:// directo a la lista M3U."
        }
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 30_000
            readTimeout = 300_000
            instanceFollowRedirects = true
            requestMethod = "GET"
            setRequestProperty("User-Agent", "KunturMediaPro/3.2")
            setRequestProperty("Accept", "*/*")
        }
        try {
            connection.connect()
            val status = connection.responseCode
            if (status !in 200..299) {
                val detail = when (status) {
                    401 -> "HTTP 401: autenticación requerida."
                    403 -> "HTTP 403: acceso denegado."
                    404 -> "HTTP 404: enlace no encontrado."
                    in 500..599 -> "HTTP $status: servidor no disponible."
                    else -> "HTTP $status"
                }
                error(detail)
            }
            val declaredLength = connection.contentLengthLong
            require(declaredLength <= 64L * 1024L * 1024L || declaredLength < 0L) {
                "La lista supera el límite de 64 MB."
            }
            val sourceReader = InputStreamReader(connection.inputStream, Charsets.UTF_8)
            val limitedReader = object : FilterReader(sourceReader) {
                private var totalChars = 0L
                override fun read(buffer: CharArray, offset: Int, length: Int): Int {
                    val count = super.read(buffer, offset, length)
                    if (count > 0) {
                        totalChars += count
                        if (totalChars > 64L * 1024L * 1024L) throw IOException("La lista supera el límite de 64 MB.")
                    }
                    return count
                }
            }
            limitedReader.use { reader -> PlaylistCatalog.importStreaming(context, url, reader) }
        } finally {
            connection.disconnect()
        }
    }
