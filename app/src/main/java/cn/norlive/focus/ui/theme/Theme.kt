package cn.norlive.focus.ui.theme

import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.*
import cn.norlive.focus.data.*

fun pigment(hex: String) = Color(0xFF000000L or (normalizeTheme(hex) ?: DEFAULT_THEME).toLong(16))
fun readableOn(color: Color) = if (color.luminance() > .32f) Color(0xFF182032) else Color.White
val HeaderTint = staticCompositionLocalOf { Color.White }

@Composable
fun FocusTheme(settings: TimerSettings, content: @Composable () -> Unit) {
    val dark = settings.darkTheme
    val base = pigment(settings.themeHex)
    val primary = when {
        dark && base.luminance() < .34f -> lerp(base,Color.White,.39f)
        !dark && base.luminance() > .65f -> lerp(base,Color.Black,.27f)
        else -> base
    }
    val surface = if (dark) Color(0xFF222531) else Color.White
    val bg = if (dark) Color(0xFF151721) else Color.White
    val text = if (dark) Color(0xFFF0F1FA) else Color(0xFF252738)
    val ink = lerp(primary,text, if (dark) .18f else .30f)
    val wash = lerp(surface,primary,if (dark) .22f else .12f)
    val sky = lerp(bg,base,if (dark) .21f else if (settings.themeHex=="1DA6BB") .42f else .33f)
    val scheme = (if (dark) darkColorScheme() else lightColorScheme()).copy(
        primary=primary, onPrimary=readableOn(primary), primaryContainer=wash, onPrimaryContainer=ink,
        secondary=ink, onSecondary=readableOn(ink), secondaryContainer=wash, onSecondaryContainer=ink,
        background=bg, onBackground=text, surface=surface, onSurface=text,
        surfaceVariant=lerp(surface,text,.07f), onSurfaceVariant=lerp(text,surface,.36f),
        outline=lerp(surface,text,.32f), outlineVariant=lerp(surface,text,.09f), surfaceTint=primary
    )
    CompositionLocalProvider(HeaderTint provides sky) {
        MaterialTheme(colorScheme=scheme,content=content)
    }
}

fun chartColors(index: Int, primary: Color) = when(index) {
    1 -> listOf(0xFF1FA6B8,0xFF7DA1EC,0xFF54C6A7,0xFFAC8DE6,0xFF6183AC).map { Color(it) }
    2 -> listOf(0xFFF28781,0xFFF5B875,0xFFCB83AF,0xFF91B79A,0xFFA591D4).map { Color(it) }
    else -> listOf(primary, Color(0xFF91B6EA), Color(0xFFFFB58C), Color(0xFF66C6AE), Color(0xFFE79FBD))
}
