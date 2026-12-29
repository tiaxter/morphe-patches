package io.github.tiaxter.patches.whatsposed

import app.morphe.patcher.patch.ApkFileType
import app.morphe.patcher.patch.AppTarget
import app.morphe.patcher.patch.Compatibility

private val TARGETS = listOf(
    // The version name ends with the commit of each build, such as "0.8.6 (768DC9B1)", so no exact version is
    // declared. The patch stops with an error if a new version changed the code it depends on.
    AppTarget(version = null, description = "Tested with 0.8.6"),
)

internal val COMPATIBILITY_WHATSPOSED = Compatibility(
    name = "WhatsPosed",
    packageName = "io.github.cq61tech.whatsposed",
    apkFileType = ApkFileType.APK,
    appIconColor = 0x25D366,
    targets = TARGETS,
)

internal val COMPATIBILITY_WHATSPOSED_BUSINESS = Compatibility(
    name = "WhatsPosed Business",
    packageName = "io.github.cq61tech.whatsposed.w4b",
    apkFileType = ApkFileType.APK,
    appIconColor = 0x25D366,
    targets = TARGETS,
)
