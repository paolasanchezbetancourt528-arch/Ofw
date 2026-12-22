package com.bitacora.app

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import com.bitacora.app.ui.BitacoraTheme
import com.bitacora.app.ui.BgScreen
import com.bitacora.app.ui.Bg
import com.bitacora.app.ui.BusyDialog
import com.bitacora.app.ui.ChatScreen
import com.bitacora.app.ui.ConfirmDialog
import com.bitacora.app.ui.ExportSheet
import com.bitacora.app.ui.HomeScreen
import com.bitacora.app.ui.MediaScreen
import com.bitacora.app.ui.ReplyScreen
import com.bitacora.app.ui.SavedScreen
import com.bitacora.app.ui.SearchScreen
import com.bitacora.app.ui.ViewerScreen

class MainActivity : ComponentActivity() {
    private val vm: AppVm by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) handleIntent(intent)
        setContent {
            BitacoraTheme { AppRoot(vm) }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    override fun onPause() {
        vm.savePos()
        super.onPause()
    }

    @Suppress("DEPRECATION")
    private fun streamOf(i: Intent): Uri? = i.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)

    /** Permite compartir el chat exportado desde WhatsApp directamente a Bitácora. */
    private fun handleIntent(i: Intent?) {
        if (i == null) return
        if (i.action == Intent.ACTION_SEND) {
            val u = streamOf(i)
            if (u != null) vm.onPicked(u)
        } else if (i.action == Intent.ACTION_VIEW) {
            val u = i.data
            if (u != null) vm.onPicked(u)
        }
    }
}

@Composable
fun AppRoot(vm: AppVm) {
    val pickChat = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.onPicked(uri) else vm.cancelPick()
    }
    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        vm.onImagePicked(uri)
    }
    val createDoc = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("*/*")) { uri ->
        vm.onDocCreated(uri)
    }
    val req = vm.launch
    LaunchedEffect(req) {
        if (req != null) {
            vm.launch = null
            when (req) {
                is LaunchReq.PickChat -> pickChat.launch(arrayOf("*/*"))
                is LaunchReq.PickImage -> pickImage.launch("image/*")
                is LaunchReq.CreateDoc -> createDoc.launch(req.name)
            }
        }
    }
    BackHandler(enabled = vm.stack.size > 1) { vm.pop() }

    Box(Modifier.fillMaxSize().background(Bg)) {
        when (vm.screen) {
            Screen.Home -> HomeScreen(vm)
            Screen.Chat -> ChatScreen(vm)
            Screen.Search -> SearchScreen(vm)
            Screen.Saved -> SavedScreen(vm)
            Screen.Media -> MediaScreen(vm)
            Screen.Bg -> BgScreen(vm)
            Screen.Reply -> ReplyScreen(vm)
            Screen.Viewer -> ViewerScreen(vm)
        }
    }

    val busy = vm.busy
    if (busy != null) BusyDialog(busy)
    if (vm.showExportSheet) ExportSheet(vm)
    val pu = vm.pendingUpdate
    if (pu != null) {
        ConfirmDialog(
            title = "No encontré mensajes en común",
            text = "Este archivo no comparte ningún mensaje con el chat guardado. Puede ser otro chat, o una exportación con otro formato de fecha y hora. ¿Sumarlo igual al final?",
            confirm = "Sumar igual",
            onDismiss = { vm.confirmUpdate(false) },
            onOk = { vm.confirmUpdate(true) }
        )
    }
}
