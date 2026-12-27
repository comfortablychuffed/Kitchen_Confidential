// SPDX-License-Identifier: GPL-3.0-only
package org.kitchenconfidential.app

import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.kitchenconfidential.app.ui.*

class MainActivity : ComponentActivity() {
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        enableEdgeToEdge()
        val store = (application as App).store
        setContent { Root(store, nav) }
        if (state == null) handle(intent)
        lifecycleScope.launch(Dispatchers.IO) { Pictures.trim(applicationContext); store.tidy() }
    }

    /** Turning the phone, or dark mode coming on: the screens adapt, only the status bar has to be told. */
    override fun onConfigurationChanged(c: Configuration) {
        super.onConfigurationChanged(c)
        enableEdgeToEdge()
    }

    override fun onNewIntent(i: Intent) {
        super.onNewIntent(i)
        handle(i)
    }

    /** Opened from a notification, or something was shared to the app. */
    private fun handle(i: Intent?) {
        when (i?.getStringExtra("open")) {
            "kitchen" -> { nav.home(Tab.KITCHEN); nav.soon = true }
            "review" -> { nav.home(Tab.KITCHEN); nav.go(Page.Review()) }
        }
        if (i?.action != Intent.ACTION_SEND) return
        val stream = if (Build.VERSION.SDK_INT >= 33) i.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java) else @Suppress("DEPRECATION") i.getParcelableExtra(Intent.EXTRA_STREAM)
        val text = i.getStringExtra(Intent.EXTRA_TEXT)
        if (stream != null) lifecycleScope.launch { nav.incoming((application as App).store, stream) }
        else if (!text.isNullOrBlank()) nav.incoming(text)
    }

    companion object {
        /** Where the person is. Kept when the screen turns; the phone may still forget it in the background. */
        val nav = Nav()
    }
}
