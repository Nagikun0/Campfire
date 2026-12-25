package top.mccampfire.app.core

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.symbol.VariableSymbol
import top.yukonga.miuix.kmp.symbol.toImageVector
import java.util.concurrent.ConcurrentHashMap

private val SymbolVectors = ConcurrentHashMap<String, ImageVector>()

/** Vector form of this symbol at its default weight, built once per symbol. */
fun VariableSymbol.vector(): ImageVector =
    SymbolVectors.getOrPut(name) { toImageVector() }

/** Adds a rounded line to an outlined symbol. */
private fun ImageVector.Builder.line(path: String, width: Float) = addPath(
    pathData = addPathNodes(path),
    stroke = SolidColor(Color.Black),
    strokeLineWidth = width,
    strokeLineCap = StrokeCap.Round,
    strokeLineJoin = StrokeJoin.Round,
)

/** Outlined person in a circle. */
val PersonSymbol: ImageVector by lazy {
    ImageVector.Builder("Person", 24.dp, 24.dp, 24f, 24f).apply {
        line("M3.4,12 A8.6,8.6 0 1 1 20.6,12 A8.6,8.6 0 1 1 3.4,12 Z", 1.55f)
        line("M9.2,10 A2.8,2.8 0 1 1 14.8,10 A2.8,2.8 0 1 1 9.2,10 Z", 1.55f)
        line("M6.6,18.4 C7.6,16.2 9.6,15.2 12,15.2 C14.4,15.2 16.4,16.2 17.4,18.4", 1.55f)
    }.build()
}

/** Outlined game controller. */
val GamepadSymbol: ImageVector by lazy {
    ImageVector.Builder("Gamepad", 24.dp, 24.dp, 24f, 24f).apply {
        line("M8,6.6 L16,6.6 A4.2,4.2 0 0 1 20.1,10 L21,14.6 A2.4,2.4 0 0 1 16.8,16.6 L15.3,14.8 L8.7,14.8 L7.2,16.6 A2.4,2.4 0 0 1 3,14.6 L3.9,10 A4.2,4.2 0 0 1 8,6.6 Z", 1.55f)
        line("M8.5,9.1 L8.5,12.1 M7,10.6 L10,10.6", 1.45f)
        line("M14.2,11.5 L14.21,11.5 M16.5,9.8 L16.51,9.8", 1.75f)
    }.build()
}
