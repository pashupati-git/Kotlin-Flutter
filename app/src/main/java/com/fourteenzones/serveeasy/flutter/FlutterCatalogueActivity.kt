package com.fourteenzones.serveeasy.flutter

import android.content.Context
import android.content.Intent
import io.flutter.embedding.android.FlutterActivity
import io.flutter.embedding.engine.FlutterEngine
import io.flutter.embedding.engine.FlutterEngineCache

/**
 * Hosts the embedded Flutter Service Catalogue module using the pre-warmed cached [FlutterEngine]
 * for near-instant launch times (Requirement 5).
 */
class FlutterCatalogueActivity : FlutterActivity() {
    override fun provideFlutterEngine(context: Context): FlutterEngine? =
        FlutterEngineCache.getInstance().get(FlutterBridgeManager.ENGINE_ID)
            ?: super.provideFlutterEngine(context)

    override fun shouldDestroyEngineWithHost(): Boolean = false

    companion object {
        fun createIntent(context: Context): Intent = Intent(context, FlutterCatalogueActivity::class.java)
    }
}
