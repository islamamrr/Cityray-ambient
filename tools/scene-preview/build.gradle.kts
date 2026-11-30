// Renders the ambient app's Road trip scene on a desktop JVM, to tune it without a car.
//   cd tools/scene-preview && gradle run --args="out"
// Writes full-screen PNGs, a contact sheet and GIF frames to tools/scene-preview/out.
plugins {
    kotlin("jvm") version "2.0.21"
    application
}
repositories { mavenCentral() }
sourceSets {
    main { kotlin.srcDirs("src", "../../app/src/main/java/dev/carapps/ambient/scene") }
}
application { mainClass.set("PreviewKt") }
