package dev.carapps.ambient.scene

/** A chunky 5x7 pixel font for the clock: digits, colon and a few letters for "AM"/"PM". */
object PixelFont {
    const val HEIGHT = 7

    private val glyphs: Map<Char, Array<String>> = mapOf(
        '0' to arrayOf(".###.", "#...#", "#..##", "#.#.#", "##..#", "#...#", ".###."),
        '1' to arrayOf("..#..", ".##..", "..#..", "..#..", "..#..", "..#..", ".###."),
        '2' to arrayOf(".###.", "#...#", "....#", "...#.", "..#..", ".#...", "#####"),
        '3' to arrayOf("####.", "....#", "....#", ".###.", "....#", "....#", "####."),
        '4' to arrayOf("...#.", "..##.", ".#.#.", "#..#.", "#####", "...#.", "...#."),
        '5' to arrayOf("#####", "#....", "####.", "....#", "....#", "#...#", ".###."),
        '6' to arrayOf("..##.", ".#...", "#....", "####.", "#...#", "#...#", ".###."),
        '7' to arrayOf("#####", "....#", "...#.", "..#..", ".#...", ".#...", ".#..."),
        '8' to arrayOf(".###.", "#...#", "#...#", ".###.", "#...#", "#...#", ".###."),
        '9' to arrayOf(".###.", "#...#", "#...#", ".####", "....#", "...#.", ".##.."),
        ':' to arrayOf(".", ".", "#", ".", "#", ".", "."),
        ' ' to arrayOf("..", "..", "..", "..", "..", "..", ".."),
    )

    fun glyph(c: Char): Array<String> = glyphs[c] ?: glyphs[' ']!!

    /** Width in font pixels, with one pixel between characters. */
    fun width(text: String): Int = text.sumOf { glyph(it)[0].length } + (text.length - 1).coerceAtLeast(0)

    /** Calls [block] with (column, row) for every lit pixel of [text]. */
    inline fun forEachPixel(text: String, block: (Int, Int) -> Unit) {
        var x = 0
        for (ch in text) {
            val g = glyph(ch)
            for (row in 0 until HEIGHT) {
                val line = g[row]
                for (col in line.indices) if (line[col] == '#') block(x + col, row)
            }
            x += g[0].length + 1
        }
    }
}
