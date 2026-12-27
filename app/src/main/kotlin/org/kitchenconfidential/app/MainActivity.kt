package org.kitchenconfidential.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.Text
import org.kitchenconfidential.core.Core

class App : android.app.Application()
class AlarmReceiver : android.content.BroadcastReceiver() { override fun onReceive(c: android.content.Context, i: android.content.Intent) {} }
class MainActivity : ComponentActivity() {
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        setContent { Text("Kitchen Confidential: ${Core.foods.all.size} foods") }
    }
}
