package com.android.serveeasyops.data.remote

import android.content.res.AssetManager
import com.android.serveeasyops.domain.model.BookingStatus
import com.google.gson.JsonArray
import com.google.gson.JsonNull
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.time.Instant
import okhttp3.HttpUrl

internal class MockBookings(private val assets: AssetManager, private val pitch: Boolean) {
    private val pageSize = if (pitch) 2 else 3

    private val ordered by lazy {
        val first = if (pitch) emptyList() else assets.open("booking-001.json").bufferedReader().use {
            listOf(JsonParser.parseReader(it).asJsonObject)
        }
        val filename = if (pitch) "bookings-pitch.json" else "bookings-extra.json"
        val extra = assets.open(filename).bufferedReader().use {
            JsonParser.parseReader(it).asJsonArray.map { item -> item.asJsonObject }
        }
        (first + extra)
            .map { BookingFixture(it, Instant.parse(it["slot"].asString), it["id"].asString) }
            .sortedWith(compareBy({ it.slot }, { it.id }))
    }

    fun detail(id: String): JsonObject? = ordered.firstOrNull { it.id == id }?.json

    fun page(url: HttpUrl): JsonObject? {
        val pageText = url.queryParameter("page")
        val page = if (pageText == null) 1 else pageText.toIntOrNull() ?: return null
        if (page < 1) return null
        val status = url.queryParameter("status")?.takeIf(String::isNotBlank)
        if (status != null && BookingStatus.entries.none { it.toWireValue() == status }) return null
        val from = url.queryParameter("from")?.takeIf(String::isNotBlank)
        val to = url.queryParameter("to")?.takeIf(String::isNotBlank)
        val start: Instant?
        val end: Instant?
        try {
            start = from?.let(Instant::parse)
            end = to?.let(Instant::parse)
        } catch (_: java.time.format.DateTimeParseException) {
            return null
        }
        if (start != null && end != null && start > end) return null

        val query = url.queryParameter("q").orEmpty().trim().lowercase()
        val matches = ordered.filter { item ->
            (status == null || item.json["status"].asString == status) &&
                (start == null || item.slot >= start) &&
                (end == null || item.slot < end) &&
                item.json["customer"].asString.lowercase().contains(query)
        }
        val offset = (page - 1L) * pageSize
        val rows = if (offset < matches.size) matches.drop(offset.toInt()).take(pageSize) else emptyList()
        val items = JsonArray()
        rows.forEach { item -> items.add(item.json.deepCopy().apply { remove("history") }) }
        return JsonObject().apply {
            add("items", items)
            if (offset + rows.size < matches.size) addProperty("next_page", page + 1)
            else add("next_page", JsonNull.INSTANCE)
        }
    }

    private data class BookingFixture(val json: JsonObject, val slot: Instant, val id: String)

}
