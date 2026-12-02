package com.android.serveeasyops.data.local

internal class MemorySessionStorage : SessionStorage {
    private var session: StoredSession? = null
    override fun read() = session
    override fun write(session: StoredSession) {
        this.session = session
    }
    override fun clear() {
        session = null
    }
}
