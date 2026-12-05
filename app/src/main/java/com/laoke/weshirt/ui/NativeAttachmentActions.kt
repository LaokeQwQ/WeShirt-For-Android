package com.laoke.weshirt.ui

import android.Manifest
import android.app.Activity
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.InsertDriveFile
import androidx.compose.material.icons.outlined.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.FileProvider
import java.io.File
import java.util.UUID

/** Picker access is scoped to selected content; no all-files or whole-gallery permission. */
@Composable
fun NativeAttachmentActions(
    enabled: Boolean,
    scopeKey: String,
    onMedia: (Uri, cleanup: () -> Unit) -> Unit,
    onError: (String) -> Unit,
    imagesOnly: Boolean = false,
    onModalVisibility: (Boolean) -> Unit = {},
    content: (@Composable (AttachmentActions) -> Unit)? = null,
) {
    val context = LocalContext.current
    val currentScope by rememberUpdatedState(scopeKey)
    val currentEnabled by rememberUpdatedState(enabled)
    val currentMedia by rememberUpdatedState(onMedia)
    val currentError by rememberUpdatedState(onError)
    var menu by remember { mutableStateOf(false) }
    val modalVisibility by rememberUpdatedState(onModalVisibility)
    var pendingScope by rememberSaveable { mutableStateOf<String?>(null) }
    var captureName by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingVideo by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(menu, pendingScope) { modalVisibility(menu || pendingScope != null) }
    DisposableEffect(Unit) { onDispose { modalVisibility(false) } }
    LaunchedEffect(scopeKey) { menu = false }
    fun failure(message: String) { currentError(clientFailure(IllegalArgumentException(),message)) }
    val directory = remember(context) { File(context.cacheDir, "media-captures").apply {
        mkdirs()
        // Abandoned temporary captures are never exported or retained as a gallery.
        listFiles()?.filter { System.currentTimeMillis() - it.lastModified() > 86_400_000 }?.forEach { it.delete() }
    } }
    fun deliver(uri: Uri?, captured: Boolean) {
        val expected = pendingScope
        pendingScope = null
        val name = captureName
        captureName = null
        val cleanup = { if (captured && name != null) File(directory, name).delete(); Unit }
        if (uri == null) { cleanup(); return }
        if (expected == null || expected != currentScope) {
            cleanup(); failure("账号或页面已切换，请重新选择附件"); return
        }
        if (!currentEnabled) { cleanup(); failure("正在处理其他操作，请稍后重新选择附件"); return }
        currentMedia(uri, cleanup)
    }
    val camera = rememberLauncherForActivityResult(ShortCaptureContract()) { success ->
        val file = captureName?.let { File(directory, it) }
        val uri = if (success && file?.isFile == true && file.length() > 0) FileProvider.getUriForFile(context, context.packageName + ".media", file) else null
        deliver(uri, true)
    }
    fun launchCamera() {
        if (pendingScope != currentScope || !currentEnabled) { pendingScope = null; return }
        try {
            val name = UUID.randomUUID().toString() + if (pendingVideo) ".mp4" else ".jpg"
            captureName = name
            val file = File(directory, name).apply { createNewFile() }
            val uri = FileProvider.getUriForFile(context, context.packageName + ".media", file)
            camera.launch(CaptureRequest(uri, pendingVideo))
        } catch (_: RuntimeException) {
            captureName?.let { File(directory, it).delete() }; captureName = null; pendingScope = null
            failure("当前设备无法打开相机，可从相册或文件选择")
        }
    }
    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        val required = listOf(Manifest.permission.CAMERA) + if (pendingVideo) listOf(Manifest.permission.RECORD_AUDIO) else emptyList()
        if (required.all { result[it] == true || context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }) launchCamera()
        else { pendingScope = null; failure("未获得所需权限，仍可从相册或文件选择附件") }
    }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { deliver(it, false) }
    val document = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { deliver(it, false) }
    fun capture(video: Boolean) {
        if (!currentEnabled || pendingScope != null) return
        menu = false; pendingScope = scopeKey; pendingVideo = video
        val required = listOf(Manifest.permission.CAMERA) + if (video) listOf(Manifest.permission.RECORD_AUDIO) else emptyList()
        if (required.all { context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }) launchCamera()
        else permissions.launch(required.toTypedArray())
    }
    val available = enabled && pendingScope == null
    val actions = AttachmentActions(menu, available,
        toggle = { menu = !menu }, close = { menu = false },
        gallery = { if (currentEnabled && pendingScope == null) { menu = false; pendingScope = scopeKey; gallery.launch(PickVisualMediaRequest(if (imagesOnly) ActivityResultContracts.PickVisualMedia.ImageOnly else ActivityResultContracts.PickVisualMedia.ImageAndVideo)) } },
        photo = { capture(false) }, video = { capture(true) },
        file = { if (currentEnabled && pendingScope == null) { menu = false; pendingScope = scopeKey; document.launch(if (imagesOnly) arrayOf("image/*") else arrayOf("image/*", "video/mp4", "video/quicktime")) } })
    if (content != null) content(actions)
    else {
        val haptics = rememberUiHaptics()
        IconButton(onClick = { haptics.tick(); actions.toggle() }, enabled = available, modifier = Modifier.size(48.dp)) {
            Icon(Icons.Outlined.Add, "添加图片、视频或拍摄")
        }
        if (menu) AlertDialog(onDismissRequest = actions.close, title = { Text("添加附件") }, text = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                AttachmentDialogOption("从相册选择", Icons.Outlined.PhotoLibrary, available) { haptics.tick(); actions.gallery() }
                AttachmentDialogOption("相机拍照", Icons.Outlined.PhotoCamera, available) { haptics.tick(); actions.photo() }
                if (!imagesOnly) AttachmentDialogOption("录制视频（最多30秒）", Icons.Outlined.Videocam, available) { haptics.tick(); actions.video() }
                AttachmentDialogOption("从文件选择", Icons.AutoMirrored.Outlined.InsertDriveFile, available) { haptics.tick(); actions.file() }
            }
        }, confirmButton = { TextButton(onClick = actions.close) { Text("取消") } })
    }
}

@Composable
private fun AttachmentDialogOption(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    TextButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        contentPadding = PaddingValues(horizontal = 8.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(icon, null, Modifier.size(20.dp))
            Text(label, style = MaterialTheme.typography.bodyLarge)
        }
    }
}

/** Uses the same permission-scoped launchers in dialogs and the channel's inline composer panel. */
data class AttachmentActions(val expanded: Boolean, val enabled: Boolean, val toggle: () -> Unit, val close: () -> Unit,
                             val gallery: () -> Unit, val photo: () -> Unit, val video: () -> Unit, val file: () -> Unit)

@Composable
internal fun AttachmentComposerPanel(actions: AttachmentActions) {
    val scheme = MaterialTheme.colorScheme
    val haptics = rememberUiHaptics()
    Surface(
        Modifier.fillMaxWidth().testTag("channel-attachment-panel"),
        color = scheme.surfaceContainerLow,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        border = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.45f)),
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("添加内容", Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, color = scheme.onSurfaceVariant)
                IconButton(onClick = { haptics.tick(); actions.close() }, modifier = Modifier.size(48.dp).testTag("channel-attachments-close")) {
                    Icon(Icons.Outlined.Close, "收起附件面板")
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                listOf(
                    listOf(Triple("图库", Icons.Outlined.PhotoLibrary, actions.gallery), Triple("拍照", Icons.Outlined.PhotoCamera, actions.photo)),
                    listOf(Triple("视频 · 30秒内", Icons.Outlined.Videocam, actions.video), Triple("文件", Icons.AutoMirrored.Outlined.InsertDriveFile, actions.file))
                ).forEach { row ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        row.forEach { (title, icon, click) ->
                            FilledTonalButton(
                                onClick = { haptics.tick(); click() },
                                enabled = actions.enabled,
                                modifier = Modifier.weight(1f).heightIn(min = 68.dp),
                                shape = RoundedCornerShape(18.dp),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Icon(icon, null, Modifier.size(24.dp))
                                    Text(title, style = MaterialTheme.typography.labelMedium, maxLines = 2, textAlign = TextAlign.Center, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private data class CaptureRequest(val uri: Uri, val video: Boolean)
private class ShortCaptureContract : ActivityResultContract<CaptureRequest, Boolean>() {
    override fun createIntent(context: Context, input: CaptureRequest): Intent = Intent(if (input.video) MediaStore.ACTION_VIDEO_CAPTURE else MediaStore.ACTION_IMAGE_CAPTURE)
        .putExtra(MediaStore.EXTRA_OUTPUT, input.uri)
        .putExtra(MediaStore.EXTRA_DURATION_LIMIT, 30)
        .putExtra(MediaStore.EXTRA_SIZE_LIMIT, 4L * 1024 * 1024)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        .apply { clipData = ClipData.newRawUri("capture", input.uri) }
    override fun parseResult(resultCode: Int, intent: Intent?) = resultCode == Activity.RESULT_OK
}
