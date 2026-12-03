package com.dawgit.app

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.ImageLoader

class MainActivity : ComponentActivity() {
    private val notifPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Api.init(applicationContext)

        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)

        // One shared image loader: caches inspiration images + drawings on disk (saves bandwidth)
        // and sends the player's JWT for private drawing downloads.
        val http = Api.client.newBuilder().addInterceptor { chain ->
            val req = chain.request()
            if (req.url.encodedPath.contains("/storage/v1/object/authenticated/")) {
                chain.proceed(
                    req.newBuilder()
                        .header("Authorization", "Bearer ${Api.access}")
                        .header("apikey", BuildConfig.SUPABASE_ANON_KEY)
                        .build()
                )
            } else chain.proceed(req)
        }.build()
        val loader = ImageLoader.Builder(this).okHttpClient(http).respectCacheHeaders(false).crossfade(true).build()

        setContent {
            val vm: GameVM = viewModel()
            DawgTheme(vm.themeMode) {
                CompositionLocalProvider(LocalLoader provides loader) {
                    Root(vm)
                    LaunchedEffect(vm.toast) {
                        val t = vm.toast
                        if (t != null) {
                            Toast.makeText(this@MainActivity, t, Toast.LENGTH_SHORT).show()
                            vm.toast = null
                        }
                    }
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        Api.foreground = true
    }

    override fun onStop() {
        super.onStop()
        Api.foreground = false
    }
}
