# Files

[![Build Android APK](https://github.com)](https://github.com)
[![GitHub release](https://shields.io)](https://github.com)
![Android](https://shields.io)
![Kotlin](https://shields.io)

Explorador de archivos minimalista para Android escrito en **Kotlin + Jetpack Compose (Material You)** con soporte nativo **SAF (Storage Access Framework)**, ordenacion persistente por **Mas recientes**, ocultacion de carpetas y menu contextual completo.

## Caracteristicas
- **Material You (Material 3)**: colores dinamicos adaptados al fondo del sistema y filas compactas.
- **Acceso SAF persistente**: abre directamente almacenamiento interno, tarjeta SD o el directorio `home` de Termux sin volver a pedir permisos.
- **Ordenacion persistente**: recuerda el orden por **Mas recientes**, **Nombre (A-Z)** o **Mayor tamaño** entre sesiones.
- **Menu contextual completo (pulsacion larga)**: permite **renombrar**, **eliminar**, **compartir** y **ocultar/mostrar** cualquier carpeta o archivo.
- **Filtro instantaneo**: busqueda rapida en tiempo real dentro de la carpeta actual.

## Descarga y compilacion automatica
Cada `push` compila automaticamente el APK mediante **GitHub Actions** (`Actions -> Build Android APK -> Files-APK`). Al publicar un tag `v*`, se genera una Release con `Files.apk` listo para instalar.
