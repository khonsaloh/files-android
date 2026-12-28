# Files

Explorador de archivos minimalista para Android escrito en **Kotlin + Jetpack Compose (Material You)** con soporte nativo **SAF (Storage Access Framework)**, ordenacion persistente por **Mas recientes** y ocultacion de carpetas.

## Caracteristicas
- **Material You (Material 3)**: colores dinamicos adaptados al fondo del sistema y filas compactas.
- **Acceso SAF persistente**: abre directamente almacenamiento interno, tarjeta SD o el directorio `home` de Termux sin volver a pedir permisos.
- **Ordenacion persistente**: recuerda el orden por **Mas recientes**, **Nombre** o **Mayor tamaño** entre sesiones.
- **Ocultar carpetas con pulsacion larga**: oculta carpetas del sistema que estorban con un toque largo y alterna su visibilidad desde la barra superior.
- **Filtro instantaneo**: busqueda rapida en la carpeta actual.

## Compilacion automatica
Cada `push` compila el APK listo para instalar mediante **GitHub Actions** (`Actions -> Files-APK`). Al crear un tag `v*` publica automaticamente la Release con `Files.apk`.
