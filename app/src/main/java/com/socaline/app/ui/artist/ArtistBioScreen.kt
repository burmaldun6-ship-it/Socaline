package com.socaline.app.ui.artist

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.socaline.app.R
import com.socaline.app.SocalineApp
import com.socaline.app.core.network.UrlValidator
import com.socaline.app.core.player.PlayerController
import com.socaline.app.core.soundcloud.SoundCloudClient
import com.socaline.app.core.soundcloud.models.Artist
import com.socaline.app.core.soundcloud.models.Track
import com.socaline.app.core.storage.MediaStorageHelper
import com.socaline.app.ui.components.glass.GlassPanel
import com.socaline.app.ui.components.glass.LocalGlassStyle
import com.socaline.app.ui.theme.ImageTier
import com.socaline.app.ui.theme.LocalImageQuality
import com.socaline.app.ui.theme.withImageQuality
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.BufferedInputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.Locale
import java.util.concurrent.TimeUnit

@Composable
fun ArtistBioScreen(
    artistId: Long,
    scClient: SoundCloudClient,
    playerController: PlayerController,
    onOpenPlaylist: (Long, String) -> Unit,
    onSeeAllTracks: (Long, String) -> Unit,
    onBackClick: () -> Unit
) {
    val cachedArtist = remember(artistId) { scClient.getCachedArtistDetails(artistId) }
    var artist by remember(artistId) { mutableStateOf(cachedArtist) }
    var isLoading by remember(artistId) { mutableStateOf(cachedArtist == null) }
    var hasLoaded by remember(artistId) { mutableStateOf(cachedArtist != null) }
    var retryTrigger by remember(artistId) { mutableIntStateOf(0) }
    var showAvatarDialog by remember(artistId) { mutableStateOf(false) }
    var selectedUrl by remember(artistId) { mutableStateOf<String?>(null) }
    val scheme = MaterialTheme.colorScheme

    LaunchedEffect(artistId, retryTrigger) {
        if (hasLoaded) return@LaunchedEffect
        isLoading = true
        val loaded = scClient.getArtistDetails(artistId)
        artist = loaded
        hasLoaded = loaded != null
        isLoading = false
    }

    val currentArtist = artist
    if (showAvatarDialog && currentArtist?.avatarUrl != null) {
        AvatarViewDialog(
            avatarUrl = currentArtist.avatarUrl,
            artistName = currentArtist.username,
            onDismiss = { showAvatarDialog = false }
        )
    }

    val activeUrl = selectedUrl
    if (activeUrl != null) {
        BioLinkDialog(
            url = activeUrl,
            onDismiss = { selectedUrl = null }
        )
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(scheme.background)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        if (isLoading) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        } else if (artist == null) {
            Box(
                modifier = Modifier.fillMaxSize().clickable { retryTrigger++ },
                contentAlignment = Alignment.Center
            ) {
                Text(stringResource(R.string.artist_not_found), color = scheme.onSurfaceVariant)
            }
        } else {
            val a = artist ?: return@Box
            val visibleTracks = remember(a.topTracks) {
                a.topTracks.take(10)
            }
            val listState = rememberSaveable(artistId, saver = LazyListState.Saver) { LazyListState() }
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = onBackClick) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.cd_back), tint = scheme.onSurface)
                        }
                        Text(
                            text = a.username,
                            color = scheme.onSurface,
                            style = MaterialTheme.typography.titleMedium,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(modifier = Modifier.width(48.dp))
                    }
                }

                item {
                    Spacer(modifier = Modifier.height(16.dp))
                    val glass = LocalGlassStyle.current
                    val ringBrush = remember(glass.highlight) {
                        Brush.sweepGradient(
                            0f to glass.highlight,
                            0.25f to glass.highlight.copy(alpha = 0.15f),
                            0.6f to glass.highlight.copy(alpha = 0.45f),
                            1f to glass.highlight,
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(190.dp)
                            .clip(CircleShape)
                            .border(2.dp, ringBrush, CircleShape)
                            .clickable(enabled = !a.avatarUrl.isNullOrBlank()) { showAvatarDialog = true },
                        contentAlignment = Alignment.Center
                    ) {
                        AsyncImage(
                            model = a.avatarUrl,
                            contentDescription = a.username,
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop
                        )
                    }
                    Spacer(modifier = Modifier.height(28.dp))
                }

                item {
                    val desc = a.description
                    if (!desc.isNullOrEmpty()) {
                        val bioText = remember(desc) {
                            buildBioAnnotatedString(desc) { url -> selectedUrl = url }
                        }
                        Text(
                            text = bioText,
                            color = scheme.onSurface,
                            style = MaterialTheme.typography.bodyMedium,
                            textAlign = TextAlign.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 32.dp)
                        )
                        Spacer(modifier = Modifier.height(18.dp))
                    }
                }

                item {
                    Text(
                        text = stringResource(R.string.followers_count, formatFollowers(a.followersCount)),
                        color = scheme.onSurface,
                        style = MaterialTheme.typography.titleSmall,
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(26.dp))
                }

                item {
                    val latest = a.latestRelease
                    val albumId = a.latestAlbumId
                    val bannerLabel: Int
                    val bannerArtwork: String?
                    val bannerTitle: String
                    val bannerClick: () -> Unit
                    if (latest != null) {
                        bannerLabel = R.string.listen_new_signal
                        bannerArtwork = latest.artworkUrl ?: a.avatarUrl
                        bannerTitle = latest.title
                        bannerClick = { playerController.playTrack(latest, a.topTracks) }
                    } else if (albumId != null) {
                        bannerLabel = R.string.listen_new_album
                        bannerArtwork = a.latestAlbumArtworkUrl ?: a.avatarUrl
                        bannerTitle = a.latestAlbumTitle ?: ""
                        bannerClick = { onOpenPlaylist(albumId, bannerTitle) }
                    } else {
                        bannerLabel = 0
                        bannerArtwork = null
                        bannerTitle = ""
                        bannerClick = {}
                    }
                    if (bannerLabel != 0) {
                        GlassPanel(
                            shape = RoundedCornerShape(18.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp)
                                .clickable(onClick = bannerClick),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                AsyncImage(
                                    model = bannerArtwork,
                                    contentDescription = bannerTitle,
                                    modifier = Modifier
                                        .size(54.dp)
                                        .clip(RoundedCornerShape(10.dp)),
                                    contentScale = ContentScale.Crop
                                )
                                Spacer(modifier = Modifier.width(14.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = stringResource(bannerLabel),
                                        color = scheme.onSurface,
                                        style = MaterialTheme.typography.titleSmall
                                    )
                                    Text(
                                        text = bannerTitle,
                                        color = scheme.onSurfaceVariant,
                                        style = MaterialTheme.typography.bodySmall,
                                        maxLines = 1
                                    )
                                }
                                Icon(Icons.Default.ChevronRight, contentDescription = stringResource(R.string.cd_go), tint = scheme.onSurfaceVariant)
                            }
                        }
                        Spacer(modifier = Modifier.height(30.dp))
                    }
                }

                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = stringResource(R.string.top_tracks),
                            color = scheme.onSurface,
                            style = MaterialTheme.typography.titleLarge
                        )
                        if (a.topTracks.size > 10) {
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(20.dp))
                                    .clickable { onSeeAllTracks(a.id, a.username) },
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                GlassPanel(shape = RoundedCornerShape(20.dp)) {
                                    Text(
                                        text = stringResource(R.string.see_all),
                                        color = scheme.onSurface,
                                        style = MaterialTheme.typography.labelMedium,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                    )
                                }
                                Spacer(modifier = Modifier.width(4.dp))
                                Icon(Icons.Default.ChevronRight, contentDescription = null, tint = scheme.onSurface, modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(14.dp))
                }

                items(visibleTracks, key = { it.id }) { track ->
                    TrackRowItem(
                        track = track,
                        onClick = { playerController.playTrack(track, visibleTracks) }
                    )
                }

                item {
                    Spacer(modifier = Modifier.height(180.dp))
                }
            }
        }
    }
}

@Composable
fun TrackRowItem(track: Track, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        AsyncImage(
            model = track.artworkUrl?.withImageQuality(LocalImageQuality.current, ImageTier.ROW),
            contentDescription = track.title,
            modifier = Modifier
                .size(48.dp)
                .clip(RoundedCornerShape(10.dp)),
            contentScale = ContentScale.Crop
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = track.title,
                color = scheme.onSurface,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1
            )
            Text(
                text = track.artist,
                color = scheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1
            )
        }
    }
}

@Composable
fun AvatarViewDialog(avatarUrl: String, artistName: String, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val scheme = MaterialTheme.colorScheme

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = scheme.surfaceContainerHigh,
            modifier = Modifier.padding(16.dp)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = artistName,
                    color = scheme.onSurface,
                    style = MaterialTheme.typography.titleMedium
                )
                Spacer(modifier = Modifier.height(14.dp))
                AsyncImage(
                    model = avatarUrl,
                    contentDescription = artistName,
                    modifier = Modifier
                        .size(260.dp)
                        .clip(RoundedCornerShape(16.dp)),
                    contentScale = ContentScale.Crop
                )
                Spacer(modifier = Modifier.height(16.dp))
                Button(
                    onClick = {
                        scope.launch { downloadImageToStorage(context, avatarUrl, artistName) }
                    },
                    shape = MaterialTheme.shapes.large
                ) {
                    Text(stringResource(R.string.download_avatar))
                }
            }
        }
    }
}

private const val MAX_AVATAR_BYTES = 10L * 1024 * 1024

private val imageHttpClient: OkHttpClient by lazy {
    SocalineApp.sharedHttpClient.newBuilder()
        .callTimeout(120, TimeUnit.SECONDS)
        .build()
}

suspend fun downloadImageToStorage(context: Context, url: String, artistName: String) =
    withContext(Dispatchers.IO) {
        val appContext = context.applicationContext
        var saved = false
        try {
            val safeUrl = UrlValidator.parseHttpsUrl(url) ?: return@withContext
            val safeArtist = MediaStorageHelper.sanitizeFileName(artistName, fallback = "artist", maxLength = 64)
            val picturesRoot = MediaStorageHelper.externalPublicDir(Environment.DIRECTORY_PICTURES)
                ?: File(appContext.filesDir, "Pictures")
            val targetDir = File(picturesRoot, "Socaline")

            val req = Request.Builder().url(safeUrl).build()
            imageHttpClient.newCall(req).execute().use { resp ->
                val body = if (resp.isSuccessful) resp.body else null
                val contentType = resp.header("Content-Type") ?: ""
                if (body != null && contentType.startsWith("image/", ignoreCase = true) &&
                    body.contentLength() <= MAX_AVATAR_BYTES
                ) {
                    val input = BufferedInputStream(body.byteStream())
                    val magic = ByteArray(8)
                    input.mark(8)
                    var read = 0
                    while (read < 8) {
                        val n = input.read(magic, read, 8 - read)
                        if (n == -1) break
                        read += n
                    }
                    input.reset()
                    val format = detectImageFormat(magic, read)
                    if (format != null) {
                        val displayName = "${safeArtist}_avatar.${format.first}"
                        val actualName = MediaStorageHelper.saveStream(
                            context = appContext,
                            collection = MediaStorageHelper.MediaCollection.IMAGE,
                            targetDir = targetDir,
                            displayName = displayName,
                            mimeType = format.second,
                            input = input,
                            writer = { stream, output -> copyCapped(stream, output) }
                        )
                        saved = actualName != null
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            saved = false
        }
        val message = if (saved) R.string.toast_avatar_saved else R.string.toast_avatar_failed
        withContext(Dispatchers.Main) {
            Toast.makeText(appContext, appContext.getString(message), Toast.LENGTH_SHORT).show()
        }
    }

private fun detectImageFormat(magic: ByteArray, size: Int): Pair<String, String>? {
    val jpeg = size >= 3 &&
        (magic[0].toInt() and 0xFF) == 0xFF &&
        (magic[1].toInt() and 0xFF) == 0xD8 &&
        (magic[2].toInt() and 0xFF) == 0xFF
    if (jpeg) return "jpg" to "image/jpeg"
    val png = size >= 8 &&
        (magic[0].toInt() and 0xFF) == 0x89 &&
        magic[1] == 0x50.toByte() &&
        magic[2] == 0x4E.toByte() &&
        magic[3] == 0x47.toByte() &&
        magic[4] == 0x0D.toByte() &&
        magic[5] == 0x0A.toByte() &&
        magic[6] == 0x1A.toByte() &&
        magic[7] == 0x0A.toByte()
    if (png) return "png" to "image/png"
    return null
}

private fun copyCapped(input: InputStream, output: OutputStream): Boolean {
    val buffer = ByteArray(8192)
    var written = 0L
    var read: Int
    while (input.read(buffer).also { read = it } != -1) {
        if (written + read > MAX_AVATAR_BYTES) return false
        output.write(buffer, 0, read)
        written += read
    }
    return true
}

fun formatFollowers(count: Long): String {
    return when {
        count >= 1_000_000 -> String.format(Locale.ROOT, "%.1fM", count / 1_000_000.0)
        count >= 1_000 -> String.format(Locale.ROOT, "%.1fK", count / 1_000.0)
        else -> count.toString()
    }
}

private val BioUrlRegex = Regex("""(?i)\b(?:https?://|www\.)[^\s<>()"\[\]]+""")
private val BioLinkBlue = Color(0xFF4DA6FF)

private fun buildBioAnnotatedString(
    text: String,
    onLinkClick: (String) -> Unit
): AnnotatedString = buildAnnotatedString {
    var cursor = 0
    for (match in BioUrlRegex.findAll(text)) {
        val raw = match.value
        val trimmed = raw.trimEnd('.', ',', ';', ':', '!', '?', ')')
        val start = match.range.first
        val end = start + trimmed.length
        if (start > cursor) {
            append(text.substring(cursor, start))
        }
        val resolved = if (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        ) trimmed else "https://$trimmed"
        withLink(
            LinkAnnotation.Clickable(
                tag = resolved,
                styles = TextLinkStyles(style = SpanStyle(color = BioLinkBlue)),
                linkInteractionListener = { onLinkClick(resolved) }
            )
        ) {
            append(trimmed)
        }
        cursor = end
    }
    if (cursor < text.length) {
        append(text.substring(cursor))
    }
}

@Composable
private fun BioLinkDialog(
    url: String,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scheme = MaterialTheme.colorScheme
    val copiedMsg = stringResource(R.string.toast_link_copied)

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss
                ),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = Color(0xFF16181C),
                tonalElevation = 6.dp,
                modifier = Modifier
                    .padding(horizontal = 32.dp)
                    .fillMaxWidth()
                    .widthIn(max = 340.dp)
                    .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(20.dp))
                    .pointerInput(Unit) {}
            ) {
                Column(
                    modifier = Modifier.padding(16.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(0xFF252830))
                            .padding(horizontal = 14.dp, vertical = 12.dp)
                    ) {
                        Text(
                            text = url,
                            color = scheme.onSurface,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 4,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(
                            onClick = {
                                clipboard.setText(AnnotatedString(url))
                                Toast.makeText(context, copiedMsg, Toast.LENGTH_SHORT).show()
                                onDismiss()
                            }
                        ) {
                            Text(
                                text = stringResource(R.string.link_copy),
                                color = scheme.onSurface
                            )
                        }
                        val noBrowserMsg = stringResource(R.string.toast_no_browser)
                        TextButton(
                            onClick = {
                                runCatching {
                                    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    }
                                    context.startActivity(intent)
                                }.onFailure {
                                    Toast.makeText(context, noBrowserMsg, Toast.LENGTH_SHORT).show()
                                }
                                onDismiss()
                            }
                        ) {
                            Text(
                                text = stringResource(R.string.link_open),
                                color = BioLinkBlue
                            )
                        }
                    }
                }
            }
        }
    }
}
