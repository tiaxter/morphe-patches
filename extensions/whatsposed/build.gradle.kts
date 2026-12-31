extension {
    name = "extensions/whatsposed.mpe"
}

android {
    namespace = "io.github.tiaxter.extension.whatsposed"

    defaultConfig {
        // LiteRT-LM needs at least 24
        minSdk = 26
    }
}

dependencies {
    // Its native libraries are in the patches, see native/fetch-litert.sh
    implementation(libs.litertlm)
}
