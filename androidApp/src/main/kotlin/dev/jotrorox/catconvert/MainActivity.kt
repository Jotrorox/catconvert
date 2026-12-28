package dev.jotrorox.catconvert

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge

class MainActivity : ComponentActivity() {
    private val inbox = Inbox()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // A restarted activity and one opened from the recent apps get their old intent again.
        val isOld = savedInstanceState != null || intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0
        if (!isOld) inbox.receive(this, intent)
        setContent { App(inbox) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        inbox.receive(this, intent)
    }
}
