package com.qingyou.swpu.ui.schedule

private val teachingBuilding = Regex("""第?([一二三四五六七八九十百零〇0-9]+)教学楼""")
private val roomSuffix = Regex("""([A-Za-z]?\d[\dA-Za-z-]*室?)$""")

/** Only shorten the card label. Course details and exports always use the original value. */
internal fun roomLabel(raw: String, fits: (String) -> Boolean): String {
    val full = raw.trim()
    if (fits(full)) return full
    val short = teachingBuilding.replace(full) { it.groupValues[1] + "教" }
    val suffix = roomSuffix.find(short) ?: return short
    val room = suffix.value
    val building = short.take(suffix.range.first).trimEnd()
    for (candidate in listOf("$building\n$room", short, room)) {
        if (fits(candidate)) return candidate
    }
    return room
}
