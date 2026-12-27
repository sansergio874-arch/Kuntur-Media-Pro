# Kuntur Media Pro

Aplicación Android nativa basada en Kotlin, Jetpack Compose y AndroidX Media3/ExoPlayer.

## Funciones

- Secciones de radio, TV y películas.
- Reproductor HLS/DASH/MP4 y soporte Widevine cuando se configura un servidor de licencias válido.
- Video en modo FIT para mostrar el cuadro completo sin recortar.
- Zoom con pellizco de dos dedos (hasta 3x); el encuadre inicial conserva el video completo.
- Indicador de carga hasta que ExoPlayer comienza a reproducir.
- Sin reintentos automáticos de red: los errores de la fuente se muestran al usuario.
- Catálogo con identificadores estables y logos de respaldo.
- Actualizaciones consultadas desde GitHub Releases con comparación contra la versión instalada.
- GitHub Actions ejecuta pruebas unitarias y genera el APK.

## Compilar

En GitHub: **Actions → Build and Release APK → Run workflow**.
El workflow ejecuta `gradle testDebugUnitTest assembleDebug`, sube el APK como artefacto y crea una Release cuando compila la rama `main`.

## Catálogo y derechos

Los enlaces de `MediaRepository` son fuentes de ejemplo y deben comprobarse periódicamente. No se deben presentar streams de prueba como canales oficiales. Sustituya o amplíe las fuentes únicamente con URLs públicas, estables y autorizadas por sus titulares. La disponibilidad y los cortes dependen también del servidor que entrega el stream y de la conexión del dispositivo.

## Acceso al contenido

La aplicación no incluye planes de pago, cobros, Yape, historial de transacciones ni bloqueos por suscripción. El usuario puede reproducir las fuentes IPTV que importe y que sean compatibles.

## DRM

Widevine requiere contenido cifrado y un License Server real. La función de construcción de MediaItem DRM no crea licencias ni desbloquea streams por sí sola.

## Requisitos técnicos

- JDK 17
- Android Gradle Plugin 8.2.2
- Gradle 8.4
- Kotlin 1.9.22
- Android SDK 34
- AndroidX Media3 1.2.1
