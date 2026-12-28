# Files

[![Build Android APK](https://github.com)](https://github.com)
[![GitHub release](https://shields.io)](https://github.com)
![Android](https://shields.io)
![Kotlin](https://shields.io)
![Material You](https://shields.io)

[![Obtener en Obtainium](https://shields.io)](https://imranr.dev)

Explorador de archivos minimalista, rapido y moderno para Android escrito en **Kotlin + Jetpack Compose (Material You)** con soporte nativo **SAF (Unidades)**, vistas instantaneas por **Categorias (`MediaStore`)**, ordenacion persistente por **Mas recientes** y refresco en tiempo real.

## Caracteristicas
- **Material You (Material 3)**: colores dinamicos del sistema o 6 colores seleccionables + tema **Sistema / Claro / Oscuro** desde Configuracion.
- **Almacenamiento local + Unidades SAF**: acceso directo de alta velocidad al almacenamiento interno y gestion de unidades externas/Termux con alias renombrables.
- **Categorias instantaneas (`MediaStore`)**: acceso directo desde el menu lateral a **Imagenes**, **Audio** y **Videos** indexados por el sistema sin recorrer carpetas.
- **Marcadores y carpetas ocultas**: fija carpetas favoritas en el cajon lateral (renombrables/eliminables con pulsacion larga) y oculta carpetas del sistema que estorban.
- **Seleccion multiple y operaciones completas**: **Copiar, Mover, Pegar, Renombrar, Nueva carpeta, Eliminar, Compartir** y **Propiedades** con calculo recursivo de tamaño.
- **Archivos comprimidos**: extraccion nativa de **`.zip`**, **`.tar`**, **`.tar.gz` / `.tgz`** y compresion directa a **`.zip`**.
- **Actualizacion automatica en vivo**: refresco instantaneo mediante `FileObserver` (`inotify`) y al volver a primer plano (`ON_RESUME`) sin gasto de bateria en reposo.

## Instalacion y actualizaciones
- **Con Obtainium (recomendado)**: pulsa el boton superior **Obtener en Obtainium** para añadir el repositorio y recibir actualizaciones automaticas desde GitHub Releases.
- **Manual**: descarga el ultimo `Files.apk` desde la seccion [Releases](https://github.com).
