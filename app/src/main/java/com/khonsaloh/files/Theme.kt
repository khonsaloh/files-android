package com.khonsaloh.files

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

enum class ThemeMode(val label: String) {
    SYSTEM("Sistema"),
    LIGHT("Claro"),
    DARK("Oscuro")
}

enum class AppAccent(val label: String, val seedColor: Color) {
    DYNAMIC("Sistema", Color(0xFF1E6091)),
    BLUE("Azul", Color(0xFF1565C0)),
    GREEN("Verde", Color(0xFF2E7D32)),
    AMBER("Ámbar", Color(0xFFEF6C00)),
    RED("Rojo", Color(0xFFC62828)),
    PURPLE("Morado", Color(0xFF6A1B9A))
}

@Composable
fun FilesTheme(themeMode: ThemeMode, accent: AppAccent, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val darkTheme = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val colorScheme = when {
        accent == AppAccent.DYNAMIC && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> darkColorScheme(primary = accent.seedColor, secondary = accent.seedColor)
        else -> lightColorScheme(primary = accent.seedColor, secondary = accent.seedColor)
    }
    MaterialTheme(colorScheme = colorScheme, content = content)
}
