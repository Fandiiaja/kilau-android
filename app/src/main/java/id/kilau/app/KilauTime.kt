package id.kilau.app

import java.util.Date

fun timeAgoId(d: Date?): String {
    if (d == null) return "baru saja"
    val s = (System.currentTimeMillis() - d.time) / 1000
    return when {
        s < 60 -> "baru saja"
        s < 3600 -> "${s / 60} mnt"
        s < 86400 -> "${s / 3600} jam"
        s < 86400 * 7 -> "${s / 86400} hr"
        else -> "${s / (86400 * 7)} mgg"
    }
}
