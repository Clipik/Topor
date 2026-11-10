package app.topor.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp
import app.topor.core.domain.Currency

/**
 * The icons the app needs, taken from Lucide (lucide.dev, ISC licence): 24×24, 2px round strokes.
 * Arc flags are written out in full ("0 0 1", not "001") so every path parser reads them the same way.
 */
object Icons {
    private fun icon(name: String, vararg paths: String): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
            for (p in paths) {
                addPath(
                    addPathNodes(p),
                    fill = null,
                    stroke = SolidColor(Color.White),
                    strokeLineWidth = 2f,
                    strokeLineCap = StrokeCap.Round,
                    strokeLineJoin = StrokeJoin.Round,
                )
            }
        }.build()

    /** A circle as a path, the way Lucide's `<circle>` is drawn. */
    private fun circle(cx: Float, cy: Float, r: Float) = "M${cx - r} ${cy}a$r $r 0 1 0 ${2 * r} 0a$r $r 0 1 0 ${-2 * r} 0"

    /** lucide arrow-right */
    val Next = icon("arrow-right", "M5 12h14", "m12 5 7 7-7 7")

    /** lucide arrow-left */
    val Back = icon("arrow-left", "m12 19-7-7 7-7", "M19 12H5")

    /** lucide ellipsis */
    val More = icon("ellipsis", circle(12f, 12f, 1f), circle(19f, 12f, 1f), circle(5f, 12f, 1f))

    /** lucide rotate-ccw-clock */
    val Repeat = icon(
        "rotate-ccw-clock",
        "M3 12a9 9 0 1 0 9-9 9.75 9.75 0 0 0-6.74 2.74L3 8",
        "M3 3v5h5",
        "M12 7v5l4 2",
    )

    /** lucide camera */
    val Camera = icon(
        "camera",
        "M13.997 4a2 2 0 0 1 1.76 1.05l.486.9A2 2 0 0 0 18.003 7H20a2 2 0 0 1 2 2v9a2 2 0 0 1-2 2H4a2 2 0 0 1-2-2V9a2 2 0 0 1 2-2h1.997a2 2 0 0 0 1.759-1.048l.489-.904A2 2 0 0 1 10.004 4z",
        circle(12f, 13f, 3f),
    )

    /** lucide image */
    val Gallery = icon(
        "image",
        "M5 3h14a2 2 0 0 1 2 2v14a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2z",
        circle(9f, 9f, 2f),
        "m21 15-3.086-3.086a2 2 0 0 0-2.828 0L6 21",
    )

    /** lucide trash-2 */
    val Delete = icon(
        "trash-2",
        "M10 11v6",
        "M14 11v6",
        "M19 6v14a2 2 0 0 1-2 2H7a2 2 0 0 1-2-2V6",
        "M3 6h18",
        "M8 6V4a2 2 0 0 1 2-2h4a2 2 0 0 1 2 2v2",
    )

    /** lucide x */
    val Close = icon("x", "M18 6 6 18", "m6 6 12 12")

    /** lucide check */
    val Check = icon("check", "M20 6 9 17l-5-5")

    /** lucide pencil */
    val Edit = icon(
        "pencil",
        "M21.174 6.812a1 1 0 0 0-3.986-3.987L3.842 16.174a2 2 0 0 0-.5.83l-1.321 4.352a.5.5 0 0 0 .623.622l4.353-1.32a2 2 0 0 0 .83-.497z",
        "m15 5 4 4",
    )

    /** lucide plus */
    val Add = icon("plus", "M5 12h14", "M12 5v14")

    /** lucide dollar-sign */
    val Dollar = icon("dollar-sign", "M12 3v18", "M17 5H9.5a1 1 0 0 0 0 7h5a1 1 0 0 1 0 7H6")

    /** lucide russian-ruble */
    val Ruble = icon("russian-ruble", "M4 16h6", "M7 20V5a1 1 0 0 1 1-1h6a4 4 0 0 1 0 8H4")

    /**
     * Lucide has no baht sign, so this one is drawn in the same style: a B with a stroke through it,
     * centred on the 24×24 grid (x 7–17, y 3–21) so it sits in the middle of its button.
     */
    val Baht = icon("baht-sign", "M7 6v12", "M7 6h6a3 3 0 0 1 0 6H7", "M7 12h7a3 3 0 0 1 0 6H7", "M11 3v18")

    fun currency(c: Currency): ImageVector = when (c) {
        Currency.RUB -> Ruble
        Currency.USD -> Dollar
        Currency.THB -> Baht
    }
}
