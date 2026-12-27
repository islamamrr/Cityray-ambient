package dev.carapps.ambient.scene

/** Things that ride on the roof. */
enum class Cargo(val label: String) {
    NONE("Nothing"),
    SUITCASES("Suitcases"),
    SURFBOARD("Surfboard"),
    TENT("Roof tent"),
    LANTERN("Ramadan lantern"),
    TREE("Christmas tree"),
    GIFTS("Gifts"),
    WATERMELONS("Watermelons"),
    PALM("Palm crates"),
    BICYCLE("Bicycle"),
}

/** Who else is in the car. */
enum class Passenger(val label: String) {
    NONE("Nobody"),
    DOG("A dog with its head out"),
    CAT("A cat on the back shelf"),
    DUCK("A rubber duck on the dashboard"),
}

/** Drawn on the paint. The ones with [stars] come with finding that many of the day's three things. */
enum class Sticker(val label: String, val stars: Int = 0) {
    NONE("None"),
    STRIPE("Racing stripe"),
    FLAG("Red, white and black"),
    CHECKER("Checkers"),
    HEARTS("Hearts"),
    FLOWERS("Flowers", 1),
    WAVES("Waves", 3),
    PYRAMIDS("Pyramids", 5),
    FLAMES("Flames", 8),
    STARRY("Starry night", 12);

    /** The colour at column [x], row [y] of the car sprite, or 0 for bare paint. [t] in seconds. */
    fun at(x: Int, y: Int, t: Double): Int {
        fun picture(rows: Array<String>, x0: Int, y0: Int) = rows.getOrNull(y - y0)?.getOrNull(x - x0) ?: '.'
        return when (this) {
            NONE -> 0
            STRIPE -> if (y == 8 || y == 9) 0xD8342E else if (y == 10) 0x28407A else 0
            FLAG -> if (x in 26..45) (if (y in 7..8) 0xCE2B37 else if (y in 9..10) 0xF8F8F4 else if (y in 11..12) 0x202024 else 0) else 0
            CHECKER -> if (y in 9..12) (if ((x / 2 + y / 2) % 2 == 0) 0x1E1E26 else 0xF8D040) else 0
            HEARTS -> if (picture(HEART, 24 + (x - 24) / 9 * 9, 8) == '#' && x in 24..49) 0xF04A6E else 0
            FLOWERS -> { val c = picture(FLOWER, 23 + (x - 23) / 7 * 7, 7 + ((x - 23) / 7) % 2 * 2); if (x !in 23..50 || c == '.') 0 else if (c == 'o') 0xFFD84A else intArrayOf(0xF06A9A, 0x5AA8E8, 0xF08A3C, 0xB07AE0)[(x - 23) / 7 % 4] }
            WAVES -> { val s = kotlin.math.sin(x * 0.55); if (y >= 10 + s * 1.3) (if (y < 11 + s * 1.3) 0xF4FBFF else 0x2E86C0) else 0 }
            PYRAMIDS -> { val a = kotlin.math.abs(x - 30); val b = kotlin.math.abs(x - 42); if (y in 7..12 && (a <= y - 7 || y >= 9 && b <= y - 9)) (if (a <= y - 7 && x > 30 || a > y - 7 && x > 42) 0xC08A40 else 0xF0C468) else if ((x - 49) * (x - 49) + (y - 8) * (y - 8) <= 3) 0xF08A3C else 0 }
            FLAMES -> { val reach = 58 - (y - 6) * 2 - (if (y % 3 == 0) 0 else if (y % 3 == 1) 9 else 4); if (y < 8 || x < reach - 8 && x < 40 - y) 0 else if (x > reach + 4) 0xF8D040 else if (x > reach - 8) 0xF07A28 else 0 }
            STARRY -> { val r = Px.rnd(x * 13 + y * 97, 1600); if (r < 0.10f) (if (kotlin.math.sin(t * 2 + r * 400) > -0.3) 0xFFF4C0 else 0x8A90C8) else if ((x - 38) * (x - 38) + (y - 8) * (y - 8) in 0..4 && x < 39) 0xFFE890 else 0x26305E }
        }
    }

    private companion object {
        val HEART = arrayOf("##.##", "#####", ".###.", "..#..")
        val FLOWER = arrayOf(".#.", "#o#", ".#.")
    }
}

/** Paints for the car. The first is the real one. */
object Paints {
    val names = arrayOf("White (yours)", "Nile blue", "Desert sand", "Bougainvillea", "Mint", "Taxi black and white", "Sunset orange", "Graphite")
    private val body = intArrayOf(0xF4F4F0, 0x3E7FC0, 0xD9B780, 0xD8487E, 0x8AD0B0, 0x23252C, 0xF0803A, 0x5A606C)

    /** Body, body shade and lower shade for paint [i]; the taxi's lower half is white. */
    fun shades(i: Int): IntArray {
        if (i <= 0 || i >= body.size) return intArrayOf(0xF4F4F0, 0xE2E4E4, 0xC6CACE)
        if (i == 5) return intArrayOf(0x23252C, 0xE8E8E4, 0xCFD2D4)
        val c = body[i]
        return intArrayOf(c, Px.mix(c, 0x000000, 0.12f), Px.mix(c, 0x000000, 0.25f))
    }
}

/** What the roof carries when it's left to choose: the season's thing, or something for the weekend. */
fun autoCargo(date: java.time.LocalDate, festival: Festival?): Cargo {
    val friday = date.dayOfWeek == java.time.DayOfWeek.FRIDAY || date.dayOfWeek == java.time.DayOfWeek.SATURDAY
    return when (festival) {
        Festival.RAMADAN -> Cargo.LANTERN
        Festival.CHRISTMAS -> Cargo.TREE
        Festival.NEW_YEAR, Festival.PERSONAL, Festival.EID_FITR, Festival.MOTHERS_DAY -> Cargo.GIFTS
        Festival.SHAM -> Cargo.BICYCLE
        else -> when {
            friday && date.monthValue in 6..9 -> if (date.dayOfYear % 14 < 7) Cargo.SURFBOARD else Cargo.WATERMELONS
            friday && (date.monthValue >= 11 || date.monthValue <= 3) -> Cargo.TENT
            friday -> Cargo.BICYCLE
            date.monthValue in 9..10 && date.dayOfYear % 5 == 0 -> Cargo.PALM
            date.dayOfYear % 9 == 0 -> Cargo.SUITCASES
            else -> Cargo.NONE
        }
    }
}
