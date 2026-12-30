package it.albyrss.app

import org.junit.Assert.*
import org.junit.Test

class ColorTest {
    @Test fun andataERitorno() {
        for (c in listOf(0xFFFF7A59, 0xFF1457D9, 0xFF00AA44, 0xFF808080, 0xFF000000, 0xFFFFFFFF)) {
            val (h, s, l) = hslOf(c.toInt())
            assertEquals(c.toInt(), hsl(h, s, l))
        }
    }

    /** Qualunque colore si scelga, ogni testo deve restare leggibile nei due temi. */
    @Test fun sempreLeggibile() {
        for (hue in 0 until 360 step 9) for (s in listOf(0f, 0.2f, 0.6f, 1f)) for (l in listOf(0f, 0.1f, 0.3f, 0.5f, 0.7f, 0.9f, 1f)) for (dark in listOf(false, true)) {
            val c = hsl(hue.toFloat(), s, l)
            val p = Shades(c, dark)
            val who = "%08x scuro=%s".format(c, dark)
            fun ok(a: Int, b: Int, what: String) = assertTrue("$who $what ${contrast(a, b)}", contrast(a, b) >= 4.45f)
            ok(p.onAccent, p.accent, "testo sul colore")
            for (bg in listOf(p.background, p.card, p.raised, p.mark) + p.tiles) ok(p.ink, bg, "testo")
            for (bg in listOf(p.background, p.card)) { ok(p.soft, bg, "testo secondario"); ok(p.primary, bg, "accento") }
            for (t in p.tiles) ok(p.soft, t, "secondario sui riquadri")
            ok(0xFFFFFFFF.toInt(), p.deep, "pulsante")
        }
    }
}
