package com.anipresence.data.net

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject

/** Small null-safe accessors over Gson's tree model. */

fun JsonObject.stringOrNull(name: String): String? =
    get(name)?.takeIf { it.isJsonPrimitive }?.asString?.takeIf { it.isNotBlank() }

fun JsonObject.intOrNull(name: String): Int? =
    get(name)?.takeIf { it.isJsonPrimitive }?.asInt

fun JsonObject.longOrNull(name: String): Long? =
    get(name)?.takeIf { it.isJsonPrimitive }?.asLong

fun JsonObject.booleanOrNull(name: String): Boolean? =
    get(name)?.takeIf { it.isJsonPrimitive }?.asBoolean

fun JsonObject.objOrNull(name: String): JsonObject? =
    get(name)?.takeIf { it.isJsonObject }?.asJsonObject

fun JsonObject.arrayOrNull(name: String): JsonArray? =
    get(name)?.takeIf { it.isJsonArray }?.asJsonArray

fun JsonElement.stringOrNull(): String? =
    takeIf { it.isJsonPrimitive }?.asString?.takeIf { it.isNotBlank() }
