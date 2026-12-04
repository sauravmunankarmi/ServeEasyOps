package com.android.serveeasyops.data.local

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import com.android.serveeasyops.domain.model.SessionRole
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.FileNotFoundException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.inject.Inject
import org.json.JSONObject

class StoredSession(
    val token: String,
    val expiresAtMillis: Long,
    val role: SessionRole,
    val accountScope: String? = null,
    val userId: String? = null,
) {
    internal val bookingAccess: String
        get() = if (role == SessionRole.ADMIN) "*" else userId ?: ""

    internal fun canReadBooking(assignedStaffId: String?): Boolean =
        role == SessionRole.ADMIN || (userId != null && userId == assignedStaffId)

    internal fun bookingQueryKey(key: String) = "account|${role.name}|${requireNotNull(accountScope)}|$key"
}

interface SessionStorage {
    fun read(): StoredSession?
    fun write(session: StoredSession)
    fun clear()
}

class KeystoreSessionStorage @Inject constructor(
    @ApplicationContext context: Context,
) : SessionStorage {
    private val file = AtomicFile(File(context.noBackupFilesDir, "session.bin"))

    override fun read(): StoredSession? {
        val bytes = try {
            file.readFully()
        } catch (_: FileNotFoundException) {
            return null
        }
        require(bytes.size > IV_BYTES)
        val key = existingKey() ?: error("Session key missing")
        val cipher = Cipher.getInstance(TRANSFORMATION).apply {
            init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, bytes, 0, IV_BYTES))
        }
        val json = JSONObject(cipher.doFinal(bytes, IV_BYTES, bytes.size - IV_BYTES).decodeToString())
        if (!json.has("accountScope") || !json.has("userId")) {
            clear()
            return null
        }
        return StoredSession(
            json.getString("token"),
            json.getLong("expiresAtMillis"),
            SessionRole.valueOf(json.getString("role")),
            json.getString("accountScope"),
            json.getString("userId"),
        )
    }

    override fun write(session: StoredSession) {
        val json = JSONObject()
            .put("token", session.token)
            .put("expiresAtMillis", session.expiresAtMillis)
            .put("role", session.role.name)
            .put("accountScope", session.accountScope)
            .put("userId", session.userId)
        val cipher = Cipher.getInstance(TRANSFORMATION).apply {
            init(Cipher.ENCRYPT_MODE, existingKey() ?: createKey())
        }
        check(cipher.iv.size == IV_BYTES)
        val encrypted = cipher.iv + cipher.doFinal(json.toString().encodeToByteArray())
        val stream = file.startWrite()
        try {
            stream.write(encrypted)
            stream.fd.sync()
            file.finishWrite(stream)
        } catch (exception: Exception) {
            file.failWrite(stream)
            throw exception
        }
    }

    override fun clear() = file.delete()

    private fun existingKey(): SecretKey? = KeyStore.getInstance("AndroidKeyStore").run {
        load(null)
        getKey(KEY_ALIAS, null) as? SecretKey
    }

    private fun createKey(): SecretKey = KeyGenerator.getInstance(
        KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore",
    ).run {
        init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            ).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        generateKey()
    }

    private companion object {
        const val KEY_ALIAS = "serveeasy_session_v1"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_BYTES = 12
    }
}
