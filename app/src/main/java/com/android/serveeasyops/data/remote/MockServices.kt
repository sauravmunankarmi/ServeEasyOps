package com.android.serveeasyops.data.remote

import android.content.SharedPreferences
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser

internal class MockServices(private val storage: SharedPreferences) {
    @Synchronized
    fun page(page: Int, query: String): JsonObject {
        val matches = rows().filter { it["name"].asString.contains(query.trim(), ignoreCase = true) }
        val offset = (page.toLong() - 1) * PAGE_SIZE
        val items = JsonArray()
        if (offset < matches.size) matches.drop(offset.toInt()).take(PAGE_SIZE).forEach(items::add)
        return JsonObject().apply {
            add("items", items)
            if (offset + items.size() < matches.size) addProperty("next_page", page + 1)
            else add("next_page", com.google.gson.JsonNull.INSTANCE)
        }
    }

    @Synchronized
    fun save(id: String?, body: JsonObject): Pair<Int, JsonObject?> {
        val name = body.text("name")?.trim()?.takeIf(String::isNotEmpty) ?: return 400 to null
        val description = body.text("description")?.trim()?.takeIf(String::isNotEmpty) ?: return 400 to null
        val minutes = body.whole("minutes")?.takeIf { it > 0 } ?: return 400 to null
        val price = body.whole("price_paisa")?.takeIf { it >= 0 } ?: return 400 to null
        val rows = rows()
        val index = if (id == null) rows.size else rows.indexOfFirst { it["id"].asString == id }
        if (index < 0) return 404 to null
        val updated = service(id ?: java.util.UUID.randomUUID().toString(), name, description, minutes, price)
        if (id == null) rows.add(updated) else {
            updated.add("active", rows[index]["active"])
            rows[index] = updated
        }
        return persist(rows, updated, if (id == null) 201 else 200)
    }

    @Synchronized
    fun availability(id: String, body: JsonObject): Pair<Int, JsonObject?> {
        val active = body["active"]?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isBoolean }
            ?.asBoolean ?: return 400 to null
        val rows = rows()
        val service = rows.firstOrNull { it["id"].asString == id } ?: return 404 to null
        service.addProperty("active", active)
        return persist(rows, service, 200)
    }

    private fun persist(rows: List<JsonObject>, service: JsonObject, status: Int): Pair<Int, JsonObject?> {
        val json = JsonArray().apply { rows.forEach(::add) }
        return if (storage.edit().putString("rows", json.toString()).commit()) status to service else 500 to null
    }

    private fun rows(): MutableList<JsonObject> = storage.getString("rows", null)?.let {
        JsonParser.parseString(it).asJsonArray.map { row -> row.asJsonObject }.toMutableList()
    } ?: mutableListOf(
        service("kitchen", "Kitchen deep clean", "Deep clean kitchen surfaces, appliances and floors.", 60, 240000),
        service("bathroom", "Bathroom refresh", "Clean bathroom fixtures, mirrors and tiles.", 45, 150000),
        service("home", "Home cleaning", "Dust, vacuum and mop the main living areas.", 90, 320000),
        service("sofa", "Sofa cleaning", "Vacuum upholstery and clean surface stains.", 75, 280000),
    )

    private fun service(id: String, name: String, description: String, minutes: Long, price: Long) = JsonObject().apply {
        addProperty("id", id)
        addProperty("name", name)
        addProperty("description", description)
        addProperty("minutes", minutes)
        addProperty("price_paisa", price)
        addProperty("active", true)
    }

    private fun JsonObject.text(key: String) =
        get(key)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString

    private fun JsonObject.whole(key: String) =
        get(key)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.asString?.toLongOrNull()

    private companion object {
        const val PAGE_SIZE = 2
    }
}
