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
 * ExoPlayer optimizado: buffer amplio, sin pausa automática en llamadas,
 * y sin reintentos automáticos.
 */
object StreamPlayerFactory {

    private const val USER_AGENT =
        "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 Chrome/120.0.0.0 Mobile Safari/537.36 Kuntur/2.9"

    fun create(context: Context): ExoPlayer = createConfigured(context)

    private fun createConfigured(context: Context): ExoPlayer {
        val httpFactory = DefaultHttpDataSource.Factory()
            .setUserAgent(USER_AGENT)
            .setConnectTimeoutMs(35_000)
            .setReadTimeoutMs(55_000)
            .setAllowCrossProtocolRedirects(true)
            .setKeepPostFor302Redirects(true)

        val dataSourceFactory = DefaultDataSource.Factory(context, httpFactory)

        val errorPolicy: LoadErrorHandlingPolicy = object : DefaultLoadErrorHandlingPolicy(0) {
            override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
                return C.TIME_UNSET
            }

            override fun getMinimumLoadableRetryCount(dataType: Int): Int {
                return 0
            }
        }

        val mediaSourceFactory = DefaultMediaSourceFactory(context)
            .setDataSourceFactory(dataSourceFactory)
            .setLoadErrorHandlingPolicy(errorPolicy)

        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                35_000,
                120_000,
                4_000,
                10_000
            )
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()

        val renderersFactory = DefaultRenderersFactory(context)
            .setEnableDecoderFallback(true)
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER)

        val liveSpeed = DefaultLivePlaybackSpeedControl.Builder()
            .setFallbackMaxPlaybackSpeed(1.03f)
            .setFallbackMinPlaybackSpeed(0.97f)
            .build()

        val builder = ExoPlayer.Builder(context, renderersFactory)
            .setMediaSourceFactory(mediaSourceFactory)
            .setLoadControl(loadControl)
            .setLivePlaybackSpeedControl(liveSpeed)
            .setSeekBackIncrementMs(10_000)
            .setSeekForwardIncrementMs(10_000)
            .setHandleAudioBecomingNoisy(false) // no pausar al desconectar auriculares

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
                    /* handleAudioFocus = */ false // no pausar durante llamadas
                )
            } catch (_: Throwable) {}
            try {
                trackSelectionParameters = trackSelectionParameters
                    .buildUpon()
                    .setForceHighestSupportedBitrate(false)
                    .build()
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
                    401 -> "La emisora requiere autorización. Compruebe el enlace y sus credenciales."
                    403 -> "El servidor de la emisora bloqueó la solicitud (HTTP 403). Puede exigir permisos, región o cabeceras del proveedor."
                    404 -> "La emisora no encontró el stream (HTTP 404). El enlace puede estar vencido o haber cambiado."
                    in 500..599 -> "El servidor de la emisora está temporalmente fuera de servicio (HTTP " + code + ")."
                    else -> "El servidor rechazó el stream (HTTP " + code + ")."
                }
            }
            cause = cause.cause
        }
        val msg = error.message.orEmpty()
        if (msg.contains("WAKE_LOCK", ignoreCase = true)) {
            return "Falta permiso WAKE_LOCK. Reinstale la app actualizada."
        }
        return when (error.errorCode) {
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT ->
                "No se pudo conectar con la fuente. Compruebe la conexión o el enlace."
            PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS ->
                "El servidor rechazó el stream."
            PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND ->
                "Stream no encontrado."
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
            PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED ->
                "Formato de stream no válido."
            PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
            PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED ->
                "No se puede decodificar en este dispositivo."
            else -> error.message?.take(100) ?: "Error (${error.errorCode})"
        }
    }
}
