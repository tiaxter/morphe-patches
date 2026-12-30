package io.github.tiaxter.patches.hinge

import app.morphe.patcher.patch.patch

@Suppress("unused")
val downloadPhotosPatch = patch(
    name = "Download photos",
    description = "Adds a button next to the profiles in Discover, and to those of \"Profile history\", to download " +
        "their photos to the gallery. Hinge may detect a modified app and limit the account.",
    default = true
) {
    compatibleWith(COMPATIBILITY_HINGE)

    dependsOn(hingeBridgePatch)

    execute {
        enable("isDownloadEnabled")

        bridgeIcon("composeDownloadIcon", "ic_arrow_down")
        addProfileButton(
            "composeDownloadButton", action = "getPhotosAction", label = "getDownloadLabel", icon = "getDownloadIcon"
        )
    }
}
