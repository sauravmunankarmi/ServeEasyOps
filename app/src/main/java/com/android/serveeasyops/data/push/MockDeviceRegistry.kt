package com.android.serveeasyops.data.push

import android.content.Context
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.security.MessageDigest

internal class MockDeviceRegistry(context: Context) {
    private val storage = context.getSharedPreferences("mock_booking_devices", Context.MODE_PRIVATE)

    fun register(installation: String, userId: String, token: String) = synchronized(storage) {
        val digest = MessageDigest.getInstance("SHA-256").digest(token.toByteArray())
            .joinToString("") { "%02x".format(it) }
        val edit = storage.edit()
        // One token has one recipient even if the test sender reuses it with a different installation ID.
        storage.all.forEach { (id, value) ->
            if (id != installation && decode(value)?.get("digest")?.asString == digest) edit.remove(id)
        }
        val record = JsonObject().apply {
            addProperty("owner", userId)
            addProperty("digest", digest)
        }
        edit.putString(installation, record.toString()).commit()
    }

    fun remove(installation: String, owner: String): Boolean = synchronized(storage) {
        if (ownerOf(installation) == owner) storage.edit().remove(installation).commit() else true
    }

    fun retainOwner(installation: String, owner: String?) = synchronized(storage) {
        if (ownerOf(installation) != owner) storage.edit().remove(installation).commit()
    }

    fun summary(installation: String): String = synchronized(storage) {
        val record = decode(storage.all[installation])
        if (record == null) "registered=0"
        else "registered=1 owner=${record["owner"].asString} fingerprint=${record["digest"].asString.take(12)}"
    }

    private fun ownerOf(installation: String) = decode(storage.all[installation])?.get("owner")?.asString

    private fun decode(value: Any?) = (value as? String)?.let { JsonParser.parseString(it).asJsonObject }
}
