package com.qal.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.qal.design.theme.QalTheme
import com.qal.imports.ShareInbox
import com.qal.imports.ShareIntake
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject
    lateinit var shareInbox: ShareInbox

    private var sharedClip by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        sharedClip = acceptShare(intent)
        setContent {
            QalTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    QalApp(
                        sharedClipReceived = sharedClip,
                        onSharedClipConsumed = { sharedClip = false },
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        sharedClip = acceptShare(intent)
    }

    /**
     * Stores the shared clip for the import screen and reports whether one was
     * found. The activity never imports directly: the ViewModel does, so the work
     * survives configuration changes.
     */
    private fun acceptShare(intent: Intent?): Boolean {
        val clip = ShareIntake.fromIntent(intent) ?: return false
        shareInbox.pending = clip
        return true
    }
}
