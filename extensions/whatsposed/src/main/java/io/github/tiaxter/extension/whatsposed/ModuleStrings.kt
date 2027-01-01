package io.github.tiaxter.extension.whatsposed

import android.content.Context
import android.content.res.Resources
import android.util.Log

/** The context of a preference, which R8 left without a method to get it. */
internal fun contextOf(preference: Any): Context =
    generateSequence<Class<*>>(preference.javaClass) { it.superclass }
        .flatMap { it.declaredFields.asSequence() }
        .first { it.type == Context::class.java }
        .apply { isAccessible = true }
        .get(preference) as Context

/**
 * A string that a patch added. Its id is only known once the APK is written, so it is looked up by name
 * in the package of [knownStringId]: in WhatsApp, the resources of the module are not those of the app.
 */
internal fun Context.string(knownStringId: Int, name: String, vararg arguments: Any): String? =
    try {
        val id = resources.getIdentifier(name, "string", resources.getResourcePackageName(knownStringId))
        if (id == 0) null else resources.getString(id, *arguments)
    } catch (e: Resources.NotFoundException) {
        Log.w("ModuleStrings", "String $name not found", e)
        null
    }
