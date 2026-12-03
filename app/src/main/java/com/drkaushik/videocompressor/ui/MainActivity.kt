package com.drkaushik.videocompressor.ui

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

class MainActivity : ComponentActivity() {
    private val vm: AppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handle(intent)
        setContent {
            AppTheme {
                val snack = remember { SnackbarHostState() }
                LaunchedEffect(vm.message) { vm.message?.let { snack.showSnackbar(it); vm.message = null } }
                BackHandler(enabled = vm.screen != Screen.HOME) {
                    vm.screen = if (vm.screen == Screen.DEVICE) Screen.SETTINGS else Screen.HOME
                }
                Box(Modifier.fillMaxSize().background(Bg).systemBarsPadding()) {
                    when (vm.screen) {
                        Screen.HOME -> HomeScreen(vm)
                        Screen.SELECTION -> SelectionScreen(vm)
                        Screen.QUEUE -> QueueScreen(vm)
                        Screen.HISTORY -> HistoryScreen(vm)
                        Screen.SETTINGS -> SettingsScreen(vm)
                        Screen.DEVICE -> DeviceScreen(vm)
                    }
                    SnackbarHost(snack, Modifier.align(Alignment.BottomCenter).padding(bottom = 90.dp))
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    @Suppress("DEPRECATION")
    private fun handle(i: Intent?) {
        i ?: return
        when (i.getStringExtra("open")) {
            "queue" -> vm.screen = Screen.QUEUE
            "history" -> vm.screen = Screen.HISTORY
        }
        val uris = ArrayList<Uri>()
        if (i.action == Intent.ACTION_SEND) {
            val u = if (Build.VERSION.SDK_INT >= 33) i.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java) else i.getParcelableExtra(Intent.EXTRA_STREAM)
            if (u != null) uris += u
        } else if (i.action == Intent.ACTION_SEND_MULTIPLE) {
            val l = if (Build.VERSION.SDK_INT >= 33) i.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java) else i.getParcelableArrayListExtra(Intent.EXTRA_STREAM)
            if (l != null) uris += l
        }
        if (uris.isNotEmpty()) { vm.addUris(uris); i.action = null }
    }
}
