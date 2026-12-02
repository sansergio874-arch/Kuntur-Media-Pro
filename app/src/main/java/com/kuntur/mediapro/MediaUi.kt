package com.kuntur.mediapro

import android.app.Activity
import android.content.pm.ActivityInfo
import android.os.Build
import android.view.WindowManager
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.BrightnessHigh
import androidx.compose.material.icons.filled.BrightnessLow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.kuntur.mediapro.data.FavoritesManager
import com.kuntur.mediapro.data.MediaItem
import com.kuntur.mediapro.player.DrmHelper
import com.kuntur.mediapro.player.StreamPlayerFactory
import com.kuntur.mediapro.ui.LogoImage

private val NavyUi = Color(0xFF0A1628)
private val CardBgUi = Color(0xFF1A2D45)
private val GoldUi = Color(0xFFE8B923)

enum class VideoQuality(val label: String, val maxHeight: Int, val maxBitrate: Int) {
    LOW("Baja", 360, 800_000),
    MEDIUM("Media", 480, 1_500_000),
    HIGH("Alta", 720, 3_000_000),
    ULTRA("Ultra", 1080, 8_000_000),
    MAX("Máxima", Int.MAX_VALUE, Int.MAX_VALUE)
}

fun applyQuality(player: ExoPlayer, quality: VideoQuality) {
    try {
        val params = player.trackSelectionParameters.buildUpon()
            .setMaxVideoSize(quality.maxHeight * 2, quality.maxHeight)
            .setMaxVideoBitrate(quality.maxBitrate)
            .setForceHighestSupportedBitrate(quality == VideoQuality.MAX)
            .build()
        player.trackSelectionParameters = params
    } catch (_: Throwable) {}
}

@Composable
fun MediaRow(item: MediaItem, onPlay: (MediaItem) -> Unit, onFavoriteChanged: (() -> Unit)? = null) {
    val context = LocalContext.current
    var isFav by remember(item.id) { mutableStateOf(FavoritesManager.isFavorite(context, item.id)) }
    Card(
        modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp).shadow(4.dp, RoundedCornerShape(14.dp)).clip(RoundedCornerShape(14.dp)),
        colors = CardDefaults.cardColors(containerColor = CardBgUi),
        shape = RoundedCornerShape(14.dp)
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).clickable { onPlay(item) }, verticalAlignment = Alignment.CenterVertically) {
                LogoImage(logoUrl = item.logoUrl, category = item.category, size = 48.dp, corner = 10.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(item.title, color = Color.White, fontWeight = FontWeight.Medium, fontSize = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(item.category, color = Color.White.copy(0.45f), fontSize = 12.sp)
                }
            }
            IconButton(onClick = {
                try {
                    isFav = FavoritesManager.toggle(context, item.id)
                    onFavoriteChanged?.invoke()
                } catch (_: Throwable) {}
            }) {
                Icon(
                    if (isFav) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                    contentDescription = "Favorito",
                    tint = if (isFav) Color(0xFFE53935) else GoldUi
                )
            }
            IconButton(onClick = { try { onPlay(item) } catch (_: Throwable) {} }) {
                Icon(Icons.Default.PlayArrow, null, tint = GoldUi)
            }
        }
    }
}

@Composable
fun PlayerScreen(
    item: MediaItem,
    player: ExoPlayer,
    onBack: () -> Unit,
    onStop: () -> Unit = onBack,
    onToggleFavorite: () -> Unit = {}
) {
    val context = LocalContext.current
    val activity = context as? Activity
    var isBuffering by remember { mutableStateOf(true) }
    var isPlaying by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var isFav by remember(item.id) { mutableStateOf(FavoritesManager.isFavorite(context, item.id)) }
    var isFullscreen by remember { mutableStateOf(false) }
    var currentQuality by remember { mutableStateOf(VideoQuality.MAX) }
    var showQualityMenu by remember { mutableStateOf(false) }
    var showBrightness by remember { mutableStateOf(false) }
    var brightness by remember {
        val initial = try {
            val w = activity?.window?.attributes?.screenBrightness ?: -1f
            if (w in 0f..1f) w else 0.6f
        } catch (_: Throwable) { 0.6f }
        mutableFloatStateOf(initial)
    }
    val isRadio = item.category.equals("Radio", ignoreCase = true)
    val isVideo = !isRadio

    // Proporción correcta: no estira el video
    val videoResizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT

    fun setWindowBrightness(value: Float) {
        try {
            val act = activity ?: return
            val v = value.coerceIn(0.05f, 1f)
            brightness = v
            val lp = act.window.attributes
            lp.screenBrightness = v
            act.window.attributes = lp
        } catch (_: Throwable) {}
    }

    fun applyImmersive(enable: Boolean) {
        val act = activity ?: return
        try {
            val window = act.window
            WindowCompat.setDecorFitsSystemWindows(window, !enable)
            val controller = WindowInsetsControllerCompat(window, window.decorView)
            if (enable) {
                controller.hide(WindowInsetsCompat.Type.systemBars())
                controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    window.attributes = window.attributes.apply {
                        layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                    }
                }
                window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            } else {
                controller.show(WindowInsetsCompat.Type.systemBars())
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        } catch (_: Throwable) {}
    }

    fun retryPlayback() {
        try {
            errorMsg = null
            isBuffering = true
            val live = DrmHelper.isLikelyLiveOrRadio(item.streamUrl, item.category)
            val mi = DrmHelper.createClearMediaItem(item.streamUrl, item.title, isLive = live)
            player.stop()
            player.clearMediaItems()
            player.setMediaItem(mi)
            player.prepare()
            player.playWhenReady = true
            player.play()
        } catch (e: Throwable) {
            errorMsg = e.message?.take(100) ?: "No se pudo reintentar."
            isBuffering = false
        }
    }

    LaunchedEffect(isFullscreen) {
        try {
            activity?.requestedOrientation =
                if (isFullscreen) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                else ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        } catch (_: Throwable) {}
        applyImmersive(isFullscreen)
    }

    DisposableEffect(Unit) {
        onDispose {
            try {
                activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            } catch (_: Throwable) {}
            applyImmersive(false)
        }
    }

    LaunchedEffect(currentQuality) {
        try { applyQuality(player, currentQuality) } catch (_: Throwable) {}
    }

    DisposableEffect(player, item.id) {
        try {
            isPlaying = player.isPlaying
            isBuffering = player.playbackState == Player.STATE_BUFFERING ||
                (player.playWhenReady && !player.isPlaying && player.playbackState != Player.STATE_ENDED)
        } catch (_: Throwable) {}

        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                try {
                    when (playbackState) {
                        Player.STATE_IDLE -> isBuffering = player.playWhenReady
                        Player.STATE_BUFFERING -> isBuffering = true
                        Player.STATE_READY -> {
                            errorMsg = null
                            isBuffering = player.playWhenReady && !player.isPlaying
                        }
                        Player.STATE_ENDED -> {
                            isPlaying = false
                            isBuffering = false
                        }
                    }
                } catch (_: Throwable) {}
            }

            override fun onIsPlayingChanged(playing: Boolean) {
                try {
                    isPlaying = playing
                    isBuffering = !playing && player.playWhenReady && player.playbackState != Player.STATE_ENDED
                } catch (_: Throwable) {}
            }

            override fun onPlayerError(error: PlaybackException) {
                try {
                    // Recuperación automática en streams en vivo desfasados
                    if (error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) {
                        try {
                            player.seekToDefaultPosition()
                            player.prepare()
                            player.play()
                            return
                        } catch (_: Throwable) {}
                    }
                    errorMsg = StreamPlayerFactory.humanError(error)
                    isBuffering = false
                } catch (_: Throwable) {
                    errorMsg = "Error de reproducción"
                    isBuffering = false
                }
            }
        }
        try { player.addListener(listener) } catch (_: Throwable) {}
        onDispose {
            try { player.removeListener(listener) } catch (_: Throwable) {}
        }
    }

    val sectionLabel = when (item.category.lowercase()) {
        "radio" -> "Kuntur Player · Radio"
        "tv" -> "Kuntur Player · TV en vivo"
        else -> "Kuntur Player · VOD"
    }

    Column(Modifier.fillMaxSize().background(Color.Black)) {
        if (!isFullscreen) {
            Row(
                Modifier.fillMaxWidth().background(NavyUi).padding(horizontal = 4.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = { try { onBack() } catch (_: Throwable) {} }, contentPadding = PaddingValues(8.dp)) {
                    Text("← Volver", color = GoldUi, fontSize = 14.sp)
                }
                Spacer(Modifier.width(4.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        item.title,
                        color = Color.White,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(sectionLabel, color = GoldUi.copy(0.75f), fontSize = 11.sp, maxLines = 1)
                }
                IconButton(onClick = {
                    try {
                        isFav = FavoritesManager.toggle(context, item.id)
                        onToggleFavorite()
                    } catch (_: Throwable) {}
                }) {
                    Icon(
                        if (isFav) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                        contentDescription = "Favorito",
                        tint = if (isFav) Color(0xFFE53935) else GoldUi
                    )
                }
                if (isVideo) {
                    IconButton(onClick = { showBrightness = !showBrightness }) {
                        Icon(Icons.Default.BrightnessHigh, contentDescription = "Brillo", tint = GoldUi)
                    }
                    IconButton(onClick = { isFullscreen = true }) {
                        Icon(Icons.Default.Fullscreen, contentDescription = "Pantalla completa", tint = GoldUi)
                    }
                }
            }
        }

        // weight(1f) evita layout infinito que cerraba la app
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .background(Color.Black)
                .then(
                    if (!isFullscreen && !isVideo)
                        Modifier.padding(horizontal = 16.dp, vertical = 12.dp).clip(RoundedCornerShape(16.dp))
                    else Modifier
                ),
            contentAlignment = Alignment.Center
        ) {
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        this.player = player
                        useController = true
                        resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                        setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
                        controllerShowTimeoutMs = 3500
                        setShowNextButton(false)
                        setShowPreviousButton(false)
                        try { setShowSubtitleButton(false) } catch (_: Throwable) {}
                        setKeepContentOnPlayerReset(true)
                    }
                },
                update = { view ->
                    try {
                        if (view.player !== player) view.player = player
                        view.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                    } catch (_: Throwable) {}
                },
                modifier = Modifier.fillMaxSize()
            )

            if (isFullscreen) {
                Row(
                    Modifier.align(Alignment.TopEnd).padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    IconButton(onClick = { showBrightness = !showBrightness }) {
                        Icon(Icons.Default.BrightnessHigh, null, tint = GoldUi)
                    }
                    IconButton(onClick = { isFullscreen = false }) {
                        Icon(Icons.Default.FullscreenExit, null, tint = GoldUi)
                    }
                }
            }

            if (showBrightness) {
                Column(
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .padding(start = 12.dp)
                        .background(Color.Black.copy(0.65f), RoundedCornerShape(12.dp))
                        .padding(horizontal = 10.dp, vertical = 14.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(Icons.Default.BrightnessHigh, null, tint = GoldUi, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.height(8.dp))
                    Slider(
                        value = brightness,
                        onValueChange = { setWindowBrightness(it) },
                        valueRange = 0.05f..1f,
                        modifier = Modifier.width(140.dp).height(36.dp),
                        colors = SliderDefaults.colors(
                            thumbColor = GoldUi,
                            activeTrackColor = GoldUi,
                            inactiveTrackColor = Color.White.copy(0.25f)
                        )
                    )
                    Spacer(Modifier.height(4.dp))
                    Icon(Icons.Default.BrightnessLow, null, tint = GoldUi, modifier = Modifier.size(18.dp))
                    Text("${(brightness * 100).toInt()}%", color = Color.White.copy(0.8f), fontSize = 11.sp)
                }
            }

            if (isBuffering && errorMsg == null) {
                CircularProgressIndicator(color = GoldUi, strokeWidth = 3.dp)
            }

            if (errorMsg != null) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(24.dp)
                        .background(Color.Black.copy(0.85f), RoundedCornerShape(12.dp))
                        .padding(20.dp)
                ) {
                    Text(errorMsg!!, color = Color(0xFFFF8A80), fontSize = 14.sp, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(14.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = { retryPlayback() },
                            colors = ButtonDefaults.buttonColors(containerColor = GoldUi)
                        ) {
                            Icon(Icons.Default.Refresh, null, tint = NavyUi, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Reintentar", color = NavyUi)
                        }
                        OutlinedButton(onClick = { try { onBack() } catch (_: Throwable) {} }) {
                            Text("Volver", color = GoldUi)
                        }
                    }
                }
            }
        }

        if (!isFullscreen) {
            Row(
                Modifier.fillMaxWidth().background(NavyUi).padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                FilledIconButton(
                    onClick = {
                        try {
                            if (player.isPlaying) player.pause() else player.play()
                        } catch (_: Throwable) {}
                    },
                    colors = IconButtonDefaults.filledIconButtonColors(containerColor = GoldUi)
                ) {
                    Icon(
                        if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                        contentDescription = null,
                        tint = NavyUi
                    )
                }
                OutlinedButton(
                    onClick = { try { onStop() } catch (_: Throwable) {} },
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = GoldUi)
                ) {
                    Icon(Icons.Default.Stop, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Detener")
                }
                val status = when {
                    errorMsg != null -> "Error"
                    isBuffering -> "Cargando…"
                    isPlaying -> if (isRadio) "En segundo plano" else "Reproduciendo"
                    else -> "Pausado"
                }
                Text(status, color = Color.White.copy(0.75f), fontSize = 13.sp, modifier = Modifier.weight(1f))
                if (isVideo) {
                    IconButton(onClick = { showQualityMenu = true }) {
                        Icon(Icons.Default.Settings, contentDescription = "Calidad", tint = GoldUi)
                    }
                    Text(currentQuality.label, color = GoldUi, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            if (isRadio) {
                Text(
                    "Puede minimizar la aplicación: la radio seguirá sonando.",
                    color = Color.White.copy(0.5f),
                    fontSize = 12.sp,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                )
            }
        }
    }

    if (showQualityMenu) {
        AlertDialog(
            onDismissRequest = { showQualityMenu = false },
            title = { Text("Calidad de video") },
            text = {
                Column {
                    VideoQuality.entries.forEach { q ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    currentQuality = q
                                    try { applyQuality(player, q) } catch (_: Throwable) {}
                                    showQualityMenu = false
                                }
                                .padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = currentQuality == q,
                                onClick = {
                                    currentQuality = q
                                    try { applyQuality(player, q) } catch (_: Throwable) {}
                                    showQualityMenu = false
                                },
                                colors = RadioButtonDefaults.colors(selectedColor = GoldUi)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(q.label, color = Color.White, fontWeight = FontWeight.Medium)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showQualityMenu = false }) { Text("Cerrar", color = GoldUi) }
            }
        )
    }
}
