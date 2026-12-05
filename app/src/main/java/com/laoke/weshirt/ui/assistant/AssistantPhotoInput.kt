package com.laoke.weshirt.ui.assistant

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.util.Base64
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.laoke.weshirt.ui.NativeAttachmentActions
import com.laoke.weshirt.ui.rememberUiHaptics
import com.laoke.weshirt.ui.user.UserFeatureSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import kotlin.math.roundToInt

internal data class AssistantPhoto(val preview: Bitmap, val dataUrl: String)

private suspend fun readAssistantPhoto(resolver: ContentResolver, uri: Uri): AssistantPhoto = withContext(Dispatchers.IO) {
    val bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, uri)) { decoder, info, _ ->
        val width = info.size.width
        val height = info.size.height
        require(width > 0 && height > 0) { "图片无法读取" }
        val scale = minOf(1.0, 1024.0 / maxOf(width, height))
        decoder.setTargetSize((width * scale).roundToInt().coerceAtLeast(1), (height * scale).roundToInt().coerceAtLeast(1))
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
    }
    try {
        val output = ByteArrayOutputStream()
        for (quality in listOf(84, 68, 52)) {
            output.reset()
            check(bitmap.compress(Bitmap.CompressFormat.JPEG, quality, output)) { "图片无法转换" }
            if (output.size() <= 960_000) {
                val url = "data:image/jpeg;base64," + Base64.encodeToString(output.toByteArray(), Base64.NO_WRAP)
                val previewScale = minOf(1.0, 192.0 / maxOf(bitmap.width, bitmap.height))
                val preview = Bitmap.createScaledBitmap(
                    bitmap,
                    (bitmap.width * previewScale).roundToInt().coerceAtLeast(1),
                    (bitmap.height * previewScale).roundToInt().coerceAtLeast(1),
                    true,
                )
                return@withContext AssistantPhoto(if (preview === bitmap) bitmap.copy(Bitmap.Config.ARGB_8888, false) else preview, url)
            }
        }
        throw IllegalArgumentException("图片过大，请选择另一张图片")
    } finally {
        bitmap.recycle()
    }
}

@Composable
internal fun AssistantPhotoInput(session: UserFeatureSession, scopeKey: String, enabled: Boolean,
                                 onPhoto: (AssistantPhoto) -> Unit) {
    val context = LocalContext.current
    val haptics = rememberUiHaptics()
    NativeAttachmentActions(enabled, scopeKey, imagesOnly = true, onError = { session.error = it },
        onMedia = { uri, cleanup ->
            if (!session.run {
                try {
                    val photo = readAssistantPhoto(context.contentResolver, uri)
                    current()
                    onPhoto(photo)
                } finally {
                    cleanup()
                }
            }) cleanup()
        }) { actions ->
        Box {
            IconButton(
                onClick = { haptics.tick(); actions.toggle() },
                enabled = actions.enabled,
                modifier = Modifier.size(48.dp).testTag("assistant-photo-input"),
            ) {
                Icon(Icons.Outlined.Add, "添加照片")
            }
            DropdownMenu(expanded = actions.expanded, onDismissRequest = actions.close) {
                DropdownMenuItem(
                    text = { Text("相机拍照") },
                    leadingIcon = { Icon(Icons.Outlined.PhotoCamera, null, Modifier.size(20.dp)) },
                    onClick = { haptics.tick(); actions.photo() },
                    enabled = actions.enabled,
                )
                DropdownMenuItem(
                    text = { Text("从相册选择") },
                    leadingIcon = { Icon(Icons.Outlined.PhotoLibrary, null, Modifier.size(20.dp)) },
                    onClick = { haptics.tick(); actions.gallery() },
                    enabled = actions.enabled,
                )
            }
        }
    }
}

@Composable
internal fun AssistantPhotoPreview(photo: AssistantPhoto, enabled: Boolean, onRemove: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val haptics = rememberUiHaptics()
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = scheme.surfaceContainerLow,
        border = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth().testTag("assistant-photo-preview"),
    ) {
        Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Image(
                photo.preview.asImageBitmap(),
                "待发送照片",
                Modifier.size(64.dp).clip(RoundedCornerShape(12.dp)),
                contentScale = ContentScale.Crop,
            )
            Text("已添加照片", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            IconButton(
                onClick = { haptics.tick(); onRemove() },
                enabled = enabled,
                modifier = Modifier.size(48.dp).testTag("assistant-photo-remove"),
            ) {
                Icon(Icons.Outlined.Close, "移除照片")
            }
        }
    }
}
