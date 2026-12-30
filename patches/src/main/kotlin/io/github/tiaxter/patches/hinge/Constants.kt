package io.github.tiaxter.patches.hinge

import app.morphe.patcher.patch.ApkFileType
import app.morphe.patcher.patch.AppTarget
import app.morphe.patcher.patch.Compatibility

internal val COMPATIBILITY_HINGE = Compatibility(
    name = "Hinge",
    packageName = "co.hinge.app",
    // Hinge does not start without its splits
    apkFileType = ApkFileType.APKM,
    appIconColor = 0x000000,
    targets = listOf(AppTarget(version = "10.16.0", minSdk = 32)),
)
