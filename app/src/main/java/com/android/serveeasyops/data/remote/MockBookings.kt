package com.android.serveeasyops.data.remote

import android.content.res.AssetManager
import android.content.SharedPreferences
import java.time.Clock
import com.android.serveeasyops.domain.model.BookingStatus
import com.google.gson.JsonArray
import com.google.gson.JsonNull
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.time.Instant
import okhttp3.HttpUrl

internal class MockBookings(
    private val assets: AssetManager,
    private val pitch: Boolean,
    private val changes: SharedPreferences,
    private val clock: Clock,
) {
    private val pageSize = if (pitch) 2 else 3

    private val ordered by lazy {
        val first = if (pitch) emptyList() else assets.open("booking-001.json").bufferedReader().use {
            listOf(JsonParser.parseReader(it).asJsonObject)
        }
        val filename = if (pitch) "bookings-pitch.json" else "bookings-extra.json"
        val extra = assets.open(filename).bufferedReader().use {
            JsonParser.parseReader(it).asJsonArray.map { item -> item.asJsonObject }
        }
        val live = if (changes.contains("pitch-sana")) readLiveSeed() else null
        (first + extra + listOfNotNull(live))
            .map { seed ->
                val id = seed["id"].asString
                val saved = changes.getString(id, null)?.let { JsonParser.parseString(it).asJsonObject }
                val json = saved ?: seed.apply { addProperty("revision", 1L) }
                if (seed.has("assigned_staff_id")) json.add("assigned_staff_id", seed["assigned_staff_id"])
                BookingFixture(json, Instant.parse(json["slot"].asString), id)
            }
            .sortedWith(compareBy({ it.slot }, { it.id }))
            .toMutableList()
    }

    @Synchronized
    fun detail(id: String): JsonObject? = ordered.firstOrNull { it.id == id }?.json?.deepCopy()

    @Synchronized
    fun createSana(): JsonObject? {
        detail("pitch-sana")?.let { return it.takeIf { row -> row["revision"].asLong == 1L } }
        val json = readLiveSeed()
        val id = json["id"].asString
        if (!changes.edit().putString(id, json.toString()).commit()) return null
        ordered.add(BookingFixture(json, Instant.parse(json["slot"].asString), id))
        ordered.sortWith(compareBy({ it.slot }, { it.id }))
        return json.deepCopy()
    }

    private fun readLiveSeed() = assets.open("booking-live-sana.json").bufferedReader().use {
        JsonParser.parseReader(it).asJsonObject
    }

    @Synchronized
    fun changeFromServer(id: String, target: BookingStatus): JsonObject? {
        val revision = detail(id)?.get("revision")?.asLong ?: return null
        return changeStatus(id, target, revision, external = true).second
    }

    @Synchronized
    fun cancelAsCustomer(id: String): Boolean {
        return changeFromServer(id, BookingStatus.CANCELLED) != null
    }

    @Synchronized
    fun changeStatus(
        id: String,
        target: BookingStatus,
        expectedRevision: Long,
        account: String? = null,
        mutationId: String? = null,
        external: Boolean = false,
    ): Pair<Int, JsonObject?> {
        val replayKey = if (account != null && mutationId != null) "mutation:$account:$mutationId" else null
        val saved = replayKey?.let { changes.getString(it, null) }
        if (saved != null) {
            val replay = JsonParser.parseString(saved).asJsonObject
            return if (replay["id"].asString == id && replay["status"].asString == target.toWireValue() &&
                replay["revision"].asLong - 1 == expectedRevision
            ) 200 to replay else 409 to null
        }

        val record = ordered.firstOrNull { it.id == id } ?: return 404 to null
        val revision = record.json["revision"].asLong
        val current = BookingStatus.fromWireValue(record.json["status"].asString)
        val canCancelRemotely = external && current == BookingStatus.IN_PROGRESS && target == BookingStatus.CANCELLED
        if (revision != expectedRevision || (!canCancelRemotely && !current.canTransitionTo(target))) return 409 to null

        val updated = record.json.deepCopy().apply {
            addProperty("status", target.toWireValue())
            addProperty("revision", revision + 1)
            getAsJsonArray("history").add(JsonObject().apply {
                addProperty("id", "status-${revision + 1}")
                addProperty("status", target.toWireValue())
                addProperty("timestamp", clock.instant().toString())
            })
        }
        val json = updated.toString()
        val edit = changes.edit().putString(id, json)
        if (replayKey != null) edit.putString(replayKey, json)
        if (!edit.commit()) return 500 to null
        record.json = updated
        return 200 to updated.deepCopy()
    }

    @Synchronized
    fun page(url: HttpUrl, canRead: (JsonObject) -> Boolean): JsonObject? {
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
            canRead(item.json) && (status == null || item.json["status"].asString == status) &&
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

    private data class BookingFixture(var json: JsonObject, val slot: Instant, val id: String)

}
