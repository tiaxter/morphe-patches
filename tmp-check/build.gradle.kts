plugins { kotlin("jvm") version "2.2.20" }
repositories { mavenCentral(); google() }
kotlin { jvmToolchain(21) }
// The classes that are tried need only these files and the Android classes
val src = "../extensions/whatsposed/src/main/java/io/github/tiaxter/extension/whatsposed"
sourceSets["main"].kotlin.setSrcDirs(listOf("../extensions/whatsposed/src/main/java", "stub"))
dependencies {
    val android = "org.robolectric:android-all:14-robolectric-10818077"
    compileOnly(android); testImplementation(android)
    testImplementation("org.robolectric:robolectric:4.14.1") { exclude(group = "androidx.test"); exclude(group = "androidx.test.espresso") }
    testImplementation(files(fileTree("aar") { include("*.jar") }))
    testImplementation("junit:junit:4.13.2")
}
tasks.test { testLogging { showStandardStreams = true; exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL } }
