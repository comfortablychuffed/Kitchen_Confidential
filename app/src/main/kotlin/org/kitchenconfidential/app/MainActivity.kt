package org.kitchenconfidential.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.Text

class MainActivity : ComponentActivity() {
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val store = (application as App).store
        setContent { Text("Kitchen Confidential: ${store.book.all.size} foods") }
    }
}
