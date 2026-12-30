package it.albyrss.app

import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/** Calcoli sui colori (ARGB in Int), senza dipendenze Android. */

private fun channel(argb: Int, shift: Int) = (argb shr shift and 0xFF) / 255f

/** Tinta 0-360, saturazione e luminosità 0-1. */
fun hslOf(argb: Int): Triple<Float, Float, Float> {
    val r = channel(argb, 16); val g = channel(argb, 8); val b = channel(argb, 0)
    val hi = max(r, max(g, b)); val lo = min(r, min(g, b)); val d = hi - lo
    val l = (hi + lo) / 2
    if (d < 1e-5f) return Triple(0f, 0f, l)
    val s = d / (1 - kotlin.math.abs(2 * l - 1))
    val h = when (hi) { r -> ((g - b) / d + 6) % 6; g -> (b - r) / d + 2; else -> (r - g) / d + 4 } * 60
    return Triple(h, s.coerceIn(0f, 1f), l)
}

fun hsl(h: Float, s: Float, l: Float): Int {
    val hue = ((h % 360) + 360) % 360
    val a = s.coerceIn(0f, 1f) * min(l, 1 - l)
    fun f(n: Int): Int {
        val k = (n + hue / 30) % 12
        return ((l - a * max(-1f, min(min(k - 3, 9 - k), 1f))) * 255 + 0.5f).toInt().coerceIn(0, 255)
    }
    return (0xFF shl 24) or (f(0) shl 16) or (f(8) shl 8) or f(4)
}

/** Luminanza relativa secondo WCAG. */
fun luminance(argb: Int): Float {
    fun c(v: Float) = if (v <= 0.03928f) v / 12.92f else ((v + 0.055f) / 1.055f).pow(2.4f)
    return 0.2126f * c(channel(argb, 16)) + 0.7152f * c(channel(argb, 8)) + 0.0722f * c(channel(argb, 0))
}

fun contrast(a: Int, b: Int): Float {
    val x = luminance(a); val y = luminance(b)
    return (max(x, y) + 0.05f) / (min(x, y) + 0.05f)
}

/** Colore con la luminanza voluta: tinte diverse risultano ugualmente chiare all'occhio. */
fun toned(h: Float, s: Float, target: Float): Int {
    var lo = 0f; var hi = 1f
    repeat(18) { val mid = (lo + hi) / 2; if (luminance(hsl(h, s, mid)) < target) lo = mid else hi = mid }
    return hsl(h, s, (lo + hi) / 2)
}

/** Inchiostro o bianco, quello che si legge meglio; il nero pieno nei casi limite. */
fun onColor(bg: Int, ink: Int): Int {
    val white = 0xFFFFFFFF.toInt()
    val best = if (contrast(bg, ink) >= contrast(bg, white)) ink else white
    if (contrast(bg, best) >= 4.5f) return best
    val black = 0xFF000000.toInt()
    return if (contrast(bg, black) > contrast(bg, white)) black else white
}

/** Lo stesso colore, scurito o schiarito quanto basta per leggersi sullo sfondo. */
fun readable(argb: Int, bg: Int, ratio: Float = 4.5f): Int {
    if (contrast(argb, bg) >= ratio) return argb
    val (h, s, l) = hslOf(argb)
    val step = if (luminance(bg) > 0.18f) -0.01f else 0.01f
    var v = l
    while (v in 0f..1f) { v += step; val c = hsl(h, s, v.coerceIn(0f, 1f)); if (contrast(c, bg) >= ratio) return c }
    return if (step < 0) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
}

/** Tutti i colori dell'app, ricavati da quello scelto. */
class Shades(accent: Int, val dark: Boolean) {
    private val seed = hslOf(accent)
    private val h = seed.first
    private val k = min(1f, seed.second / 0.4f)      // un grigio resta un tema grigio
    // Fondo e testi: viola tenue con i colori caldi e i verdi, la stessa tinta scelta con azzurri, blu e viola.
    private val base = if (h in 175f..325f) h else 253f
    val background = if (dark) hsl(base, 0.30f * k, 0.075f) else hsl(base, 0.45f * k, 0.965f)
    val card = if (dark) hsl(base, 0.22f * k, 0.14f) else 0xFFFFFFFF.toInt()
    val raised = if (dark) hsl(base, 0.20f * k, 0.20f) else hsl(base, 0.35f * k, 0.92f)
    val line = if (dark) hsl(base, 0.18f * k, 0.26f) else hsl(base, 0.25f * k, 0.86f)
    val ink = if (dark) hsl(base, 0.30f * k, 0.95f) else hsl(base, 0.40f * k, 0.155f)
    val soft = if (dark) toned(base, 0.15f * k, 0.50f) else toned(base, 0.17f * k, 0.085f)
    // Su sfondo scuro una tinta quasi nera sparirebbe (e viceversa).
    val accent = readable(accent, background, 1.5f)
    val onAccent = onColor(this.accent, hsl(base, 0.40f * k, 0.10f))
    val primary = readable(accent, if (dark) card else background)
    val deep = if (dark) raised else hsl(base, 0.50f * k, 0.24f)
    val tiles: List<Int> = listOf(Triple(190f, 0.95f, 0.64f), Triple(100f, 0.55f, 0.73f), Triple(36f, 1f, 0.71f), Triple(258f, 0.95f, 0.68f))
        .map { (turn, sat, lum) -> // i verdi sembrano sempre più accesi degli altri
            val hue = ((h + turn) % 360 + 360) % 360
            val calm = if (hue in 75f..165f) 0.55f else sat
            if (dark) toned(hue, 0.50f * k, 0.055f) else toned(hue, calm * k, lum)
        }
    val mark = if (dark) toned(h + 36, 0.75f * k, 0.11f) else toned(h + 36, 1f * k, 0.72f)
}
