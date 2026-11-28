package com.buildxhue.smartguard.core.remote

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** Converts Firebase snapshot values (Map/List/Long/Double/Boolean/String) into kotlinx JSON. */
object JsonMapper {
    fun fromAny(v: Any?): JsonElement = when (v) {
        null -> JsonNull
        is JsonElement -> v
        is Map<*, *> -> JsonObject(v.entries.associate { (k, value) -> k.toString() to fromAny(value) })
        is List<*> -> JsonArray(v.map { fromAny(it) })
        is Boolean -> JsonPrimitive(v)
        is Number -> JsonPrimitive(v)
        is String -> JsonPrimitive(v)
        else -> JsonPrimitive(v.toString())
    }

    fun toAny(e: JsonElement): Any? = when (e) {
        is JsonNull -> null
        is JsonObject -> e.mapValues { toAny(it.value) }
        is JsonArray -> e.map { toAny(it) }
        is JsonPrimitive -> when {
            e.isString -> e.content
            e.content == "true" -> true
            e.content == "false" -> false
            else -> e.content.toLongOrNull() ?: e.content.toDoubleOrNull()
        }
    }
}
