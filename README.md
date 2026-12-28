# Files

[![Build Android APK](https://github.com/khonsaloh/files-android/actions/workflows/build.yml/badge.svg)](https://github.com/khonsaloh/files-android/actions/workflows/build.yml)
[![GitHub release](https://img.shields.io/github/v/release/khonsaloh/files-android?include_prereleases&label=Release&color=blue)](https://github.com/khonsaloh/files-android/releases)
![Android](https://img.shields.io/badge/Android-8.0%2B%20(API%2026%2B)-3DDC84?logo=android&logoColor=white)
![Kotlin](https://img.shields.io/badge/Kotlin-2.0%20%7C%20Jetpack%20Compose-7F52FF?logo=kotlin&logoColor=white)
![Material You](https://img.shields.io/badge/Material%20You-Material%203-6750A4?logo=materialdesign&logoColor=white)

[![Obtener en Obtainium](https://img.shields.io/badge/Obtener_en-Obtainium-6750A4?style=for-the-badge&logo=android&logoColor=white)](https://apps.obtainium.imranr.dev/redirect?r=obtainium://add/https://github.com/khonsaloh/files-android)

Explorador de archivos minimalista, rapido y moderno para Android (~1.3 MB) escrito en **Kotlin + Jetpack Compose (Material You)** con soporte nativo **SAF (Unidades)**, vistas instantaneas por **Categorias (`MediaStore`)**, visores integrados de imagenes y texto, y refresco en tiempo real.

## Caracteristicas
- **Material You (Material 3)**: colores dinamicos del sistema o 6 colores seleccionables + tema **Sistema / Claro / Oscuro** y opcion de ocultar tamaño/fecha en vista lista.
- **Almacenamiento local + Unidades SAF**: acceso directo de alta velocidad al almacenamiento interno y gestion de unidades externas/Termux con alias renombrables.
- **Categorias instantaneas (`MediaStore`)**: acceso directo a **Recientes**, **Imagenes**, **Audio** y **Videos** indexados por el sistema sin recorrer carpetas.
- **Vista de Lista y Cuadricula**: miniaturas ligeras (160 px) en lista y alta nitidez (512 px) en cuadricula, ademas de iconos especificos por tipo de archivo y *wrapping* de 2 lineas.
- **Visores integrados (*built-in*)**: visor de imagenes a pantalla completa con zoom y paginado deslizante, y lector/editor rapido de texto y codigo.
- **Marcadores y carpetas ocultas**: fija carpetas en el cajon lateral (renombrables/eliminables con pulsacion larga) y oculta carpetas del sistema que estorban.
- **Seleccion multiple y operaciones completas**: **Copiar, Mover, Pegar, Renombrar, Nueva carpeta, Eliminar, Compartir, Copiar ruta** y **Propiedades** con calculo recursivo de tamaño.
- **Archivos comprimidos**: extraccion nativa de **`.zip`**, **`.tar`**, **`.tar.gz` / `.tgz`** y compresion directa a **`.zip`**.
- **Actualizacion automatica en vivo**: refresco instantaneo mediante `FileObserver` (`inotify`) y al volver a primer plano (`ON_RESUME`) conservando la posicion de *scroll*.

## Instalacion y actualizaciones
- **Con Obtainium (recomendado)**: pulsa el boton superior **Obtener en Obtainium** para añadir el repositorio y recibir actualizaciones automaticas desde GitHub Releases.
- **Manual**: descarga el ultimo `Files.apk` desde la seccion [Releases](https://github.com/khonsaloh/files-android/releases).
