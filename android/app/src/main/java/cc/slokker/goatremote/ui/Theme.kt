package cc.slokker.goatremote.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import android.util.LruCache
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.Typography
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import cc.slokker.goatremote.R
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.material.icons.rounded.History
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import cc.slokker.goatremote.data.imageSampleSize
import cc.slokker.goatremote.tv.readLimited
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import android.os.SystemClock
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * O visual do GoatTV no telemóvel: fundo azul-noite, cartões opacos e o azul→roxo de destaque; ou o mesmo em branco
 * (Mais → Opções → Tema). [dark] muda tudo de uma vez: quem lê uma cor volta a desenhar-se.
 */
object Theme {
    var dark by mutableStateOf(true)
    private fun pick(dark: Long, light: Long) = Color(if (this.dark) dark else light)

    val background get() = pick(0xFF05070D, 0xFFF3F5F9)
    /** O fundo das folhas. */
    val surface get() = pick(0xFF0B0D14, 0xFFF3F5F9)
    /** Cartões e tabuleiros (a área das setas, listas, teclas do Mais). */
    val card get() = pick(0xFF12151D, 0xFFE3E8F1)
    /** Botões e o que está dentro de um cartão. */
    val surfaceHigh get() = pick(0xFF191D28, 0xFFFFFFFF)
    val surfacePressed get() = pick(0xFF262C3D, 0xFFD5DBE6)
    val accent = Color(0xFF5AA9FF)
    val accent2 = Color(0xFF8B7CFF)
    val power = Color(0xFFF2777E)
    val green = Color(0xFF34D399)
    val orange = Color(0xFFFF9F0A)
    val teal = Color(0xFF2DD4BF)
    val text get() = pick(0xFFF5F5F7, 0xFF10131B)
    val dim get() = if (dark) Color(0xFFEBEBF5).copy(alpha = 0.6f) else Color(0xFF6B7488)
    val faint get() = if (dark) Color(0xFFEBEBF5).copy(alpha = 0.38f) else Color(0xFF6B7488).copy(alpha = 0.6f)
    val line get() = if (dark) Color.White.copy(alpha = 0.08f) else Color(0xFF141E3C).copy(alpha = 0.10f)
    /** O botão principal (voltar) e o que está escolhido: branco no escuro, azul-noite no branco. */
    val primary get() = pick(0xFFFFFFFF, 0xFF1B2233)
    val primaryPressed get() = pick(0xFFD9DAE0, 0xFF2C3650)
    val onPrimary get() = pick(0xFF000000, 0xFFFFFFFF)
    /** O contorno da roda das setas e as divisões entre elas. */
    val wheel get() = if (dark) Color.White.copy(alpha = 0.13f) else Color(0xFF141E3C).copy(alpha = 0.14f)
    /** Dentro da roda das setas. */
    val wheelFill get() = if (dark) Color.White.copy(alpha = 0.025f) else Color.White.copy(alpha = 0.45f)
    /** Fundo de um interruptor (os modos do comando, os separadores do Mais, o tema). */
    val chip get() = if (dark) Color.Black.copy(alpha = 0.35f) else Color(0xFF141E3C).copy(alpha = 0.08f)
    val gradient = Brush.linearGradient(listOf(accent, accent2))
    val heroTop get() = pick(0xFF1D2236, 0xFFDDE4F0)
    val heroBottom get() = pick(0xFF0E1018, 0xFFE9EDF4)
    /** A estrela dos canais favoritos. */
    val favorite = Color(0xFFF5C04A)
    /** O cartão do que está a dar: o azul-escuro do GoatTV com um brilho do destaque no canto. */
    val hero get() = Brush.linearGradient(listOf(heroTop, heroBottom))

    val colors: ColorScheme get() = if (dark) darkColorScheme(
        primary = accent,
        onPrimary = Color.Black,
        secondary = accent2,
        background = background,
        surface = surface,
        surfaceContainerLow = surface,
        surfaceContainer = surface,
        surfaceContainerHigh = surfaceHigh,
        onSurface = text,
        onSurfaceVariant = dim,
        error = power,
    ) else lightColorScheme(
        primary = accent,
        onPrimary = Color.White,
        secondary = accent2,
        background = background,
        surface = surface,
        surfaceContainerLow = surface,
        surfaceContainer = surface,
        surfaceContainerHigh = surfaceHigh,
        surfaceContainerHighest = card,
        onSurface = text,
        onSurfaceVariant = dim,
        error = power,
    )
}

/**
 * The corners of every Goat app, the same on phones and tablets (contracts/theme.json "corners"). What floats over the
 * remote is rounder than what lies in the page; bars, buttons, chips and switches take half their height. Something
 * inside another takes its corner minus the distance between the two. The remote's own buttons are round, the keys under More square.
 */
object Corners {
    /** A question, and at the top of a sheet that comes from below. */
    val Floating = RoundedCornerShape(28.dp)
    val Sheet = RoundedCornerShape(topStart = Floating.topStart, topEnd = Floating.topEnd, bottomEnd = CornerSize(0.dp), bottomStart = CornerSize(0.dp))
    /** The big ones: the pad, the panel of a tablet and the channel that is on. */
    val Area = RoundedCornerShape(20.dp)
    val Card = RoundedCornerShape(18.dp)
    /** Rows that belong together, and a tile. */
    val Section = RoundedCornerShape(16.dp)
    val Field = RoundedCornerShape(14.dp)
    /** A row that lights up. */
    val Row = RoundedCornerShape(12.dp)
    /** The small plate behind a logo or a symbol. */
    val Plate = RoundedCornerShape(10.dp)
    val Half = RoundedCornerShape(50)
}

private val KEY_SHADOW = Color(0x66141E3C)

fun hexColor(value: Long) = Color(0xFF000000 or value)

/** Inter 4 (OFL), the font of every Goat app, with the weight set through the font's variation. */
private fun inter(w: Int) = Font(R.font.inter, weight = FontWeight(w), variationSettings = FontVariation.Settings(FontVariation.weight(w)))

val GoatFont = FontFamily(inter(400), inter(500), inter(600), inter(700), inter(800))

/** Material's styles in Inter, with the font's own line height and no extra letter spacing (as in the mockups). */
private fun TextStyle.goat() = copy(fontFamily = GoatFont, letterSpacing = 0.sp, lineHeight = TextUnit.Unspecified)

private val GoatType = Typography().let { t ->
    Typography(
        displayLarge = t.displayLarge.goat(), displayMedium = t.displayMedium.goat(),
        displaySmall = t.displaySmall.goat(), headlineLarge = t.headlineLarge.goat(),
        headlineMedium = t.headlineMedium.goat(), headlineSmall = t.headlineSmall.goat(),
        titleLarge = t.titleLarge.goat(), titleMedium = t.titleMedium.goat(),
        titleSmall = t.titleSmall.goat(), bodyLarge = t.bodyLarge.goat(),
        bodyMedium = t.bodyMedium.goat(), bodySmall = t.bodySmall.goat(),
        labelLarge = t.labelLarge.goat(), labelMedium = t.labelMedium.goat(),
        labelSmall = t.labelSmall.goat(),
    )
}

/** [dark]: as cores escuras ou as brancas (ver [Theme.dark]). */
@Composable
fun GoatTheme(dark: Boolean = true, content: @Composable () -> Unit) {
    // Antes de qualquer filho ler uma cor: quem a leu antes de mudar volta a desenhar-se.
    if (Theme.dark != dark) Theme.dark = dark
    MaterialTheme(colorScheme = Theme.colors, typography = GoatType, content = content)
}

/** Fundo de botão numa forma qualquer: opaco, mais claro enquanto se carrega. */
fun Modifier.glass(shape: Shape, pressed: Boolean = false): Modifier = this
    // In white a soft shadow lifts the white buttons off the light background (as in the mockups).
    .then(if (Theme.dark) Modifier else Modifier.shadow(2.dp, shape, ambientColor = KEY_SHADOW, spotColor = KEY_SHADOW))
    .clip(shape)
    .background(if (pressed) Theme.surfacePressed else Theme.surfaceHigh)

/** Fundo de cartão (listas, teclas do Mais). */
fun Modifier.card(shape: Shape, pressed: Boolean = false): Modifier = this
    .clip(shape)
    .background(if (pressed) Theme.surfaceHigh else Theme.card)

/** O fundo do cartão do que está a dar e da superfície de toque: o gradiente do GoatTV e um brilho no canto. */
fun Modifier.hero(shape: Shape, glow: Float = 0.22f): Modifier = this
    .clip(shape)
    .background(Theme.hero)
    .drawBehind {
        drawRect(Brush.radialGradient(listOf(Theme.accent.copy(alpha = glow), Color.Transparent),
            center = androidx.compose.ui.geometry.Offset(size.width * 0.8f, size.height * 0.1f), radius = size.maxDimension * 0.7f))
    }

/**
 * Um botão do comando: toque curto, ou carregar e manter (manda o início e o fim do toque longo à TV).
 * [pressed] diz ao desenho se está carregado.
 */
@Composable
fun Modifier.pressable(onTap: () -> Unit, onHold: ((Boolean) -> Unit)? = null, pressed: (Boolean) -> Unit = {}): Modifier {
    val scope = rememberCoroutineScope()
    val tap by rememberUpdatedState(onTap)
    val hold by rememberUpdatedState(onHold)
    val press by rememberUpdatedState(pressed)
    // Num toque rápido a tecla acendia e apagava entre dois frames: fica acesa pelo menos PRESSED_MIN_MS.
    val release = remember { arrayOfNulls<Job>(1) }
    // A manter quando o botão sai do ecrã (uma folha que fecha, a TV que se desliga): acaba-se o toque longo (B5).
    val holdingNow = remember { BooleanArray(1) }
    DisposableEffect(Unit) {
        onDispose { if (holdingNow[0]) { holdingNow[0] = false; hold?.invoke(false) } }
    }
    return pointerInput(Unit) {
        awaitEachGesture {
            awaitFirstDown()
            val downAt = SystemClock.uptimeMillis()
            release[0]?.cancel()
            press(true)
            var holding = false
            val timer: Job? = hold?.let { h ->
                scope.launch {
                    delay(Gestures.Key.HOLD_MS)
                    holding = true
                    holdingNow[0] = true
                    h(true)
                }
            }
            val up = waitForUpOrCancellation()
            timer?.cancel()
            holdingNow[0] = false
            if (holding) hold?.invoke(false) else if (up != null) tap()
            release[0] = scope.launch {
                delay((PRESSED_MIN_MS - (SystemClock.uptimeMillis() - downAt)).coerceAtLeast(0))
                press(false)
            }
        }
    }
}

private const val PRESSED_MIN_MS = Gestures.Key.LIT_MIN_MS

/** Botão redondo com um símbolo. [filled]: branco com o símbolo a preto (o botão principal, voltar). */
@Composable
fun GlassKey(
    icon: ImageVector,
    label: String,
    tag: String,
    size: Dp = 60.dp,
    tint: Color = Theme.text,
    filled: Boolean = false,
    onHold: ((Boolean) -> Unit)? = null,
    onTap: () -> Unit,
) {
    var pressed by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (pressed) 0.92f else 1f, spring(dampingRatio = 0.6f, stiffness = 900f), label = "press")
    Box(
        modifier = Modifier
            .size(size)
            .scale(scale)
            .then(if (filled) Modifier.clip(CircleShape).background(if (pressed) Theme.primaryPressed else Theme.primary) else Modifier.glass(CircleShape, pressed))
            .pressable(onTap, onHold) { pressed = it }
            .semantics { contentDescription = label; role = Role.Button }
            .testTag(tag),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = if (filled) Theme.onPrimary else tint, modifier = Modifier.size(size * 0.4f))
    }
}

/** History's clock sits 1/24 right of the icon's middle (its arrow pokes out left): this puts the clock in the middle. */
fun Modifier.centreClock(icon: androidx.compose.ui.graphics.vector.ImageVector, size: androidx.compose.ui.unit.Dp): Modifier =
    if (icon == androidx.compose.material.icons.Icons.Rounded.History) offset(x = -size / 24) else this
