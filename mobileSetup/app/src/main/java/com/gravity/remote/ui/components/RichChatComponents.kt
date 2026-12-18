package com.gravity.remote.ui.components

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BrokenImage
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntSize
import androidx.core.content.FileProvider
import coil3.ImageLoader
import coil3.compose.SubcomposeAsyncImage
import coil3.disk.DiskCache
import coil3.disk.directory
import coil3.gif.AnimatedImageDecoder
import coil3.gif.GifDecoder
import coil3.memory.MemoryCache
import coil3.network.NetworkHeaders
import coil3.network.httpHeaders
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.crossfade
import coil3.svg.SvgDecoder
import coil3.toBitmap
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileOutputStream
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.gravity.remote.data.model.ChatItem
import com.gravity.remote.data.model.PlanStepItem
import com.gravity.remote.ui.i18n.GravityStrings
import com.gravity.remote.ui.theme.GravityTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLDecoder
import java.net.URLEncoder

data class ParsedFileLink(
    val path: String,
    val startLine: Int? = null,
    val endLine: Int? = null,
    val isImage: Boolean = false,
)

private val IMAGE_EXTENSIONS = setOf("png", "jpg", "jpeg", "webp", "gif")

private val FILE_LINK_LINE_REGEX = Regex("^L?(\\d+)(?:-L?(\\d+))?$", RegexOption.IGNORE_CASE)
private val QUICK_REPLY_NUM_REGEX = Regex("^([1-4])[.)]\\s+\\*{0,2}([^*\\n]{2,44})\\*{0,2}.*$")
private val PLAIN_HEADING_REGEX = Regex("^#{1,6}\\s+")
private val PLAIN_CALLOUT_REGEX = Regex("^>\\s?\\[![A-Z]+\\]\\s*")
private val PLAIN_QUOTE_REGEX = Regex("^>\\s?")
private val PLAIN_TASK_REGEX = Regex("^\\s*[-*+]\\s+\\[[xX ]]\\s+")
private val PLAIN_IMAGE_REGEX = Regex("!\\[([^\\]]*)\\]\\([^)]*\\)")
private val PLAIN_LINK_REGEX = Regex("\\[([^\\]]+)\\]\\([^)]*\\)")
private val PLAIN_BOLD_ITALIC_REGEX = Regex("\\*\\*\\*([^*]+)\\*\\*\\*")
private val PLAIN_BOLD_REGEX = Regex("\\*\\*([^*]+)\\*\\*")
private val PLAIN_UNDERLINE_BOLD_REGEX = Regex("__([^_]+)__")
private val PLAIN_STRIKE_REGEX = Regex("~~([^~]+)~~")
private val PLAIN_CODE_REGEX = Regex("`([^`]+)`")
private val PLAIN_ITALIC_REGEX = Regex("(?<!\\*)\\*([^*\n]+)\\*(?!\\*)")

/**
 * Parses `file:///D:/repo/file.kt#L10-L25`, `file:///e%3A/path/with%20space.md#L5`, or workspace relative paths (EC-22).
 */
fun parseFileLinkUri(rawUri: String): ParsedFileLink? {
    val trimmed = rawUri.trim()
    if (trimmed.isEmpty()) return null
    if (trimmed.startsWith("http://", ignoreCase = true) ||
        trimmed.startsWith("https://", ignoreCase = true) ||
        trimmed.startsWith("javascript:", ignoreCase = true) ||
        trimmed.startsWith("mailto:", ignoreCase = true)
    ) {
        return null
    }
    val hashIdx = trimmed.indexOf('#')
    val rawPathPart = if (hashIdx >= 0) trimmed.substring(0, hashIdx) else trimmed
    val fragment = if (hashIdx >= 0) trimmed.substring(hashIdx + 1) else ""

    var path = rawPathPart
        .removePrefix("file:///")
        .removePrefix("file://")
    path = runCatching { URLDecoder.decode(path, "UTF-8") }.getOrDefault(path)
    if (path.startsWith("/") && path.length >= 3 && path[1].isLetter() && path[2] == ':') {
        path = path.substring(1)
    }
    path = path.replace('\\', '/')
    if (path.isBlank()) return null

    var startLine: Int? = null
    var endLine: Int? = null
    val lineMatch = FILE_LINK_LINE_REGEX.matchEntire(fragment.trim())
    if (lineMatch != null) {
        startLine = lineMatch.groupValues[1].toIntOrNull()
        endLine = lineMatch.groupValues[2].toIntOrNull() ?: startLine
    }

    val ext = path.substringAfterLast('.', "").lowercase()
    return ParsedFileLink(
        path = path,
        startLine = startLine,
        endLine = endLine,
        isImage = ext in IMAGE_EXTENSIONS,
    )
}

/**
 * Extracts short quick-reply suggestions when the AI ends with a short numbered choice list or Yes/No prompt.
 */
fun extractQuickReplySuggestions(text: String): List<String> = runCatching {
    if (text.length < 12) return@runCatching emptyList()
    val tail = text.takeLast(600).trim()
    val lines = tail.lines().map { it.trim() }.filter { it.isNotEmpty() }
    if (lines.isEmpty()) return@runCatching emptyList()

    val numbered = mutableListOf<String>()
    for (line in lines.takeLast(6)) {
        val m = QUICK_REPLY_NUM_REGEX.matchEntire(line)
        if (m != null) {
            val label = m.groupValues[2].trim().trimEnd(':', '.', '-')
            if (label.length in 2..42) numbered += "${m.groupValues[1]}. $label"
        }
    }
    if (numbered.size in 2..4) return@runCatching numbered

    val lastLine = lines.last().lowercase()
    if (lastLine.endsWith("?") && (
            lastLine.contains("tiếp tục") ||
                lastLine.contains("đồng ý") ||
                lastLine.contains("bạn có muốn") ||
                lastLine.contains("triển khai")
            )
    ) {
        return@runCatching listOf("Có, tiến hành đi", "Chưa, để mình xem lại")
    }
    if (lastLine.endsWith("?") && (
            lastLine.contains("proceed") ||
                lastLine.contains("continue") ||
                lastLine.contains("would you like") ||
                lastLine.contains("shall i")
            )
    ) {
        return@runCatching listOf("Yes, proceed", "No, wait")
    }
    emptyList()
}.getOrDefault(emptyList())

/**
 * Shared Coil 3 ImageLoader with RAM + 64MB Disk Cache, SVG & GIF decoders, and OkHttp transport
 * (BUG-19 / EC-39). Bearer tokens are attached per-request ONLY for paired PC hosts.
 */
object GravityMediaLoader {
    @Volatile
    private var cachedLoader: ImageLoader? = null

    @Volatile
    private var activeHttpClient: OkHttpClient = com.gravity.remote.data.remote.GravityApiClient.createDefaultHttpClient()

    fun get(context: Context, okHttpClient: OkHttpClient?): ImageLoader {
        if (okHttpClient != null) {
            activeHttpClient = okHttpClient
        }
        cachedLoader?.let { return it }
        return synchronized(this) {
            cachedLoader ?: ImageLoader.Builder(context.applicationContext)
                .components {
                    add(OkHttpNetworkFetcherFactory(callFactory = { activeHttpClient }))
                    add(SvgDecoder.Factory())
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        add(AnimatedImageDecoder.Factory())
                    } else {
                        add(GifDecoder.Factory())
                    }
                }
                .memoryCache {
                    MemoryCache.Builder()
                        .maxSizePercent(context.applicationContext, 0.20)
                        .build()
                }
                .diskCache {
                    DiskCache.Builder()
                        .directory(File(context.applicationContext.cacheDir, "coil_media_cache"))
                        .maxSizeBytes(64L * 1024L * 1024L)
                        .build()
                }
                .crossfade(true)
                .build()
                .also { cachedLoader = it }
        }
    }

    fun buildAuthRequest(
        context: Context,
        resolvedUrl: String,
        baseUrl: String?,
        accessToken: String?,
        retryTick: Int = 0,
    ): ImageRequest {
        val builder = ImageRequest.Builder(context)
            .data(resolvedUrl)
            .memoryCachePolicy(if (retryTick > 0) CachePolicy.WRITE_ONLY else CachePolicy.ENABLED)
            .diskCachePolicy(CachePolicy.ENABLED)
        val cleanBase = baseUrl?.trimEnd('/')
        if (!accessToken.isNullOrBlank() && !cleanBase.isNullOrBlank() && resolvedUrl.startsWith(cleanBase)) {
            builder.httpHeaders(
                NetworkHeaders.Builder()
                    .set("Authorization", "Bearer $accessToken")
                    .build()
            )
        }
        return builder.build()
    }
}

fun resolveMediaRequestUrl(rawUrl: String, baseUrl: String?): String? {
    val trimmed = rawUrl.trim()
    if (trimmed.isEmpty()) return null
    if (trimmed.startsWith("http://", true) || trimmed.startsWith("https://", true)) return trimmed
    val cleanBase = baseUrl?.trimEnd('/') ?: return null
    if (trimmed.startsWith("/api/")) return "$cleanBase$trimmed"
    val enc = URLEncoder.encode(trimmed, "UTF-8").replace("+", "%20")
    return "$cleanBase/api/media?path=$enc"
}

@Composable
fun RemoteAuthImage(
    rawUrl: String,
    alt: String,
    baseUrl: String?,
    accessToken: String?,
    httpClient: OkHttpClient?,
    modifier: Modifier = Modifier,
    maxHeight: Dp = 220.dp,
) {
    val palette = GravityTheme.colors
    val context = LocalContext.current
    val resolvedUrl = remember(rawUrl, baseUrl) { resolveMediaRequestUrl(rawUrl, baseUrl) }
    var retryTick by remember(resolvedUrl) { mutableIntStateOf(0) }
    var lightboxOpen by remember(resolvedUrl) { mutableStateOf(false) }
    val imageLoader = remember(context, httpClient) { GravityMediaLoader.get(context, httpClient) }

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(palette.panelElevated)
            .border(1.dp, palette.border.copy(alpha = 0.6f), RoundedCornerShape(14.dp))
            .heightIn(min = 72.dp, max = maxHeight),
        contentAlignment = Alignment.Center,
    ) {
        if (resolvedUrl == null) {
            Row(
                modifier = Modifier.padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Icons.Outlined.BrokenImage, contentDescription = null, tint = palette.textMuted, modifier = Modifier.size(18.dp))
                Text(
                    text = alt.ifBlank { "Không tải được ảnh" },
                    fontSize = 12.sp,
                    color = palette.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        } else {
            val request = remember(resolvedUrl, baseUrl, accessToken, retryTick) {
                GravityMediaLoader.buildAuthRequest(context, resolvedUrl, baseUrl, accessToken, retryTick)
            }
            SubcomposeAsyncImage(
                model = request,
                imageLoader = imageLoader,
                contentDescription = alt.ifBlank { "Image" },
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = maxHeight)
                    .clickable { lightboxOpen = true },
                loading = {
                    Row(
                        modifier = Modifier.padding(18.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = palette.accent)
                        Text(
                            text = alt.ifBlank { "Đang tải ảnh..." },
                            fontSize = 12.sp,
                            color = palette.textMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                },
                error = {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { retryTick++ }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(Icons.Outlined.BrokenImage, contentDescription = null, tint = palette.textMuted, modifier = Modifier.size(18.dp))
                        Text(
                            text = alt.ifBlank { "Không tải được ảnh" },
                            fontSize = 12.sp,
                            color = palette.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Icon(Icons.Outlined.Refresh, contentDescription = "Retry", tint = palette.accent, modifier = Modifier.size(16.dp))
                    }
                },
            )
        }
    }

    if (lightboxOpen && resolvedUrl != null) {
        ImageLightboxDialog(
            resolvedUrl = resolvedUrl,
            baseUrl = baseUrl,
            accessToken = accessToken,
            imageLoader = imageLoader,
            caption = alt,
            onDismiss = { lightboxOpen = false },
        )
    }
}

/**
 * Fullscreen Lightbox Pro (BUG-19 / EC-39):
 * pinch-to-zoom, double-tap zoom (1x <-> 2.5x), clamped pan bounds, and Save / Share actions.
 */
@Composable
fun ImageLightboxDialog(
    resolvedUrl: String,
    baseUrl: String?,
    accessToken: String?,
    imageLoader: ImageLoader,
    caption: String,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var containerSize by remember { mutableStateOf(IntSize.Zero) }

    val request = remember(resolvedUrl, baseUrl, accessToken) {
        GravityMediaLoader.buildAuthRequest(context, resolvedUrl, baseUrl, accessToken)
    }

    fun clampOffset(raw: Offset, currentScale: Float): Offset {
        if (currentScale <= 1.02f || containerSize.width <= 0 || containerSize.height <= 0) {
            return Offset.Zero
        }
        val maxX = ((currentScale - 1f) * containerSize.width) / 2f
        val maxY = ((currentScale - 1f) * containerSize.height) / 2f
        return Offset(
            x = raw.x.coerceIn(-maxX, maxX),
            y = raw.y.coerceIn(-maxY, maxY),
        )
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.95f))
                .onSizeChanged { containerSize = it }
                .pointerInput(Unit) {
                    detectTapGestures(
                        onDoubleTap = {
                            if (scale > 1.2f) {
                                scale = 1f
                                offset = Offset.Zero
                            } else {
                                scale = 2.5f
                                offset = Offset.Zero
                            }
                        },
                    )
                }
                .pointerInput(Unit) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        val nextScale = (scale * zoom).coerceIn(1f, 4.5f)
                        scale = nextScale
                        offset = clampOffset(offset + pan, nextScale)
                    }
                },
        ) {
            SubcomposeAsyncImage(
                model = request,
                imageLoader = imageLoader,
                contentDescription = caption,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer(
                        scaleX = scale,
                        scaleY = scale,
                        translationX = offset.x,
                        translationY = offset.y,
                    ),
                loading = {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = Color.White, strokeWidth = 2.5.dp)
                    }
                },
            )
            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .background(Color.Black.copy(alpha = 0.62f))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = caption.ifBlank { "Ảnh" },
                    color = Color.White,
                    fontSize = 13.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                IconButton(
                    onClick = {
                        scope.launch {
                            val ok = saveImageToGallery(context, imageLoader, request, caption)
                            Toast.makeText(
                                context,
                                if (ok) "Đã lưu ảnh vào thư viện" else "Không thể lưu ảnh",
                                Toast.LENGTH_SHORT,
                            ).show()
                        }
                    },
                ) {
                    Icon(Icons.Outlined.Download, contentDescription = "Save image", tint = Color.White)
                }
                IconButton(
                    onClick = {
                        scope.launch {
                            shareLoadedImage(context, imageLoader, request, caption)
                        }
                    },
                ) {
                    Icon(Icons.Outlined.Share, contentDescription = "Share image", tint = Color.White)
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Outlined.Close, contentDescription = "Close", tint = Color.White)
                }
            }
        }
    }
}

private suspend fun saveImageToGallery(
    context: Context,
    imageLoader: ImageLoader,
    request: ImageRequest,
    caption: String,
): Boolean = withContext(Dispatchers.IO) {
    runCatching {
        val result = imageLoader.execute(request)
        val bmp = result.image?.toBitmap() ?: return@runCatching false
        val safeName = caption.replace(Regex("[^A-Za-z0-9._-]"), "_").take(36).ifBlank { "gravity_img" }
        val fileName = "${safeName}_${System.currentTimeMillis()}.jpg"
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/GravityRemote")
            }
        }
        val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: return@runCatching false
        context.contentResolver.openOutputStream(uri)?.use { out ->
            bmp.compress(Bitmap.CompressFormat.JPEG, 92, out)
        } ?: return@runCatching false
        true
    }.getOrDefault(false)
}

private suspend fun shareLoadedImage(
    context: Context,
    imageLoader: ImageLoader,
    request: ImageRequest,
    caption: String,
) = withContext(Dispatchers.IO) {
    runCatching {
        val result = imageLoader.execute(request)
        val bmp = result.image?.toBitmap() ?: return@runCatching
        val dir = File(context.cacheDir, "shared_images").apply { mkdirs() }
        val file = File(dir, "share_${System.currentTimeMillis()}.jpg")
        FileOutputStream(file).use { out -> bmp.compress(Bitmap.CompressFormat.JPEG, 92, out) }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "image/jpeg"
            putExtra(Intent.EXTRA_STREAM, uri)
            if (caption.isNotBlank()) putExtra(Intent.EXTRA_TEXT, caption)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(Intent.createChooser(shareIntent, caption.ifBlank { "Chia sẻ ảnh" }).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

data class ParsedChoiceOption(
    val index: Int,
    val text: String,
    val isRecommended: Boolean,
)

data class ExtractedBracketedChoices(
    val bodyMarkdown: String,
    val options: List<ParsedChoiceOption>,
)

private val LEADING_OPTION_PREFIX_REGEX = Regex("^\\s*(?:[-*•]\\s+)?(?:\\[(\\d+)]|(\\d+)[.)])\\s+")
private val RECOMMENDED_TAG_REGEX = Regex("\\((?:recommended|đề xuất|khuyến nghị)\\)", RegexOption.IGNORE_CASE)
private val BRACKETED_CHOICE_LINE_REGEX = Regex("^(?:[-*•]\\s+)?\\[(\\d{1,2})]\\s+(.+)$")

fun parseChoiceOption(raw: String, fallbackIndex: Int): ParsedChoiceOption {
    var working = raw.trim()
    var index = fallbackIndex
    val prefixMatch = LEADING_OPTION_PREFIX_REGEX.find(working)
    if (prefixMatch != null && prefixMatch.range.first == 0) {
        val numStr = prefixMatch.groupValues[1].ifBlank { prefixMatch.groupValues[2] }
        index = numStr.toIntOrNull() ?: fallbackIndex
        working = working.substring(prefixMatch.range.last + 1).trim()
    }
    val recommended = RECOMMENDED_TAG_REGEX.containsMatchIn(working)
    if (recommended) {
        working = working.replace(RECOMMENDED_TAG_REGEX, "")
            .replace(Regex("\\s{2,}"), " ")
            .trim()
    }
    return ParsedChoiceOption(
        index = index,
        text = working.ifBlank { raw.trim() },
        isRecommended = recommended,
    )
}

/**
 * Splits bracketed choice options (`• [1] (Recommended) ...`, `[2] ...`) from an assistant
 * markdown message so they render once as interactive choice cards without duplicating raw bullets.
 */
fun splitBracketedChoices(markdown: String): ExtractedBracketedChoices = runCatching {
    if (markdown.isBlank()) return@runCatching ExtractedBracketedChoices(markdown, emptyList())
    val lines = markdown.replace("\r\n", "\n").lines()
    var inFence = false
    val candidateBullets = mutableListOf<Pair<Int, String>>()
    val optionLineIndices = HashSet<Int>()
    var currentNum: Int? = null
    val currentBuf = StringBuilder()

    fun flushCurrent() {
        val num = currentNum ?: return
        val txt = currentBuf.toString().trim()
        if (txt.isNotEmpty()) {
            candidateBullets += num to txt
        }
        currentNum = null
        currentBuf.clear()
    }

    lines.forEachIndexed { idx, rawLine ->
        val trimmed = rawLine.trim()
        if (trimmed.startsWith("```")) {
            inFence = !inFence
            flushCurrent()
            return@forEachIndexed
        }
        if (inFence) return@forEachIndexed

        val m = BRACKETED_CHOICE_LINE_REGEX.matchEntire(trimmed)
        if (m != null) {
            flushCurrent()
            val n = m.groupValues[1].toIntOrNull()
            val rest = m.groupValues[2].trim()
            if (n != null && n in 1..9 && rest.isNotBlank()) {
                currentNum = n
                currentBuf.append(rest)
                optionLineIndices += idx
            }
        } else if (currentNum != null && trimmed.isNotEmpty() &&
            !trimmed.startsWith("#") &&
            !trimmed.startsWith(">") &&
            !Regex("^[-*]\\s+").containsMatchIn(trimmed)
        ) {
            currentBuf.append(' ').append(trimmed)
            optionLineIndices += idx
        } else if (trimmed.isEmpty()) {
            flushCurrent()
        }
    }
    flushCurrent()

    if (candidateBullets.size !in 2..6) {
        return@runCatching ExtractedBracketedChoices(markdown, emptyList())
    }
    val seen = linkedSetOf<String>()
    val parsed = candidateBullets.mapNotNull { (num, text) ->
        val p = parseChoiceOption("[$num] $text", num)
        if (seen.add(p.text.lowercase())) p else null
    }
    if (parsed.size !in 2..6) {
        return@runCatching ExtractedBracketedChoices(markdown, emptyList())
    }
    val cleanedBody = lines
        .filterIndexed { idx, _ -> idx !in optionLineIndices }
        .joinToString("\n")
        .replace(Regex("\n{3,}"), "\n\n")
        .trim()
    ExtractedBracketedChoices(bodyMarkdown = cleanedBody, options = parsed)
}.getOrDefault(ExtractedBracketedChoices(markdown, emptyList()))

fun extractBracketedChoices(markdown: String): List<ParsedChoiceOption> =
    splitBracketedChoices(markdown).options

@Composable
fun InteractiveChoiceCard(
    item: ChatItem.ChoicePrompt,
    onSubmit: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = GravityTheme.colors
    val strings = GravityStrings.current
    val selections = remember(item.id) { mutableStateMapOf<Int, Set<String>>() }
    var customOther by remember(item.id) { mutableStateOf("") }
    var showOtherInput by remember(item.id) { mutableStateOf(false) }
    val submitted = !item.submittedSummary.isNullOrBlank()

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(palette.panelSurface)
            .border(1.dp, if (submitted) palette.okBorder else palette.border, RoundedCornerShape(18.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item.questions.forEachIndexed { qIdx, q ->
            val dedupedOptions = remember(q.options) {
                val seen = linkedSetOf<String>()
                q.options.mapNotNull { raw ->
                    val t = raw.trim()
                    if (t.isNotEmpty() && seen.add(t.lowercase())) t else null
                }
            }
            Text(
                text = q.question,
                fontSize = 14.5.sp,
                lineHeight = 20.sp,
                fontWeight = FontWeight.SemiBold,
                color = palette.textPrimary,
            )
            val chosen = selections[qIdx].orEmpty()
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                dedupedOptions.forEachIndexed { optIdx, opt ->
                    val parsed = remember(opt, optIdx) { parseChoiceOption(opt, optIdx + 1) }
                    val isSelected = chosen.contains(opt)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(if (isSelected) palette.accentContainer else palette.panelElevated)
                            .border(
                                width = if (isSelected) 1.2.dp else 0.75.dp,
                                color = if (isSelected) palette.accentBorder else palette.border.copy(alpha = 0.7f),
                                shape = RoundedCornerShape(16.dp),
                            )
                            .clickable(enabled = !submitted) {
                                selections[qIdx] = if (q.isMultiSelect) {
                                    if (isSelected) chosen - opt else chosen + opt
                                } else {
                                    setOf(opt)
                                }
                            }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(11.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .padding(top = 1.dp)
                                .size(24.dp)
                                .clip(CircleShape)
                                .background(
                                    if (isSelected) palette.accent
                                    else palette.panelSurface,
                                )
                                .border(
                                    width = if (isSelected) 0.dp else 1.dp,
                                    color = if (isSelected) Color.Transparent else palette.border,
                                    shape = CircleShape,
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (isSelected) {
                                Icon(
                                    Icons.Outlined.Check,
                                    contentDescription = null,
                                    tint = palette.bgCanvas,
                                    modifier = Modifier.size(14.dp),
                                )
                            } else {
                                Text(
                                    text = "${parsed.index}",
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = palette.textSecondary,
                                )
                            }
                        }

                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            if (parsed.isRecommended) {
                                Text(
                                    text = if (strings.isVietnamese) "Đề xuất" else "Recommended",
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = palette.onOkContainer,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(99.dp))
                                        .background(palette.okContainer)
                                        .padding(horizontal = 8.dp, vertical = 2.dp),
                                )
                            }
                            Text(
                                text = parsed.text,
                                fontSize = 14.sp,
                                lineHeight = 20.sp,
                                fontWeight = if (isSelected) FontWeight.Medium else FontWeight.Normal,
                                color = if (isSelected) palette.onAccentContainer else palette.textPrimary,
                            )
                        }
                    }
                }
            }
        }

        if (submitted) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(palette.okContainer.copy(alpha = 0.7f))
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Icons.Outlined.CheckCircle, contentDescription = null, tint = palette.ok, modifier = Modifier.size(16.dp))
                Text(
                    text = item.submittedSummary.orEmpty(),
                    fontSize = 12.5.sp,
                    lineHeight = 18.sp,
                    color = palette.onOkContainer,
                )
            }
        } else {
            if (!showOtherInput && customOther.isBlank()) {
                Text(
                    text = if (strings.isVietnamese) "+ Nhập lựa chọn khác..." else "+ Type another response...",
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = palette.textSecondary,
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { showOtherInput = true }
                        .padding(horizontal = 4.dp, vertical = 4.dp),
                )
            } else {
                OutlinedTextField(
                    value = customOther,
                    onValueChange = { customOther = it },
                    placeholder = {
                        Text(
                            if (strings.isVietnamese) "Nhập lựa chọn khác..." else "Enter custom answer...",
                            fontSize = 13.sp,
                        )
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                )
            }
            val hasSelection = selections.values.any { it.isNotEmpty() } || customOther.isNotBlank()
            GravityPrimaryButton(
                onClick = {
                    val summary = buildString {
                        item.questions.forEachIndexed { idx, q ->
                            val picked = selections[idx].orEmpty()
                            if (picked.isNotEmpty()) {
                                if (isNotEmpty()) append("\n")
                                append("${q.question}: ${picked.joinToString(", ")}")
                            }
                        }
                        if (customOther.isNotBlank()) {
                            if (isNotEmpty()) append("\n")
                            append(customOther.trim())
                        }
                    }
                    if (summary.isNotBlank()) onSubmit(summary)
                },
                enabled = hasSelection,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = if (strings.isVietnamese) "Gửi lựa chọn" else "Submit selection",
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

@Composable
fun InlineMarkdownChoiceBar(
    options: List<ParsedChoiceOption>,
    onPick: (ParsedChoiceOption) -> Unit,
    onSubmitCustom: ((String) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    if (options.isEmpty()) return
    val palette = GravityTheme.colors
    val strings = GravityStrings.current
    var selectedIndices by remember(options) { mutableStateOf(setOf<Int>()) }
    var showOtherInput by remember(options) { mutableStateOf(false) }
    var customOther by remember(options) { mutableStateOf("") }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(palette.panelSurface)
            .border(0.75.dp, palette.border, RoundedCornerShape(18.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        options.forEach { opt ->
            val isSelected = selectedIndices.contains(opt.index)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(if (isSelected) palette.accentContainer else palette.panelElevated)
                    .border(
                        width = if (isSelected) 1.2.dp else 0.75.dp,
                        color = if (isSelected) palette.accentBorder else palette.border.copy(alpha = 0.7f),
                        shape = RoundedCornerShape(16.dp),
                    )
                    .clickable {
                        selectedIndices = if (isSelected) selectedIndices - opt.index else selectedIndices + opt.index
                    }
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(11.dp),
            ) {
                Box(
                    modifier = Modifier
                        .padding(top = 1.dp)
                        .size(24.dp)
                        .clip(CircleShape)
                        .background(if (isSelected) palette.accent else palette.panelSurface)
                        .border(
                            width = if (isSelected) 0.dp else 1.dp,
                            color = if (isSelected) Color.Transparent else palette.border,
                            shape = CircleShape,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    if (isSelected) {
                        Icon(
                            Icons.Outlined.Check,
                            contentDescription = null,
                            tint = palette.bgCanvas,
                            modifier = Modifier.size(14.dp),
                        )
                    } else {
                        Text(
                            text = "${opt.index}",
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.textSecondary,
                        )
                    }
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (opt.isRecommended) {
                        Text(
                            text = if (strings.isVietnamese) "Đề xuất" else "Recommended",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.onOkContainer,
                            modifier = Modifier
                                .clip(RoundedCornerShape(99.dp))
                                .background(palette.okContainer)
                                .padding(horizontal = 8.dp, vertical = 2.dp),
                        )
                    }
                    Text(
                        text = opt.text,
                        fontSize = 14.sp,
                        lineHeight = 20.sp,
                        fontWeight = if (isSelected) FontWeight.Medium else FontWeight.Normal,
                        color = if (isSelected) palette.onAccentContainer else palette.textPrimary,
                    )
                }
            }
        }

        if (!showOtherInput && customOther.isBlank()) {
            Text(
                text = if (strings.isVietnamese) "+ Nhập lựa chọn khác..." else "+ Type another response...",
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Medium,
                color = palette.textSecondary,
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .clickable { showOtherInput = true }
                    .padding(horizontal = 4.dp, vertical = 4.dp),
            )
        } else {
            OutlinedTextField(
                value = customOther,
                onValueChange = { customOther = it },
                placeholder = {
                    Text(
                        if (strings.isVietnamese) "Nhập lựa chọn khác..." else "Enter custom answer...",
                        fontSize = 13.sp,
                    )
                },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
            )
        }

        val canSubmit = selectedIndices.isNotEmpty() || customOther.isNotBlank()
        GravityPrimaryButton(
            onClick = {
                val picked = options.filter { selectedIndices.contains(it.index) }
                if (picked.size == 1 && customOther.isBlank()) {
                    onPick(picked.first())
                } else {
                    val combined = buildString {
                        picked.forEach { opt ->
                            if (isNotEmpty()) append("\n")
                            append("[${opt.index}] ${opt.text}")
                        }
                        if (customOther.isNotBlank()) {
                            if (isNotEmpty()) append("\n")
                            append(customOther.trim())
                        }
                    }
                    if (combined.isNotBlank()) {
                        onSubmitCustom?.invoke(combined) ?: picked.firstOrNull()?.let(onPick)
                    }
                }
            },
            enabled = canSubmit,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = if (strings.isVietnamese) "Gửi lựa chọn" else "Submit selection",
                fontSize = 13.5.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

@Composable
fun LivePlanChecklistCard(
    steps: List<PlanStepItem>,
    modifier: Modifier = Modifier,
) {
    if (steps.isEmpty()) return
    val palette = GravityTheme.colors
    var expanded by remember { mutableStateOf(false) }
    val doneCount = steps.count { it.status == "done" }
    val currentStep = steps.firstOrNull { it.status == "in_progress" }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(palette.panelSurface)
            .border(1.dp, palette.border.copy(alpha = 0.65f), RoundedCornerShape(14.dp))
            .clickable { expanded = !expanded }
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (currentStep != null) {
                CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = palette.accent)
            } else {
                Icon(Icons.Outlined.CheckCircle, contentDescription = null, tint = palette.ok, modifier = Modifier.size(15.dp))
            }
            Text(
                text = currentStep?.title ?: "Kế hoạch thực thi",
                fontSize = 12.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = palette.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            SemanticBadge("$doneCount/${steps.size}", SemanticTone.ACCENT)
            Icon(
                imageVector = if (expanded) Icons.Outlined.KeyboardArrowUp else Icons.Outlined.KeyboardArrowDown,
                contentDescription = null,
                tint = palette.textMuted,
                modifier = Modifier.size(18.dp),
            )
        }
        AnimatedVisibility(visible = expanded) {
            Column(verticalArrangement = Arrangement.spacedBy(5.dp), modifier = Modifier.padding(top = 4.dp)) {
                steps.forEach { step ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        when (step.status) {
                            "done" -> Icon(Icons.Outlined.CheckCircle, contentDescription = null, tint = palette.ok, modifier = Modifier.size(14.dp))
                            "in_progress" -> CircularProgressIndicator(modifier = Modifier.size(13.dp), strokeWidth = 1.8.dp, color = palette.accent)
                            else -> Icon(Icons.Outlined.RadioButtonUnchecked, contentDescription = null, tint = palette.textMuted, modifier = Modifier.size(14.dp))
                        }
                        Text(
                            text = step.title,
                            fontSize = 12.sp,
                            color = if (step.status == "done") palette.textMuted else palette.textPrimary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun ResourceCardView(
    item: ChatItem.ResourceCard,
    onOpenFile: (ParsedFileLink) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = GravityTheme.colors
    val parsedFile = remember(item.uri) { parseFileLinkUri(item.uri) }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(palette.panelElevated)
            .border(1.dp, palette.border.copy(alpha = 0.6f), RoundedCornerShape(14.dp))
            .clickable(enabled = parsedFile != null) { parsedFile?.let(onOpenFile) }
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(Icons.Outlined.Description, contentDescription = null, tint = palette.accent, modifier = Modifier.size(16.dp))
            Text(
                text = item.name.ifBlank { item.uri },
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = palette.accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }
        if (item.previewText.isNotBlank()) {
            Text(
                text = item.previewText,
                fontSize = 12.sp,
                fontFamily = FontFamily.Monospace,
                color = palette.textSecondary,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FilePreviewBottomSheet(
    filePath: String,
    content: String?,
    highlightStartLine: Int?,
    highlightEndLine: Int?,
    isLoading: Boolean,
    error: String?,
    onAskAi: (() -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    val palette = GravityTheme.colors
    val clipboard = LocalClipboardManager.current
    val lines = remember(content) { content?.lines().orEmpty() }
    val fileExt = remember(filePath) { filePath.substringAfterLast('.', "").lowercase() }
    val listState = rememberLazyListState()
    val hScrollState = rememberScrollState()

    // Auto-scroll directly to highlighted line range (BUG-18 / EC-41)
    LaunchedEffect(content, highlightStartLine) {
        if (highlightStartLine != null && lines.isNotEmpty()) {
            val targetIdx = (highlightStartLine - 3).coerceIn(0, lines.lastIndex)
            listState.scrollToItem(targetIdx)
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = palette.panelSurface,
        contentColor = palette.textPrimary,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 240.dp, max = 560.dp)
                .navigationBarsPadding()
                .padding(horizontal = 16.dp)
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = filePath.substringAfterLast('/'),
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = buildString {
                            append(filePath)
                            if (highlightStartLine != null) {
                                append(" · L$highlightStartLine")
                                if (highlightEndLine != null && highlightEndLine != highlightStartLine) {
                                    append("-L$highlightEndLine")
                                }
                            }
                        },
                        fontSize = 11.5.sp,
                        fontFamily = FontFamily.Monospace,
                        color = palette.textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                IconButton(onClick = { clipboard.setText(AnnotatedString(filePath)) }) {
                    Icon(Icons.Outlined.ContentCopy, contentDescription = "Copy path", tint = palette.textSecondary, modifier = Modifier.size(18.dp))
                }
            }

            if (onAskAi != null) {
                GravityTonalButton(onClick = { onDismiss(); onAskAi() }) {
                    Text("Hỏi AI về tệp này", fontSize = 12.5.sp)
                }
            }

            when {
                isLoading -> InlineLoadingBanner("Đang tải nội dung tệp...")
                !error.isNullOrBlank() -> Text(text = error, fontSize = 13.sp, color = palette.danger)
                lines.isEmpty() -> Text("Tệp trống.", fontSize = 13.sp, color = palette.textMuted)
                else -> {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .background(palette.codeBg)
                            .border(1.dp, palette.border, RoundedCornerShape(12.dp))
                            .padding(vertical = 8.dp),
                    ) {
                        itemsIndexed(lines) { idx, line ->
                            val lineNo = idx + 1
                            val isHighlighted = highlightStartLine != null &&
                                lineNo >= highlightStartLine &&
                                lineNo <= (highlightEndLine ?: highlightStartLine)
                            val styledLine = remember(line, fileExt, palette) {
                                highlightCodeEnhanced(line, fileExt, palette)
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(if (isHighlighted) palette.accentContainer.copy(alpha = 0.35f) else Color.Transparent)
                                    .padding(horizontal = 10.dp, vertical = 1.dp),
                            ) {
                                Text(
                                    text = lineNo.toString().padStart(4, ' '),
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 11.sp,
                                    color = if (isHighlighted) palette.accent else palette.textMuted,
                                    modifier = Modifier.width(38.dp),
                                )
                                Box(modifier = Modifier.weight(1f).horizontalScroll(hScrollState)) {
                                    Text(
                                        text = styledLine,
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 11.5.sp,
                                        color = palette.textPrimary,
                                        softWrap = false,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun FullscreenContentDialog(
    title: String,
    content: String,
    isCode: Boolean = true,
    onDismiss: () -> Unit,
) {
    val palette = GravityTheme.colors
    val clipboard = LocalClipboardManager.current
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(palette.bgCanvas)
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = title,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = { clipboard.setText(AnnotatedString(content)) }) {
                    Icon(Icons.Outlined.ContentCopy, contentDescription = "Copy", tint = palette.textSecondary)
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Outlined.Close, contentDescription = "Close", tint = palette.textPrimary)
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(14.dp))
                    .background(palette.codeBg)
                    .border(1.dp, palette.border, RoundedCornerShape(14.dp))
                    .verticalScroll(rememberScrollState())
                    .horizontalScroll(rememberScrollState())
                    .padding(12.dp),
            ) {
                Text(
                    text = content,
                    fontFamily = if (isCode) FontFamily.Monospace else FontFamily.Default,
                    fontSize = 12.5.sp,
                    lineHeight = 19.sp,
                    color = palette.textPrimary,
                )
            }
        }
    }
}

private val ANSI_CSI_REGEX = Regex("\u001B\\[([0-9;?]*)([A-Za-z])")

/**
 * Parses ANSI SGR color escape sequences (30-37, 90-97, bold 1, dim 2, reset 0)
 * into a Compose [AnnotatedString] and strips non-SGR control sequences cleanly.
 */
fun parseAnsiAnnotatedString(
    raw: String,
    isDark: Boolean,
    defaultColor: Color,
): AnnotatedString = runCatching {
    buildAnnotatedString {
        if (raw.isEmpty()) return@buildAnnotatedString
        var fg: Color? = null
        var bold = false
        var dim = false

        fun mapSgrColor(code: Int): Color? = when (code) {
            30 -> if (isDark) Color(0xFF6B7280) else Color(0xFF1F2937)
            31 -> if (isDark) Color(0xFFF87171) else Color(0xFFDC2626)
            32 -> if (isDark) Color(0xFF4ADE80) else Color(0xFF16A34A)
            33 -> if (isDark) Color(0xFFFACC15) else Color(0xFFCA8A04)
            34 -> if (isDark) Color(0xFF60A5FA) else Color(0xFF2563EB)
            35 -> if (isDark) Color(0xFFC084FC) else Color(0xFF9333EA)
            36 -> if (isDark) Color(0xFF22D3EE) else Color(0xFF0891B2)
            37 -> if (isDark) Color(0xFFE5E7EB) else Color(0xFF4B5563)
            90 -> Color(0xFF9CA3AF)
            91 -> if (isDark) Color(0xFFFCA5A5) else Color(0xFFEF4444)
            92 -> if (isDark) Color(0xFF86EFAC) else Color(0xFF22C55E)
            93 -> if (isDark) Color(0xFFFDE047) else Color(0xFFEAB308)
            94 -> if (isDark) Color(0xFF93C5FD) else Color(0xFF3B82F6)
            95 -> if (isDark) Color(0xFFD8B4FE) else Color(0xFFA855F7)
            96 -> if (isDark) Color(0xFF67E8F9) else Color(0xFF06B6D4)
            97 -> if (isDark) Color(0xFFFFFFFF) else Color(0xFF111827)
            else -> null
        }

        var cursor = 0
        for (match in ANSI_CSI_REGEX.findAll(raw)) {
            if (match.range.first > cursor) {
                val chunk = raw.substring(cursor, match.range.first)
                val color = (fg ?: defaultColor).let { if (dim) it.copy(alpha = 0.65f) else it }
                val start = length
                append(chunk)
                addStyle(
                    SpanStyle(
                        color = color,
                        fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
                    ),
                    start,
                    length,
                )
            }
            val cmd = match.groupValues[2]
            if (cmd == "m") {
                val params = match.groupValues[1]
                    .split(';')
                    .mapNotNull { it.toIntOrNull() }
                    .ifEmpty { listOf(0) }
                for (code in params) {
                    when (code) {
                        0 -> {
                            fg = null
                            bold = false
                            dim = false
                        }
                        1 -> bold = true
                        2 -> dim = true
                        22 -> {
                            bold = false
                            dim = false
                        }
                        39 -> fg = null
                        in 30..37, in 90..97 -> fg = mapSgrColor(code)
                    }
                }
            }
            cursor = match.range.last + 1
        }
        if (cursor < raw.length) {
            val chunk = raw.substring(cursor)
            val color = (fg ?: defaultColor).let { if (dim) it.copy(alpha = 0.65f) else it }
            val start = length
            append(chunk)
            addStyle(
                SpanStyle(
                    color = color,
                    fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
                ),
                start,
                length,
            )
        }
    }
}.getOrElse { AnnotatedString(raw) }

/**
 * Strips common Markdown syntax to clean readable plain text for "Copy Plain Text".
 */
fun stripMarkdownToPlainText(md: String): String = runCatching {
    if (md.isBlank()) return@runCatching ""
    val out = StringBuilder()
    var inFence = false
    val lines = md.replace("\r\n", "\n").lines()
    for (line in lines) {
        val trimmed = line.trimStart()
        if (trimmed.startsWith("```")) {
            inFence = !inFence
            continue
        }
        if (inFence) {
            out.appendLine(line)
            continue
        }
        // Skip GFM table separator rows like | :--- | ---: |
        if (trimmed.startsWith("|") && trimmed.endsWith("|") &&
            trimmed.replace("|", "").replace(":", "").replace("-", "").trim().isEmpty()
        ) {
            continue
        }
        var clean = line
            .replace(PLAIN_HEADING_REGEX, "")
            .replace(PLAIN_CALLOUT_REGEX, "")
            .replace(PLAIN_QUOTE_REGEX, "")
            .replace(PLAIN_TASK_REGEX, "- ")
            .replace(PLAIN_IMAGE_REGEX, "$1")
            .replace(PLAIN_LINK_REGEX, "$1")
            .replace(PLAIN_BOLD_ITALIC_REGEX, "$1")
            .replace(PLAIN_BOLD_REGEX, "$1")
            .replace(PLAIN_UNDERLINE_BOLD_REGEX, "$1")
            .replace(PLAIN_STRIKE_REGEX, "$1")
            .replace(PLAIN_CODE_REGEX, "$1")
            .replace(PLAIN_ITALIC_REGEX, "$1")
        if (clean.trim().startsWith("|") && clean.trim().endsWith("|")) {
            clean = clean.trim().trim('|').split('|').joinToString("\t") { it.trim() }
        }
        out.appendLine(clean)
    }
    out.toString().trimEnd()
}.getOrDefault(md)

/**
 * Formats turn duration and throughput stats (e.g. "4.2s · 185 ch/s").
 */
fun formatTurnStats(durationMs: Long?, charCount: Int): String? {
    val ms = durationMs ?: return null
    if (ms <= 0L) return null
    val sec = ms / 1000.0
    val timeText = if (sec < 60.0) {
        String.format(java.util.Locale.US, "%.1fs", sec)
    } else {
        val mins = (ms / 60_000L)
        val remSec = ((ms % 60_000L) / 1000L)
        "${mins}m ${remSec}s"
    }
    if (charCount <= 0 || sec < 0.15) return timeText
    val cps = (charCount / sec).toInt()
    return if (cps > 0) "$timeText · $cps ch/s" else timeText
}
