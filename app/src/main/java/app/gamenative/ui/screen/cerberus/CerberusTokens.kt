package app.gamenative.ui.screen.cerberus

import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.gamenative.ui.theme.BricolageGrotesque

/**
 * Design tokens do Project Cerberus.
 * Todos os contrastes de texto sobre superfícies escuras atendem WCAG AA (>= 4.5:1).
 */
object CerberusTokens {
    // Superfícies (4 níveis de elevação visual em dark mode neutro azulado)
    val bgBase = Color(0xFF0D0E12)
    val bgSurface = Color(0xFF15171E)
    val bgSurfaceElevated = Color(0xFF1E212B)
    val bgSurfaceHigh = Color(0xFF272B38)

    // Bordas
    val borderSubtle = Color(0xFF2A2E3D)
    val borderStrong = Color(0xFF3E4458)

    // Hierarquia tipográfica de cores
    val textPrimary = Color(0xFFF5F6FA)      // >15:1 sobre bgBase
    val textSecondary = Color(0xFFA8AEBF)    // >7.5:1 sobre bgBase
    val textMuted = Color(0xFF83899E)        // >4.7:1 sobre bgBase
    val textDisabled = Color(0xFF565C70)

    // Roxo Cerberus — cor de destaque, não preenchimento indiscriminado
    val accent = Color(0xFF7C3AED)           // 5.7:1 com texto branco (WCAG AA)
    val accentBright = Color(0xFF8B5CF6)     // Ícones/bordas/progresso
    val accentLight = Color(0xFFA78BFA)      // >6.8:1 sobre bgSurface (textos de destaque)
    val accentContainer = Color(0xFF251D40)  // Container tonal sutil para seleção/badges
    val onAccent = Color(0xFFFFFFFF)

    // Semânticas
    val success = Color(0xFF22C55E)
    val successContainer = Color(0xFF132A1E)
    val onSuccessContainer = Color(0xFF86EFAC)

    val warning = Color(0xFFF59E0B)
    val warningContainer = Color(0xFF2D2211)
    val onWarningContainer = Color(0xFFFCD34D)

    val danger = Color(0xFFEF4444)
    val dangerContainer = Color(0xFF33161B)
    val onDangerContainer = Color(0xFFFCA5A5)

    val info = Color(0xFF38BDF8)
    val infoContainer = Color(0xFF112636)
    val onInfoContainer = Color(0xFF7DD3FC)

    // Aliases legados preservados para compatibilidade de testes/chamadores
    val ink = bgBase
    val panel = bgSurface
    val paper = textPrimary
    val muted = textSecondary

    // Escala de espaçamento
    val spaceXs = 4.dp
    val spaceSm = 8.dp
    val spaceMd = 12.dp
    val spaceLg = 16.dp
    val spaceXl = 24.dp
    val space2xl = 32.dp

    // Raios de borda
    val radiusSm = 8.dp
    val radiusMd = 12.dp
    val radiusLg = 16.dp
    val radiusXl = 20.dp

    // Alvo de toque mínimo acessível
    val touch = 48.dp
}

private val CerberusDarkColorScheme = darkColorScheme(
    primary = CerberusTokens.accent,
    onPrimary = CerberusTokens.onAccent,
    primaryContainer = CerberusTokens.accentContainer,
    onPrimaryContainer = CerberusTokens.accentLight,

    secondary = CerberusTokens.bgSurfaceHigh,
    onSecondary = CerberusTokens.textPrimary,
    secondaryContainer = CerberusTokens.bgSurfaceElevated,
    onSecondaryContainer = CerberusTokens.textPrimary,

    tertiary = CerberusTokens.accentLight,
    onTertiary = CerberusTokens.bgBase,
    tertiaryContainer = CerberusTokens.accentContainer,
    onTertiaryContainer = CerberusTokens.textPrimary,

    background = CerberusTokens.bgBase,
    onBackground = CerberusTokens.textPrimary,

    surface = CerberusTokens.bgSurface,
    onSurface = CerberusTokens.textPrimary,
    surfaceVariant = CerberusTokens.bgSurfaceElevated,
    onSurfaceVariant = CerberusTokens.textSecondary,
    surfaceTint = Color.Transparent,

    surfaceContainerLowest = CerberusTokens.bgBase,
    surfaceContainerLow = CerberusTokens.bgSurface,
    surfaceContainer = CerberusTokens.bgSurfaceElevated,
    surfaceContainerHigh = CerberusTokens.bgSurfaceHigh,
    surfaceContainerHighest = CerberusTokens.bgSurfaceHigh,

    outline = CerberusTokens.borderStrong,
    outlineVariant = CerberusTokens.borderSubtle,

    error = CerberusTokens.danger,
    onError = CerberusTokens.onAccent,
    errorContainer = CerberusTokens.dangerContainer,
    onErrorContainer = CerberusTokens.onDangerContainer,

    scrim = Color(0xCC07080B),
)

val CerberusTypography = Typography(
    displaySmall = TextStyle(
        fontFamily = BricolageGrotesque,
        fontWeight = FontWeight.Bold,
        fontSize = 30.sp,
        lineHeight = 36.sp,
        letterSpacing = (-0.5).sp,
    ),
    headlineMedium = TextStyle(
        fontFamily = BricolageGrotesque,
        fontWeight = FontWeight.Bold,
        fontSize = 24.sp,
        lineHeight = 30.sp,
        letterSpacing = (-0.25).sp,
    ),
    headlineSmall = TextStyle(
        fontFamily = BricolageGrotesque,
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
        lineHeight = 26.sp,
    ),
    titleLarge = TextStyle(
        fontFamily = BricolageGrotesque,
        fontWeight = FontWeight.SemiBold,
        fontSize = 18.sp,
        lineHeight = 24.sp,
    ),
    titleMedium = TextStyle(
        fontFamily = BricolageGrotesque,
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.1.sp,
    ),
    titleSmall = TextStyle(
        fontFamily = BricolageGrotesque,
        fontWeight = FontWeight.Medium,
        fontSize = 13.sp,
        lineHeight = 18.sp,
        letterSpacing = 0.1.sp,
    ),
    bodyLarge = TextStyle(
        fontFamily = BricolageGrotesque,
        fontWeight = FontWeight.Normal,
        fontSize = 15.sp,
        lineHeight = 22.sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = BricolageGrotesque,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp,
    ),
    bodySmall = TextStyle(
        fontFamily = BricolageGrotesque,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 17.sp,
    ),
    labelLarge = TextStyle(
        fontFamily = BricolageGrotesque,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        lineHeight = 18.sp,
        letterSpacing = 0.1.sp,
    ),
    labelMedium = TextStyle(
        fontFamily = BricolageGrotesque,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.2.sp,
    ),
    labelSmall = TextStyle(
        fontFamily = BricolageGrotesque,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 14.sp,
        letterSpacing = 0.3.sp,
    ),
)

private val CerberusShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(CerberusTokens.radiusSm),
    medium = RoundedCornerShape(CerberusTokens.radiusMd),
    large = RoundedCornerShape(CerberusTokens.radiusLg),
    extraLarge = RoundedCornerShape(CerberusTokens.radiusXl),
)

/**
 * Tema dedicado do Cerberus. Envolve todas as superfícies da casca para impedir
 * vazamento de cores ou contrastes incompatíveis do tema legado do GameNative.
 */
@Composable
fun CerberusTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = CerberusDarkColorScheme,
        typography = CerberusTypography,
        shapes = CerberusShapes,
    ) {
        CompositionLocalProvider(
            LocalContentColor provides CerberusTokens.textPrimary,
            content = content,
        )
    }
}

@Composable
fun Modifier.cerberusFocusRing(
    shape: Shape = RoundedCornerShape(CerberusTokens.radiusMd),
): Modifier {
    var focused by remember { mutableStateOf(false) }
    return this
        .onFocusChanged { focused = it.hasFocus }
        .border(
            width = if (focused) 2.dp else 0.dp,
            color = if (focused) CerberusTokens.accentLight else Color.Transparent,
            shape = shape,
        )
}
