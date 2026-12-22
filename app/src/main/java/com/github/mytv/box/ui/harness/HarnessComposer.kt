package com.github.mytv.box.ui.harness

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.speech.RecognizerIntent
import android.util.Base64
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.github.mytv.box.ui.vod.tvFocus
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.foundation.text.KeyboardOptions
import com.github.mytv.box.harness.HarnessChatState
import com.github.mytv.box.harness.HarnessImages
import com.github.mytv.box.harness.HarnessManager
import com.github.mytv.box.harness.HarnessSession
import com.github.mytv.box.harness.ImageAttachment
import com.github.mytv.box.ui.components.glassFieldColors
import com.github.mytv.box.ui.components.GlassFieldShape
import com.github.mytv.box.ui.theme.LocalIsTv
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

/** 图片缩略图（只解码已压缩的小图），可选右上角删除按钮。 */
@Composable
fun ImageAttachmentThumb(attachment: ImageAttachment, modifier: Modifier = Modifier, onRemove: (() -> Unit)? = null) {
    val bitmap = remember(attachment.base64) {
        runCatching {
            val bytes = Base64.decode(attachment.base64, Base64.DEFAULT)
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        }.getOrNull()
    }
    Box(modifier.size(64.dp)) {
        val shape = RoundedCornerShape(14.dp)
        if (bitmap != null) {
            Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = attachment.name.ifBlank { "图片附件" },
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().clip(shape),
            )
        } else {
            Box(Modifier.fillMaxSize().clip(shape).background(MaterialTheme.colorScheme.surfaceContainerHigh), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.PhotoLibrary, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (onRemove != null) {
            Surface(
                onClick = onRemove,
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerHighest,
                contentColor = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.align(Alignment.TopEnd).size(22.dp),
            ) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Icon(Icons.Rounded.Close, "移除图片", Modifier.size(14.dp)) }
            }
        }
    }
}

/**
 * 输入区：文字 + 语音输入法（系统 RecognizerIntent，结果只进入可编辑草稿，不自动发送）+ 相册 / 相机图片
 * （本地压缩、去 EXIF、最多 4 张）+ 发送 / 停止。迷你面板与全屏共用同一份草稿与附件。
 */
@Composable
fun HarnessComposer(
    manager: HarnessManager,
    chat: HarnessChatState,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    onOpenProviders: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val session = manager.session
    val scope = rememberCoroutineScope()
    val tv = LocalIsTv.current
    var voiceNotice by remember { mutableStateOf<String?>(null) }
    var pendingCamera by remember { mutableStateOf<File?>(null) }
    val focus = remember { FocusRequester() }

    suspend fun importUris(uris: List<Uri>, deleteAfter: File? = null) {
        if (uris.isEmpty()) return
        session.setImagesBusy(true)
        session.setImageError(null)
        val ok = ArrayList<ImageAttachment>()
        var firstError: String? = null
        try {
            for (uri in uris.take(HarnessSession.MAX_IMAGES)) {
                val result = runCatching { withContext(Dispatchers.IO) { HarnessImages.processUri(context, uri) } }
                result.getOrNull()?.let { ok += it }
                result.exceptionOrNull()?.let { e ->
                    if (e is CancellationException) throw e
                    if (firstError == null) firstError = e.message ?: e.javaClass.simpleName
                }
            }
        } catch (e: CancellationException) {
            throw e
        } finally {
            session.setImagesBusy(false)
            if (deleteAfter != null) runCatching { deleteAfter.delete() }
        }
        if (ok.isNotEmpty()) session.addImages(ok)
        if (firstError != null) session.setImageError("有图片未能添加：$firstError")
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(HarnessSession.MAX_IMAGES)) { uris ->
        if (uris.isNotEmpty()) scope.launch { importUris(uris) }
    }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val file = pendingCamera
        pendingCamera = null
        if (ok && file != null) {
            scope.launch { importUris(listOf(Uri.fromFile(file)), deleteAfter = file) }
        } else {
            file?.let { runCatching { it.delete() } }
        }
    }
    val speech = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val text = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
            if (!text.isNullOrBlank()) session.appendDraft(text)
        }
    }

    fun startSpeech() {
        voiceNotice = null
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
            putExtra(RecognizerIntent.EXTRA_PROMPT, "说出你的问题，识别后可编辑再发送")
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        }
        try {
            speech.launch(intent)
        } catch (_: ActivityNotFoundException) {
            voiceNotice = if (tv) "这台电视没有可用的语音识别服务，请用遥控器 / 键盘输入" else "这台设备没有语音识别服务，请用键盘输入"
        } catch (e: Exception) {
            voiceNotice = "无法启动语音识别：${e.message ?: "系统不支持"}"
        }
    }

    fun pickImages() {
        voiceNotice = null
        try {
            picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        } catch (_: ActivityNotFoundException) {
            session.setImageError(if (tv) "这台电视没有系统照片选择器，可以试试手机端或换成文字描述" else "没有可用的照片选择器")
        } catch (e: Exception) {
            session.setImageError("打不开照片选择器：${e.message ?: "系统不支持"}")
        }
    }

    fun takePhoto() {
        voiceNotice = null
        val file = HarnessImages.newCameraFile(context)
        pendingCamera = file
        val uri = try {
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        } catch (e: Exception) {
            pendingCamera = null
            runCatching { file.delete() }
            session.setImageError("无法准备相机文件：${e.message ?: "配置错误"}")
            return
        }
        try {
            camera.launch(uri)
        } catch (_: ActivityNotFoundException) {
            pendingCamera = null
            runCatching { file.delete() }
            session.setImageError("这台设备没有可用的相机应用")
        } catch (e: Exception) {
            pendingCamera = null
            runCatching { file.delete() }
            session.setImageError("无法打开相机：${e.message ?: "未知错误"}")
        }
    }

    if (tv) {
        androidx.compose.runtime.LaunchedEffect(Unit) {
            delay(180)
            runCatching { focus.requestFocus() }
        }
    }

    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (chat.images.isNotEmpty() || chat.imageBusy) {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                chat.images.forEachIndexed { i, img -> ImageAttachmentThumb(img, onRemove = { session.removeImage(i) }) }
                if (chat.imageBusy) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                        Text("正在本地压缩图片…", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                if (chat.images.size >= HarnessSession.MAX_IMAGES) {
                    Text("已达 ${HarnessSession.MAX_IMAGES} 张上限", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        val shape = if (compact) RoundedCornerShape(22.dp) else RoundedCornerShape(26.dp)
        Surface(
            shape = shape,
            color = if (tv) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = .55f),
            modifier = Modifier.fillMaxWidth().then(if (tv) Modifier else Modifier.clip(shape)),
        ) {
            Column(Modifier.padding(start = 14.dp, end = 8.dp, top = 8.dp, bottom = 8.dp)) {
                TextField(
                    value = chat.draft,
                    onValueChange = session::setDraft,
                    modifier = Modifier.fillMaxWidth().focusRequester(focus),
                    placeholder = {
                        Text(
                            if (tv) "问 myBox：怎么调字幕、哪部片源能用…" else "问 myBox，或说一句（识别后可修改再发送）",
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = if (compact) 1 else 2, overflow = TextOverflow.Ellipsis,
                        )
                    },
                    textStyle = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp, lineHeight = 21.sp),
                    colors = glassFieldColors(),
                    maxLines = if (compact) 3 else 5,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                )
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    ComposerIcon(Icons.Rounded.PhotoLibrary, "添加图片", onClick = ::pickImages, enabled = !chat.running && !chat.imageBusy && chat.images.size < HarnessSession.MAX_IMAGES)
                    ComposerIcon(Icons.Rounded.PhotoCamera, "拍照", onClick = ::takePhoto, enabled = !chat.running && !chat.imageBusy && chat.images.size < HarnessSession.MAX_IMAGES)
                    ComposerIcon(Icons.Rounded.Mic, "语音输入", onClick = ::startSpeech, enabled = !chat.running)
                    Spacer(Modifier.weight(1f))
                    if (!compact) {
                        val active = manager.store.state.collectAsStateWithLifecycle().value.activeProfile
                        if (active != null) {
                            Text(
                                active.model.ifBlank { "未选模型" },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.width(96.dp),
                            )
                        } else if (onOpenProviders != null) {
                            Text(
                                "配置模型",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.tvFocus(RoundedCornerShape(50)).clickable(onClick = onOpenProviders).padding(horizontal = 8.dp, vertical = 6.dp),
                            )
                        }
                        Spacer(Modifier.width(4.dp))
                    }
                    if (chat.running) {
                        Surface(
                            onClick = { session.stop() },
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.size(42.dp).tvFocus(CircleShape, 1.06f),
                        ) {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Icon(Icons.Rounded.Stop, "停止生成", Modifier.size(20.dp)) }
                        }
                    } else {
                        val canSend = (chat.draft.isNotBlank() || chat.images.isNotEmpty()) && !chat.imageBusy
                        Surface(
                            onClick = { session.send() },
                            enabled = canSend,
                            shape = CircleShape,
                            color = if (canSend) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHighest,
                            contentColor = if (canSend) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .5f),
                            modifier = Modifier.size(42.dp).tvFocus(CircleShape, 1.06f),
                        ) {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Icon(Icons.Rounded.ArrowUpward, "发送", Modifier.size(20.dp)) }
                        }
                    }
                }
            }
        }
        val hint = voiceNotice ?: chat.imageError ?: chat.error
        if (hint != null) {
            Text(
                hint,
                style = MaterialTheme.typography.bodySmall,
                color = if (hint == chat.error && onOpenProviders == null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(horizontal = 6.dp),
            )
        } else if (!chat.running) {
            Text(
                if (tv) "系统语音识别只把结果放进草稿；图片会在本机压缩并去除 EXIF，确认后再发送。"
                else "语音只转成可编辑草稿；图片在本机压缩、去除 EXIF，确认后再发送。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 6.dp),
            )
        }
    }
}

@Composable
private fun ComposerIcon(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    description: String,
    onClick: () -> Unit,
    enabled: Boolean,
) {
    IconButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.size(40.dp).tvFocus(CircleShape, 1.06f).semantics { contentDescription = description },
    ) {
        Icon(icon, description, Modifier.size(21.dp))
    }
}
