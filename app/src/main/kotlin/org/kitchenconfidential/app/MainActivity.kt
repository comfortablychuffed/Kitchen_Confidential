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
        val store = (application as App).store
        val files: List<Uri> = when (i?.action) {
            Intent.ACTION_SEND -> listOfNotNull(if (Build.VERSION.SDK_INT >= 33) i.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java) else @Suppress("DEPRECATION") i.getParcelableExtra(Intent.EXTRA_STREAM))
            Intent.ACTION_SEND_MULTIPLE -> (if (Build.VERSION.SDK_INT >= 33) i.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java) else @Suppress("DEPRECATION") i.getParcelableArrayListExtra(Intent.EXTRA_STREAM)).orEmpty()
            else -> return
        }
        val text = i.getStringExtra(Intent.EXTRA_TEXT)
        if (files.isNotEmpty()) lifecycleScope.launch { nav.incoming(store, files) }
        else if (!text.isNullOrBlank()) nav.incoming(store, text)
    }

    companion object {
        /** Where the person is. Kept when the screen turns; the phone may still forget it in the background. */
        val nav = Nav()
    }
}
