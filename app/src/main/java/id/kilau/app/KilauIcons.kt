package id.kilau.app

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

private fun icon(name: String, vararg paths: String, filled: Boolean = false): ImageVector =
    ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
        for (p in paths) {
            addPath(
                pathData = addPathNodes(p),
                fill = if (filled) SolidColor(Color.Black) else null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.8f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            )
        }
    }.build()

private const val HEART =
    "M12 20.5s-7.5-4.6-9-9.5C2 7.7 4 5 7 5c2 0 3.5 1 5 3c1.5-2 3-3 5-3c3 0 5 2.7 4 6c-1.5 4.9-9 9.5-9 9.5z"
private const val BOOKMARK = "M6 3h12v18l-6-4.5L6 21z"

object KilauIcons {
    val Heart = icon("heart", HEART)
    val HeartFilled = icon("heartFilled", HEART, filled = true)
    val Comment = icon("comment", "M21 11.5a8.5 8.5 0 0 1-12.3 7.6L3 21l1.9-5.5A8.5 8.5 0 1 1 21 11.5z")
    val Share = icon("share", "M21 4L3 11l6.5 2.5L12 20z", "M21 4L9.5 13.5")
    val Bookmark = icon("bookmark", BOOKMARK)
    val BookmarkFilled = icon("bookmarkFilled", BOOKMARK, filled = true)
    val Home = icon("home", "M3 11L12 3L21 11v9a1 1 0 0 1-1 1h-5v-6H9v6H4a1 1 0 0 1-1-1z")
    val Search = icon("search", "M11 4a7 7 0 1 0 0 14a7 7 0 0 0 0-14z", "M21 21L16.5 16.5")
    val Add = icon("add", "M8 3h8a5 5 0 0 1 5 5v8a5 5 0 0 1-5 5H8a5 5 0 0 1-5-5V8a5 5 0 0 1 5-5z", "M12 8v8M8 12h8")
    val Reels = icon("reels", "M12 3a9 9 0 1 0 0 18a9 9 0 0 0 0-18z", "M10 8.5L15.5 12L10 15.5z")
    val More = icon("more", "M5 12h0.01M12 12h0.01M19 12h0.01")
}
