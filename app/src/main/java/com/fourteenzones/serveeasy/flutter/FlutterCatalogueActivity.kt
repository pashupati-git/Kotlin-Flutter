package com.fourteenzones.serveeasy.flutter

import android.content.Context
import android.content.Intent
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import io.flutter.embedding.android.FlutterActivity
import io.flutter.embedding.engine.FlutterEngine
import io.flutter.embedding.engine.FlutterEngineCache

/**
 * Hosts the embedded Flutter Service Catalogue module using the pre-warmed cached [FlutterEngine]
 * for near-instant launch times (Requirement 5).
 */
class FlutterCatalogueActivity : FlutterActivity() {
    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface FlutterEntryPoint {
        fun flutterBridgeManager(): FlutterBridgeManager
    }

    override fun provideFlutterEngine(context: Context): FlutterEngine =
        FlutterEngineCache.getInstance().get(FlutterBridgeManager.ENGINE_ID)
            ?: EntryPointAccessors.fromApplication(
                context.applicationContext,
                FlutterEntryPoint::class.java,
            ).flutterBridgeManager().getOrCreateCachedEngine(context.applicationContext)

    override fun shouldDestroyEngineWithHost(): Boolean = false

    companion object {
        fun createIntent(context: Context): Intent = Intent(context, FlutterCatalogueActivity::class.java)
    }
}
