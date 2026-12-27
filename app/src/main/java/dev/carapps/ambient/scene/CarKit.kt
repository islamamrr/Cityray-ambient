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
