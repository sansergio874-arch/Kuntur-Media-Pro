package com.kuntur.mediapro.player

import android.content.Context
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.DefaultLivePlaybackSpeedControl
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy

/**
 * ExoPlayer estable para IPTV: reintentos suaves, buffer amplio, sin extensiones frágiles.
 */
object StreamPlayerFactory {

    private const val USER_AGENT =
        "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 Chrome/120.0.0.0 Mobile Safari/537.36 Kuntur/3.1"

    fun create(context: Context): ExoPlayer = createConfigured(context)

    private fun createConfigured(context: Context): ExoPlayer {
        val httpFactory = DefaultHttpDataSource.Factory()
            .setUserAgent(USER_AGENT)
            .setConnectTimeoutMs(25_000)
            .setReadTimeoutMs(40_000)
            .setAllowCrossProtocolRedirects(true)
            .setKeepPostFor302Redirects(true)

        val dataSourceFactory = DefaultDataSource.Factory(context, httpFactory)

        // Reintentos cortos: evita fallo inmediato en redes inestables
        val errorPolicy: LoadErrorHandlingPolicy = object : DefaultLoadErrorHandlingPolicy(3) {
            override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
                return when (loadErrorInfo.errorCount) {
                    1 -> 800L
                    2 -> 1_500L
                    3 -> 3_000L
                    else -> C.TIME_UNSET
                }
            }

            override fun getMinimumLoadableRetryCount(dataType: Int): Int = 3
        }

        val mediaSourceFactory = DefaultMediaSourceFactory(context)
            .setDataSourceFactory(dataSourceFactory)
            .setLoadErrorHandlingPolicy(errorPolicy)

        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                15_000,
                50_000,
                2_500,
                5_000
            )
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()

        // OFF evita crashes por extensiones nativas ausentes en algunos dispositivos
        val renderersFactory = DefaultRenderersFactory(context)
            .setEnableDecoderFallback(true)
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_OFF)

        val liveSpeed = DefaultLivePlaybackSpeedControl.Builder()
            .setFallbackMaxPlaybackSpeed(1.04f)
            .setFallbackMinPlaybackSpeed(0.96f)
            .build()

        val builder = ExoPlayer.Builder(context, renderersFactory)
            .setMediaSourceFactory(mediaSourceFactory)
            .setLoadControl(loadControl)
            .setLivePlaybackSpeedControl(liveSpeed)
            .setSeekBackIncrementMs(10_000)
            .setSeekForwardIncrementMs(10_000)
            .setHandleAudioBecomingNoisy(false)

        try {
            builder.setWakeMode(C.WAKE_MODE_NETWORK)
        } catch (_: Throwable) {}

        return builder.build().apply {
            playWhenReady = true
            repeatMode = Player.REPEAT_MODE_OFF
            volume = 1f
            try {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(C.USAGE_MEDIA)
                        .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                        .build(),
                    false
                )
            } catch (_: Throwable) {}
        }
    }

    fun humanError(error: PlaybackException?): String {
        if (error == null) return "Error de reproducción"
        var cause: Throwable? = error
        while (cause != null) {
            if (cause is HttpDataSource.InvalidResponseCodeException) {
                val code = cause.responseCode
                return when (code) {
                    401 -> "La emisora requiere autorización."
                    403 -> "Acceso denegado por el servidor (HTTP 403)."
                    404 -> "Stream no encontrado (HTTP 404)."
                    in 500..599 -> "Servidor temporalmente fuera de servicio (HTTP $code)."
                    else -> "El servidor rechazó el stream (HTTP $code)."
                }
            }
            cause = cause.cause
        }
        return when (error.errorCode) {
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT ->
                "Sin conexión con la fuente. Revise internet o el enlace."
            PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS ->
                "El servidor rechazó el stream."
            PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND ->
                "Stream no encontrado."
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
            PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED ->
                "Formato de stream no válido."
            PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
            PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED ->
                "Este dispositivo no puede decodificar el stream."
            PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW ->
                "Se perdió la sincronización en vivo. Use Reintentar."
            else -> error.message?.take(100) ?: "Error de reproducción (${error.errorCode})"
        }
    }
}
