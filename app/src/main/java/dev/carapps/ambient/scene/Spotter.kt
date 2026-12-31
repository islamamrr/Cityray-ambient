package dev.carapps.ambient.scene

/** Everything rare enough to be worth ticking off, and a hint for what hasn't been seen yet. */
object Spotter {
    class Sighting(val key: String, val title: String, val hint: String)
    class Page(val title: String, val items: List<Sighting>)

    private fun s(key: String, title: String, hint: String) = Sighting(key, title, hint)

    val pages = listOf(
        Page("On the road", listOf(
            s("fennec", "Fennec fox", "White sand, or a quiet fire"), s("ship", "Container ship", "Where two seas meet"), s("breadbike", "The bread bike", "Cairo, someone in a hurry"), s("fulcart", "The ful cart", "Cairo, at breakfast"),
            s("twin", "Your twin", "Another white Cityray"), s("hello", "Hello back", "Tap someone by the road"), s("roadcat", "A word from a cat", "Tap a cat by the road"), s("duck", "The giant duck", "On the Nile by day"), s("croc", "Crocodile", "On the Nile by day"), s("cowbeam", "A cow goes up", "By the Nile or the hills at night"),
            s("dino", "Dinosaur", "Behind green hills"), s("ibex", "Ibex", "High up in Sinai"), s("mummy", "Mummy", "Near the pyramids"), s("sandboard", "Sandboarders", "On the dunes"),
            s("seadolphin", "Dolphins offshore", "Along the coast"), s("pyramidbeam", "The pyramid beam", "Desert, at night"), s("lightshow", "Sound and light", "Giza after dark"), s("alexfireworks", "Fireworks in Alexandria", "The coast after dark"),
        )),
        Page("In the sky", listOf(
            s("shootingstar", "Shooting stars", "Look up at night"), s("rainbow", "Rainbow", "Sun straight after rain"), s("planet", "A planet by name", "Tap a steady bright star"), s("constellation", "A constellation", "Tap a pattern of stars"),
            s("alien", "Small alien", "It waves"), s("astronaut", "Astronaut", "Drifting by at night"), s("moonwink", "The moon winked", "Any clear night"), s("drawnstars", "Joined-up stars", "Any clear night"), s("whalecloud", "A whale of a cloud", "By day"),
            s("santa", "Santa", "December nights"), s("sunglasses", "Cool sun", "Tap the sun"), s("abducted", "Abducted!", "Keep tapping the car"),
        )),
        Page("On the roof", listOf(
            s("pigeons", "The pigeons fly", "Before sunset, or tap the loft"), s("roofcat", "The roof cat", "Tap it"), s("tea", "Tea is served", "Tap the glass"), s("adhan", "Call to prayer", "From the roof, five times a day"),
        )),
        Page("In Khan el-Khalili", listOf(
            s("lamps", "Every colour at once", "Tap the lantern shop"), s("spices", "A cloud of cumin", "Tap the spices"), s("copper", "The coppersmith", "Tap his shop"), s("tarboosh", "The tarboosh maker", "Tap his shop"),
            s("khangate", "The old gate", "Tap the arch"), s("khancat", "The street's owner", "Tap the black cat"), s("mint", "Tea with mint", "Tap a coffee table"),
        )),
        Page("On the train", listOf(
            s("whistle", "Toot toot", "Tap the engine"), s("dovecote", "Pigeon towers", "Tap one by day"), s("waterwheel", "The water wheel", "On the canal, tap it"), s("buffalo", "Buffalo in the canal", "Tap them"),
            s("wavers", "Somebody waves", "Tap the children on the bank"), s("race", "Racing the train", "Tap what's on the dirt road"), s("station", "All aboard", "Stop at a town"),
        )),
        Page("On the Nile", listOf(
            s("captain", "The captain", "Tap the wheelhouse"), s("goat", "The ferry's goat", "Tap it"), s("felucca", "A greeting", "Tap a felucca"), s("egrets", "Egrets", "Tap their island"),
            s("kingfisher", "Kingfisher", "Watch it dive, by day"), s("fisherman", "Fishermen", "They beat the water"), s("philae", "Temple by lamplight", "On the bank, at night"),
        )),
        Page("Over Luxor", listOf(
            s("burner", "Up you go", "Tap your balloon"), s("balloons", "Hello up there", "Tap another balloon"), s("colossi", "The Colossi of Memnon", "Among the fields"), s("canetrain", "The sugar cane train", "Little, slow, smoky"),
            s("storkflight", "Storks alongside", "By day, mostly in spring and autumn"), s("hoopoe", "A stowaway hoopoe", "On the edge of the basket, some days"),
        )),
        Page("In Alexandria", listOf(
            s("bigwave", "Over the wall", "Tap the sea"), s("qaitbay", "Qaitbay", "Tap the fort"), s("tram", "The blue tram", "Wait for it"), s("alextaxi", "Black and yellow", "Tap a taxi"),
            s("corn", "Hot corn", "Tap the man with the fan"), s("corniche", "The anglers' cat", "Tap it"), s("catch", "Something on the line", "Watch the angler in red"),
        )),
        Page("At the camp", listOf(
            s("campfire", "A roaring fire", "Tap the fire"), s("friends", "Good company", "Tap your friends"), s("oud", "The oud", "Play some music"), s("scarab", "Scarab", "By day, in the sand"),
        )),
        Page("In the Red Sea", listOf(
            s("clownfish", "Clownfish", "Lives in an anemone"), s("turtle", "Turtle", "Takes its time"), s("whaleshark", "Whale shark", "Big, slow, spotted"), s("manta", "Manta ray", "Flies underwater"), s("dolphins", "Dolphins", "Three at a time"), s("dugong", "Dugong", "Marsa Alam's cow"),
            s("octopus", "Octopus", "On the sand"), s("ray", "Blue-spotted ray", "On the sand"), s("eels", "Garden eels", "They hide as you pass"), s("jellyfish", "Glowing jellyfish", "At night"), s("treasure", "Treasure", "A chest that breathes"), s("wreck", "The wreck", "With a motorbike aboard"),
        )),
        Page("On the moon", listOf(
            s("home", "Home", "Tap the earth"), s("lander", "The lander", "Tap it"), s("moonflag", "The flag", "Somebody was here"), s("moonalien", "The neighbour", "In a crater"), s("moonkoshk", "The koshk", "Open late"), s("moonpyramid", "The small pyramid", "Nobody knows"),
            s("rocket", "Lift-off", "Behind the hills"), s("moonufo", "Visitors", "Lights in a row"), s("teapot", "The teapot", "Very rare"),
        )),
        Page("Special days", listOf(
            s("mesaharaty", "The mesaharaty", "Ramadan, before dawn"), s("cannon", "The iftar cannon", "Ramadan, at Maghrib"), s("newyear", "Midnight", "New Year"), s("jets", "The display team", "6 October"), s("meteors", "Meteor night", "12 August or 13 December"),
            s("eclipse", "Solar eclipse", "2 August 2027"), s("redmoon", "Red moon", "A lunar eclipse"), s("storks", "Storks", "On the map, spring and autumn"),
        )),
        Page("You and the car", listOf(
            s("quack", "Somebody on the dash", "Tap them in the driver's seat"), s("carwash", "Car wash", "Rub the dust off"), s("paperboy", "The paper boy", "On the road of news, after an update"), s("lap", "Round Egypt", "Finish the grand tour"), s("hop10", "Bump hopper", "Clear 10 in the game"), s("overtake15", "Fast lane", "Overtake 15 in the game"), s("hop50", "Suspension saver", "Clear 50 in the game"),
        )),
    )

    val all = pages.flatMap { it.items }

    /** The ones anybody can find on any day, given a little looking around. */
    private val easy = listOf(
        listOf("roofcat", "tea", "pigeons"), listOf("captain", "goat", "felucca", "egrets"), listOf("burner", "balloons", "canetrain"), listOf("bigwave", "qaitbay", "tram", "alextaxi", "corn", "corniche"),
        listOf("home", "lander", "moonflag"), listOf("clownfish", "octopus", "eels"), listOf("campfire", "friends"), listOf("lamps", "spices", "copper", "tarboosh", "khangate", "khancat", "mint"), listOf("whistle", "waterwheel", "buffalo", "race", "station"), listOf("quack", "abducted"),
    )

    /** Three things to find on [day] (days since 1970), each in a different world. */
    fun daily(day: Long): List<Sighting> {
        val d = (day % 100_000).toInt()
        return easy.indices.sortedBy { Px.rnd(d * 10 + it, 1800) }.take(3).map { g -> of(easy[g][(Px.rnd(d * 10 + g, 1801) * easy[g].size).toInt()])!! }
    }
    private val byKey = all.associateBy { it.key }
    fun of(key: String): Sighting? = byKey[key]
}
