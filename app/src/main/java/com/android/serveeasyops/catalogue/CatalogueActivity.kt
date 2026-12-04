package com.android.serveeasyops.catalogue

import android.content.Intent
import android.os.Bundle
import com.android.serveeasyops.MainActivity
import com.android.serveeasyops.ServeEasyOpsApplication
import io.flutter.embedding.android.FlutterActivity

class CatalogueActivity : FlutterActivity() {
    private val host get() = (application as ServeEasyOpsApplication).catalogueHost
    private var entry: CatalogueHost.Entry? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        entry = host.attach(this)
        // Android can restore this activity from Recents after the process and its cache are gone.
        // Use the embedding's uncached cleanup path, then let the native root restore its session.
        super.onCreate(if (entry == null) null else savedInstanceState)
        if (entry == null) {
            startActivity(Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
            finish()
        }
    }

    override fun getCachedEngineId(): String? = if (entry == null) null else super.getCachedEngineId()
    override fun shouldDestroyEngineWithHost(): Boolean = entry == null
    override fun attachToEngineAutomatically(): Boolean = entry != null

    override fun onStart() {
        super.onStart()
        entry?.channels?.setVisible(true)
    }

    override fun onStop() {
        entry?.channels?.setVisible(false)
        super.onStop()
    }

    override fun onDestroy() {
        super.onDestroy()
        entry?.let { host.detach(it, this) }
    }
}
