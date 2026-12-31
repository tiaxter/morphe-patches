package io.github.tiaxter.extension.whatsposed.unread

import android.content.Context
import android.util.Log
import android.view.Menu
import android.view.View
import android.view.ViewGroup
import java.lang.ref.Reference
import java.lang.reflect.Field
import java.lang.reflect.Modifier
import java.util.IdentityHashMap

/**
 * Finds the chats that are selected in the list of WhatsApp. The names of its classes change with every version, so
 * this follows the objects from the menu of the selection to the list, whose class keeps its name.
 */
internal object ChatSelection {
    private const val TAG = "UnreadSummary"

    /** The list of the chats. That of the archived ones extends it. */
    private const val LIST = "com.whatsapp.conversationslist.ConversationsFragment"

    private const val MAX_DEPTH = 8
    private const val MAX_OBJECTS = 4000

    private class Node(val value: Any, val depth: Int, val parent: Node?, val field: Field?)

    private val fields = HashMap<Class<*>, List<Field>>()
    private var isReported = false

    /** The menu in the [bar] that WhatsApp shows during a selection. */
    fun menuOf(bar: View): Menu? {
        val views = ArrayDeque<View>().apply { add(bar) }
        while (views.isNotEmpty()) {
            val view = views.removeFirst()
            if (view.javaClass.name.endsWith("ActionMenuView")) {
                fieldsOf(view.javaClass).firstNotNullOfOrNull { read(it, view) as? Menu }?.let { return it }
            }
            if (view is ViewGroup) for (i in 0 until view.childCount) views += view.getChildAt(i)
        }
        return null
    }

    /**
     * The identifier of the only selected chat, or null if it was not found. Other sets on the way are not accepted,
     * because WhatsApp has more of them, such as the pinned chats, and the summary would be of the wrong chat.
     */
    fun find(menu: Menu): String? {
        val seen = IdentityHashMap<Any, Unit>()
        val nodes = ArrayDeque<Node>().apply { add(Node(menu, 0, null, null)) }
        seen[menu] = Unit
        var lists = 0
        while (nodes.isNotEmpty()) {
            val node = nodes.removeFirst()
            if (isList(node.value)) {
                lists++
                selectedIn(node.value)?.let {
                    report(node)
                    return it
                }
                continue
            }
            if (node.depth >= MAX_DEPTH) continue
            for (field in fieldsOf(node.value.javaClass)) {
                val value = read(field, node.value)?.let { if (it is Reference<*>) it.get() else it } ?: continue
                if (seen.size >= MAX_OBJECTS || !isFollowed(value)) continue
                if (seen.put(value, Unit) == null) nodes += Node(value, node.depth + 1, node, field)
            }
        }
        Log.w(TAG, "Selection not found in $lists lists and ${seen.size} objects from ${menu.javaClass.name}")
        return null
    }

    private fun isList(value: Any) =
        generateSequence<Class<*>>(value.javaClass) { it.superclass }.any { it.name == LIST }

    /** The list keeps the selected chats in their order, in its only field of this type. */
    private fun selectedIn(list: Any): String? =
        fieldsOf(list.javaClass)
            .filter { it.type == LinkedHashSet::class.java }
            .mapNotNull { field -> (read(field, list) as? Set<*>)?.let(::chatsIn)?.singleOrNull() }
            .distinct()
            .singleOrNull()

    /** The identifiers in [set], or nothing if it has anything else. */
    private fun chatsIn(set: Set<*>): List<String> {
        val chats = set.toList().map { it?.let(::rawJid) }
        return if (null in chats) emptyList() else chats.filterNotNull()
    }

    /** WhatsApp does not obfuscate this method, and WhatsPosed uses it too. */
    private fun rawJid(value: Any): String? {
        if (isFramework(value.javaClass)) return null
        return try {
            (value.javaClass.getMethod("getRawString").invoke(value) as? String)?.takeIf { '@' in it }
        } catch (_: ReflectiveOperationException) {
            null
        }
    }

    private fun isFollowed(value: Any) =
        !isFramework(value.javaClass) && !value.javaClass.isArray && !value.javaClass.isEnum &&
            value !is View && value !is Context && value !is Thread && value !is Collection<*> && value !is Map<*, *>

    private fun isFramework(type: Class<*>) =
        type.classLoader == null || type.classLoader === Context::class.java.classLoader

    private fun fieldsOf(type: Class<*>): List<Field> = fields.getOrPut(type) {
        generateSequence<Class<*>>(type) { it.superclass }
            .takeWhile { !isFramework(it) }
            .flatMap { it.declaredFields.asSequence() }
            .filter { !Modifier.isStatic(it.modifiers) && !it.type.isPrimitive && it.type != String::class.java }
            .filter { field -> runCatching { field.isAccessible = true }.isSuccess }
            .toList()
    }

    private fun read(field: Field, owner: Any): Any? = runCatching { field.get(owner) }.getOrNull()

    /** For the log, to support other versions of WhatsApp. It has no names of chats. */
    private fun report(list: Node) {
        if (isReported) return
        isReported = true
        val path = generateSequence(list) { it.parent }.toList().reversed()
            .joinToString(" > ") { "${it.field?.name ?: "menu"}:${it.value.javaClass.name}" }
        Log.i(TAG, "Selection found: $path")
    }
}
