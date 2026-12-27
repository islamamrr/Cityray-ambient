package dev.carapps.ambient.scene

/**
 * String-art sprites. Every sprite faces right; the scene mirrors them for things
 * driving the other way. The letters are looked up in a palette by the scene.
 */
object Sprites {

    /**
     * Our car: a white Geely Cityray with its black floating roof, silver roof rails,
     * black wheel-arch cladding, slim LED day lights and a red tail light.
     * K outline, X rails, R black roof and pillars, G glass, g glint, W white, w white shade,
     * s lower shade, C cladding, T/t tail light, L DRL, l headlight, D shut line, H handle.
     * The wheels are drawn separately (centres in [CAR_WHEELS]) so they can turn.
     */
    val CAR = arrayOf(
        ".................KKKKKKKKXXXXXXXXXXXXXXXXXXXXKKK...................",
        "...............KKRRRRRRRRRRRRRRRRRRRRRRRRRRRRRRRKK.................",
        "..............KRRRRRRRRRRGGGgGGGGGRRGGGGGGGGGGgGRRKKK..............",
        ".............KKRRRRRRGGGGGGGGgGGGGRRGGGGGGGGGGGgGGGRRKKK...........",
        "............KRRRRRGGGGGGGGGGGGgGGGRRGGGGGGGGGGGGgGGGGGRRKK.........",
        "...........KRRRRGGGGGGGGGGGGGGGGGGRRGGGGGGGGGGGGGGGGGGRRRRKK.......",
        ".......KKKKWWWWWWWWWWDWWWWWWWWWWWWWDWWWWWWWWWWWWWWWWWWRRWWWWKKKK...",
        "......KTTTTTWWWWWWWWWDWWWWWWWWWWWWWDWWWWWWWWWWWWWWWWWWWWWWLLLLLLK..",
        ".....KtttWWWWWWWWWWWWDWWWWWHHHWWWWWDWWWWWWHHHWWWWWWWWWWWWWWWWWWWWK.",
        ".....KWWWWWWCCCCCCCWWDWWWWWWWWWWWWWDWWWWWWWWWWWWWCCCCCCCWWWWWllllWK",
        "....KwwwwwCC.......CCwwwwwwwwwwwwwwwwwwwwwwwwwwCC.......CCwwwwwwwwK",
        "....KwwwwCC.........CCwwwwwwwwwwwwwDwwwwwwwwwwCC.........CCwwwCCCCK",
        "....KssssC...........CsssssssssssssDssssssssssC...........CssssCCCK",
        "....KsssC.............CssssssssssssDsssssssssC.............CsssssK.",
        ".....KCCC.............CCCCCCCCCCCCCCCCCCCCCCCC.............CCCCCK..",
        "......KCC.............CCCCCCCCCCCCCCCCCCCCCCCC.............CCCKK...",
        ".......KC.............CCCCCCCCCCCCCCCCCCCCCCCC.............CKK.....",
        "......................CKKKKKKKKKKKKKKKKKKKKKKC.............C.......",
    )
    const val CAR_W = 67
    val CAR_WHEELS = intArrayOf(15, 52)
    const val CAR_WHEEL_Y = 16
    const val CAR_WHEEL_R = 6.3f
    const val CAR_WINDOW_X = 44 // the driver's window, where music notes come out
    const val CAR_HEAD_X = 64
    const val CAR_HEAD_Y = 7

    // ---------- Other traffic (B body colour, b body shade, G glass, S stripe, O tyre) ----------

    val SEDAN = arrayOf(
        "...........KKKKKKKKKK.............",
        ".........KKGGGGGKGGGGKK...........",
        "........KGGGGGGGKGGGGGGKK.........",
        "....KKKKBBBBBBBBBBBBBBBBBBKKKK....",
        "..KKBBBBBBBBBBBBBBBBBBBBBBBBBBKK..",
        ".KTBBBBBBBBBBBBBBBBBBBBBBBBBBBBLK.",
        ".KbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbK.",
        ".KbbKOOOKbbbbbbbbbbbbbbKOOOKbbbbK.",
        "..KKOOOOOKKKKKKKKKKKKKKOOOOOKKKK..",
        "....OOOOO..............OOOOO......",
        ".....OOO................OOO.......",
    )

    /** The white Egyptian microbus with its blue stripe. */
    val MICROBUS = arrayOf(
        "...KKKKKKKKKKKKKKKKKKKKKKKKKKKKK......",
        "..KBBBBBBBBBBBBBBBBBBBBBBBBBBBBBKK....",
        "..KBGGGGBGGGGBGGGGBGGGGBGGGGBGGGGBK...",
        "..KBGGGGBGGGGBGGGGBGGGGBGGGGBGGGGGBK..",
        "..KBGGGGBGGGGBGGGGBGGGGBGGGGBGGGGGGBK.",
        "..KBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBK.",
        "..KSSSSSSSSSSSSSSSSSSSSSSSSSSSSSSSSSK.",
        "..KBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBLK.",
        "..KTBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBK.",
        "..KbbbKOOOKbbbbbbbbbbbbbbbbbKOOOKbbbK.",
        "...KKOOOOOOKKKKKKKKKKKKKKKKOOOOOOKKK..",
        ".....OOOOOO................OOOOOO.....",
        "......OOOO..................OOOO......",
    )

    val TRUCK = arrayOf(
        "KKKKKKKKKKKKKKKKKKKKKKKKKKKKK.............",
        "KSSSSSSSSSSSSSSSSSSSSSSSSSSSK..KKKKKKK....",
        "KSSSSSSSSSSSSSSSSSSSSSSSSSSSK.KBBBBBGGK...",
        "KSSSSSSSSSSSSSSSSSSSSSSSSSSSK.KBBBBBGGGK..",
        "KSSSSSSSSSSSSSSSSSSSSSSSSSSSK.KBBBBBGGGGK.",
        "KSSSSSSSSSSSSSSSSSSSSSSSSSSSK.KBBBBBBBBBK.",
        "KSSSSSSSSSSSSSSSSSSSSSSSSSSSKKKBBBBBBBBLK.",
        "KTKKKKKKKKKKKKKKKKKKKKKKKKKKKKKbbbbbbbbbK.",
        ".KKOOOOKKOOOOKKKKKKKKKKKKKKKKKKKKOOOOKKKK.",
        "..OOOOOOOOOOOO..................OOOOOO....",
        "...OOOO..OOOO....................OOOO.....",
    )

    /** A tuk-tuk, as seen on every Egyptian side street. */
    val TUKTUK = arrayOf(
        "...KKKKKKKKKK....",
        "..KBBBBBBBBBBK...",
        "..KB.......KBGK..",
        "..KB.......KBGGK.",
        "..KB.......KBGGGK",
        "..KBBBBBBBBBBBBBK",
        "..KbbbbbbbbbbbbLK",
        "..KKOOOKKKKKKOOKK",
        "...OOOOO....OOOO.",
        "....OOO......OO..",
    )

    val BICYCLE = arrayOf(
        ".......PP..",
        ".......PP..",
        "......PPP..",
        ".....PPPP..",
        "......PP...",
        "...KKKKKK..",
        ".OOO.K.KOOO",
        "O...OK.O...O",
        "O.K.O.KO.K.O",
        "O...O..O...O",
        ".OOO....OOO.",
    )

    val DONKEY_CART = arrayOf(
        "............................PP.",
        "............................PP.",
        "...........................PPPP",
        "..........................PPPPP",
        "..A.A................KKKKKKKKKK",
        "..AAAA...............KBBBBBBBBK",
        ".AAAAAAAAAAAAA.......KBBBBBBBBK",
        "AA.AAAAAAAAAAAAKKKKKKKKKKKKKKKK",
        "....AAAAAAAAAA.........OOOO....",
        "....A.A....A.A........OO..OO...",
        "....A.A....A.A........OO..OO...",
        "......................OOOOO....",
    )

    // ---------- Critters and people ----------

    val CAT = arrayOf(
        ".A...A.....",
        ".AA.AA.....",
        ".AAAAA.....",
        ".AEAEA.....",
        ".AAAAA.....",
        "..AAAA....A",
        "..AAAAA..A.",
        "..AAAAAAA..",
        "..AA.AA....",
    )

    val DOG_A = arrayOf(
        "..........AA.",
        "..........AAA",
        ".A.......AAEA",
        "..AAAAAAAAAAA",
        "...AAAAAAAAA.",
        "...AAAAAAAA..",
        "...A.A..A.A..",
        "..A..A..A..A.",
    )
    val DOG_B = arrayOf(
        "..........AA.",
        ".A........AAA",
        "..A......AAEA",
        "..AAAAAAAAAAA",
        "...AAAAAAAAA.",
        "...AAAAAAAA..",
        "....AA..AA...",
        "....AA..AA...",
    )

    val PERSON = arrayOf(
        ".HH..",
        ".FF..",
        ".FF..",
        "SSSS.",
        "SSSS.",
        "SSSS.",
        ".PP..",
        ".PP..",
        ".PP..",
        ".P.P.",
    )
    val PERSON_WAVE = arrayOf(
        ".HH.F",
        ".FF.S",
        ".FF.S",
        "SSSS.",
        "SSSS.",
        "SSSS.",
        ".PP..",
        ".PP..",
        ".PP..",
        ".P.P.",
    )

    val COW = arrayOf(
        "................",
        "AAAAAAAAAAA..HH.",
        "AWWAAAWWAAAAAAAH",
        "AWWWAAAWAAAAAAE.",
        "AAAAWWAAAAAAAAA.",
        "AAAAAAAAAAAAA...",
        ".A.A.....A.A....",
        ".A.A.....A.A....",
    )

    val CAMEL_RIDER = arrayOf(
        "......SS.......",
        "......SS.......",
        ".....SSSS......",
        "......SS....AA.",
        "....AAAAA...AAA",
        "..AAAAAAAAA.A..",
        ".AAAAAAAAAAAA..",
        "AAAAAAAAAAAA...",
        ".AAAAAAAAAA....",
        ".A.A.....A.A...",
        ".A.A.....A.A...",
        ".A.A.....A.A...",
        ".A.A.....A.A...",
    )

    val KID_A = arrayOf("HH", "FF", "SS", "SS", "PP", "PP", "P.P")
    val KID_B = arrayOf("HH", "FF", "SS", "SS", "PP", "PP", ".P")

    val FISH = arrayOf(
        "A..AAA.",
        "AAAAAAE",
        "A..AAA.",
    )

    val NOTE = arrayOf(
        "..AAA",
        "..A.A",
        "..A..",
        "..A..",
        "AAA..",
        "AAA..",
    )

    val HEART = arrayOf(
        ".A.A.",
        "AAAAA",
        ".AAA.",
        "..A..",
    )

    // ---------- Easter eggs ----------

    val SAUCER = arrayOf(
        "......GGG......",
        ".....GGGGG.....",
        "...KKKKKKKKK...",
        ".KKKKKKKKKKKKK.",
        "KYKKKYKKKYKKKYK",
        ".KKKKKKKKKKKKK.",
    )

    val ALIEN_A = arrayOf(
        "A...A..",
        ".AAA...",
        "AEAEA..",
        "AAAAA..",
        ".AAA..A",
        "AAAAAAA",
        ".A.A...",
    )
    val ALIEN_B = arrayOf(
        "A...A.A",
        ".AAA..A",
        "AEAEA.A",
        "AAAAA.A",
        ".AAA.A.",
        "AAAAA..",
        ".A.A...",
    )

    val ASTRONAUT = arrayOf(
        "..WWWW...",
        ".WGGGGW..",
        ".WGGGGW..",
        "BWWWWWWW.",
        "BWWWWWWWW",
        "BWWWWWW.W",
        ".WWWWWW..",
        ".WW..WW..",
        ".WW..WW..",
    )

    val MUMMY_A = arrayOf(
        ".WWW.",
        ".WEW.",
        ".WWW.",
        "WWWWW",
        "W.W.W",
        "WWWWW",
        "..WWW",
        ".WW.W",
        ".W..W",
        ".W...",
    )
    val MUMMY_B = arrayOf(
        ".WWW.",
        ".WEW.",
        ".WWW.",
        "WWWWW",
        "W.W.W",
        "WWWWW",
        ".WWW.",
        ".W.W.",
        ".W.W.",
        ".W.W.",
    )

    val DINO = arrayOf(
        "......AAAAA.",
        ".....AAAAEAA",
        ".....AAAAAAA",
        ".....AAAAWWW",
        ".....AAAAA..",
        ".....AAAA...",
        ".....AAAA...",
        "....AAAAA...",
        "....AAAAA...",
        "...AAAAAA...",
        "..AAAAAAA...",
    )

    val SLEIGH = arrayOf(
        "..............................RR",
        "........A.A......A.A.........RRR",
        ".......AAA......AAA....SSSS..RW.",
        "..AAAAAAA..AAAAAAA....SRRRRSRRRR",
        "..AAAAAA...AAAAAA.....SRRRRRRRRR",
        "..A...A....A...A......SSSSSSSSS.",
        "......................S.....S...",
    )

    val SHADES = arrayOf(
        "KKKKK.KKKKK",
        "KKKKKKKKKKK",
        ".KKK...KKK.",
    )

    // ---------- Train ----------

    val LOCO = arrayOf(
        "......KKKKKKKKKKKKKKKKKKK....",
        ".....KBBBBBBBBBBBBBBBBBBBK...",
        "....KBBGGGBBGGGBBBBBBBBGGBK..",
        "...KBBBGGGBBGGGBBBBBBBBGGGBK.",
        "..KBBBBBBBBBBBBBBBBBBBBBBBBLK",
        "..KSSSSSSSSSSSSSSSSSSSSSSSSSK",
        "..KBBBBBBBBBBBBBBBBBBBBBBBBBK",
        "...KKOOKKOOKKKKKKKKKKOOKKOOK.",
    )
    val CARRIAGE = arrayOf(
        "KKKKKKKKKKKKKKKKKKKKKKKKKKK.",
        "KBBBBBBBBBBBBBBBBBBBBBBBBBK.",
        "KBGGGBBGGGBBGGGBBGGGBBGGGBK.",
        "KBGGGBBGGGBBGGGBBGGGBBGGGBKK",
        "KBBBBBBBBBBBBBBBBBBBBBBBBBK.",
        "KSSSSSSSSSSSSSSSSSSSSSSSSSK.",
        "KBBBBBBBBBBBBBBBBBBBBBBBBBK.",
        ".KKOOKKOOKKKKKKKKKKOOKKOOK..",
    )
}

/** A 3x5 pixel font for tiny signs and speech bubbles. Unknown chars draw as blanks. */
object TinyFont {
    private val glyphs = mapOf(
        'A' to "010101111101101", 'B' to "110101110101110", 'C' to "011100100100011",
        'D' to "110101101101110", 'E' to "111100110100111", 'F' to "111100110100100",
        'G' to "011100101101011", 'H' to "101101111101101", 'I' to "111010010010111",
        'K' to "101101110101101", 'L' to "100100100100111", 'M' to "101111111101101",
        'N' to "110101101101101", 'O' to "010101101101010", 'P' to "110101110100100",
        'R' to "110101110101101", 'S' to "011100010001110", 'T' to "111010010010010",
        'U' to "101101101101111", 'W' to "101101111111101", 'X' to "101101010101101",
        'Y' to "101101010010010", 'Z' to "111001010100111", 'V' to "101101101101010",
        '0' to "111101101101111", '1' to "010110010010111", '2' to "110001010100111",
        '3' to "110001010001110", '4' to "101101111001001", '5' to "111100110001110",
        '6' to "011100111101111", '7' to "111001010010010", '8' to "111101111101111",
        '9' to "111101111001110", '!' to "010010010000010", '?' to "110001010000010",
        'J' to "001001001101010", 'Q' to "010101101110011", '/' to "001001010100100",
        ':' to "000010000010000", '+' to "000010111010000", '%' to "101001010100101",
        ',' to "000000000010100", '\'' to "010010000000000", '&' to "010101010101011",
        '.' to "000000000000010", '-' to "000000111000000", ' ' to "000000000000000",
    )

    fun width(text: String): Int = text.length * 4 - 1

    fun draw(px: Px, text: String, x: Int, y: Int, c: Int, a: Float = 1f, scale: Int = 1) {
        var cx = x
        for (ch in text.uppercase()) {
            val g = glyphs[ch] ?: glyphs[' ']!!
            for (i in 0 until 15) if (g[i] == '1') for (sy in 0 until scale) for (sx in 0 until scale) px.blend(cx + i % 3 * scale + sx, y + i / 3 * scale + sy, c, a)
            cx += 4 * scale
        }
    }
}
