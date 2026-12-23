package vn.xuong.app.ui

import android.net.Uri
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import vn.xuong.app.core.Media

@Composable
fun SavedDialog(title: String, text: String, uri: Uri, mime: String, close: () -> Unit) {
    val ctx = LocalContext.current
    AlertDialog(close, title = { Text(title) }, text = { Text(text) },
        confirmButton = { Button({ Media.share(ctx, uri, mime); close() }) { Text("Chia sẻ") } }, dismissButton = { TextButton(close) { Text("Đóng") } })
}

@Composable
fun Notice(text: String, close: () -> Unit) = AlertDialog(close, text = { Text(text) }, confirmButton = { TextButton(close) { Text("Đã hiểu") } })
