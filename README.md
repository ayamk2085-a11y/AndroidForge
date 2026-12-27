# IosNavMusic

Aplikasi Android (Kotlin + Jetpack Compose + Material 3) dengan tampilan peta ala Apple Maps dan pemutar musik ganda.

## Versi yang dipakai
- Android Gradle Plugin 8.5.2
- Gradle 8.9 (dipasang oleh workflow, tanpa gradle-wrapper.jar)
- Kotlin 2.0.21 + Compose compiler plugin 2.0.21
- Compose BOM 2024.10.01, Material 3 & Material Icons Extended (dari BOM)
- Media3 1.4.1 (ExoPlayer + MediaSession), osmdroid 6.1.20
- play-services-location 21.3.0, Coroutines 1.8.1, Lifecycle 2.8.7, Activity Compose 1.9.3
- compileSdk 35, minSdk 26, JDK 17

## Build
Push ke branch `main` atau `master`, atau jalankan workflow manual lewat tab Actions.
APK hasil build ada di artifact `IosNavMusic-debug-apk` (`app-debug.apk`).

## Catatan
- Peta memakai tile terang gratis (Carto Positron) dan OSM standar sebagai alternatif, tanpa API key.
- Pencarian memakai Nominatim, rute memakai OSRM demo server. Demo server bisa lambat atau dibatasi; aplikasi jatuh ke garis lurus bila rute gagal.
- Tile Carto tidak bisa meniru warna bangunan Apple Maps persis. Untuk itu perlu tile custom sendiri.
- Spotify / YouTube Music dikontrol lewat Notification Access. Aktifkan izinnya saat diminta.
- Stream URL HTTP diizinkan lewat `usesCleartextTraffic`.
