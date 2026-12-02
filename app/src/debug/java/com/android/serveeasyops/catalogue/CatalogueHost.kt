package com.android.serveeasyops.catalogue

import android.app.Activity
import android.content.Context
import android.util.Log
import com.android.serveeasyops.data.local.SessionManager
import com.android.serveeasyops.data.local.StoredSession
import com.android.serveeasyops.data.repository.BookingRepository
import com.android.serveeasyops.data.remote.ApiService
import dagger.hilt.android.qualifiers.ApplicationContext
import io.flutter.embedding.android.FlutterActivity
import io.flutter.FlutterInjector
import io.flutter.embedding.engine.FlutterEngine
import io.flutter.embedding.engine.FlutterEngineCache
import io.flutter.embedding.engine.dart.DartExecutor
import java.time.Clock
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class CatalogueHost @Inject constructor(
    @ApplicationContext private val context: Context,
    private val sessions: SessionManager,
    private val bookings: BookingRepository,
    private val clock: Clock,
    private val api: ApiService,
) {
    val enabled = true
    private var current: Entry? = null
    private var generation = 0

    suspend fun followSession() {
        sessions.activeSession.collect { session ->
            current?.takeIf { it.session !== session }?.let(::retire)
        }
    }

    fun open(activity: Activity) {
        val session = sessions.activeSession.value?.takeIf {
            it.expiresAtMillis > System.currentTimeMillis()
        } ?: return
        current?.takeIf { it.session !== session }?.let(::retire)
        val entry = current ?: create(session)
        if (entry.launching || entry.activity != null) return
        entry.launching = true
        activity.startActivity(
            FlutterActivity.CachedEngineIntentBuilder(CatalogueActivity::class.java, CACHE_ID)
                .destroyEngineWithActivity(false)
                .build(activity)
                .putExtra(GENERATION, entry.launchId),
        )
    }

    private fun create(session: StoredSession): Entry {
        val engine = FlutterEngine(context)
        val entry = Entry(++generation, session, engine, CatalogueChannels(context, sessions, session, bookings, clock, api, engine))
        FlutterEngineCache.getInstance().put(CACHE_ID, engine)
        current = entry
        val bundle = FlutterInjector.instance().flutterLoader().findAppBundlePath()
        engine.dartExecutor.executeDartEntrypoint(DartExecutor.DartEntrypoint(bundle, "catalogueEmbeddedMain"))
        Log.d(TAG, "engine created #${entry.number}")
        return entry
    }

    internal fun attach(activity: CatalogueActivity): Entry? {
        val entry = current ?: return null
        if (activity.intent.getStringExtra(GENERATION) != entry.launchId ||
            sessions.activeSession.value !== entry.session ||
            entry.session.expiresAtMillis <= System.currentTimeMillis()
        ) return null
        entry.launching = false
        entry.activity = activity
        Log.d(TAG, "attached engine #${entry.number}")
        return entry
    }

    internal fun detach(entry: Entry, activity: CatalogueActivity) {
        if (entry.activity !== activity) return
        entry.activity = null
        if (entry !== current) destroy(entry)
    }

    private fun retire(entry: Entry) {
        current = null
        FlutterEngineCache.getInstance().remove(CACHE_ID)
        entry.channels.dispose()
        val activity = entry.activity
        if (activity == null) destroy(entry) else activity.finish()
    }

    private fun destroy(entry: Entry) {
        entry.engine.destroy()
        Log.d(TAG, "engine destroyed #${entry.number}")
    }

    internal class Entry(
        val number: Int,
        val session: StoredSession,
        val engine: FlutterEngine,
        val channels: CatalogueChannels,
        val launchId: String = UUID.randomUUID().toString(),
        var activity: CatalogueActivity? = null,
        var launching: Boolean = false,
    )

    private companion object {
        const val CACHE_ID = "service-catalogue"
        const val GENERATION = "catalogue.engine.generation"
        const val TAG = "CatalogueHost"
    }
}
