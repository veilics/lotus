package com.dn0ne.player.app.presentation.components.stats

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.allowHardware
import com.dn0ne.player.R
import com.dn0ne.player.app.domain.stats.WrappedData
import com.dn0ne.player.app.domain.track.Track
import com.dn0ne.player.app.presentation.components.snackbar.SnackbarController
import com.dn0ne.player.app.presentation.components.snackbar.SnackbarEvent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * A 9:16 "Wrapped" card for the year that can be shared or saved as an image.
 */
@Composable
fun WrappedDialog(
    data: WrappedData,
    tracksByUri: Map<String, Track>,
    onDismissRequest: () -> Unit,
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val graphicsLayer = rememberGraphicsLayer()

    Dialog(
        onDismissRequest = onDismissRequest,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = .6f))
                .safeDrawingPadding()
                .padding(16.dp)
        ) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                IconButton(onClick = onDismissRequest) {
                    Icon(Icons.Rounded.Close, contentDescription = null, tint = Color.White)
                }
            }

            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                WrappedCard(
                    data = data,
                    tracksByUri = tracksByUri,
                    modifier = Modifier
                        .aspectRatio(9f / 16f, matchHeightConstraintsFirst = true)
                        .clip(RoundedCornerShape(28.dp))
                        .drawWithContent {
                            graphicsLayer.record { this@drawWithContent.drawContent() }
                            drawLayer(graphicsLayer)
                        }
                )
            }

            Spacer(Modifier.height(16.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(onClick = {
                    coroutineScope.launch {
                        val bitmap = graphicsLayer.toImageBitmap().asAndroidBitmap()
                        shareImage(context, bitmap, data.year)
                    }
                }) {
                    Icon(Icons.Rounded.Share, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(context.resources.getString(R.string.share))
                }

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    FilledTonalButton(onClick = {
                        coroutineScope.launch {
                            val bitmap = graphicsLayer.toImageBitmap().asAndroidBitmap()
                            val saved = saveToPictures(context, bitmap, data.year)
                            SnackbarController.sendEvent(
                                SnackbarEvent(
                                    message = if (saved) R.string.wrapped_saved
                                    else R.string.unknown_error_occurred
                                )
                            )
                        }
                    }) {
                        Icon(Icons.Rounded.Download, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(context.resources.getString(R.string.save))
                    }
                }
            }
        }
    }
}

@Composable
private fun WrappedCard(
    data: WrappedData,
    tracksByUri: Map<String, Track>,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val onCard = colors.onPrimaryContainer

    Column(
        modifier = modifier
            .background(
                Brush.linearGradient(
                    listOf(colors.primaryContainer, colors.tertiaryContainer, colors.surface)
                )
            )
            .padding(24.dp)
    ) {
        Text(
            text = context.resources.getString(R.string.wrapped_title),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Medium,
            color = onCard.copy(alpha = .8f)
        )
        Text(
            text = data.year.toString(),
            fontSize = 64.sp,
            lineHeight = 64.sp,
            fontWeight = FontWeight.Black,
            color = onCard
        )

        Spacer(Modifier.height(16.dp))

        Text(
            text = "%,d".format(data.minutes),
            fontSize = 44.sp,
            lineHeight = 46.sp,
            fontWeight = FontWeight.Black,
            color = colors.primary
        )
        Text(
            text = context.resources.getString(R.string.wrapped_minutes),
            style = MaterialTheme.typography.titleMedium,
            color = onCard
        )

        Spacer(Modifier.height(20.dp))

        data.topArtists.firstOrNull()?.let { (artist, minutes) ->
            Text(
                text = context.resources.getString(R.string.wrapped_top_artist),
                style = MaterialTheme.typography.labelLarge,
                color = onCard.copy(alpha = .7f)
            )
            Text(
                text = artist,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = onCard,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = context.resources.getString(R.string.wrapped_artist_minutes, minutes),
                style = MaterialTheme.typography.bodyMedium,
                color = onCard.copy(alpha = .7f)
            )
            Spacer(Modifier.height(20.dp))
        }

        Text(
            text = context.resources.getString(R.string.wrapped_top_songs),
            style = MaterialTheme.typography.labelLarge,
            color = onCard.copy(alpha = .7f)
        )
        Spacer(Modifier.height(8.dp))

        if (data.topTracks.isEmpty()) {
            Text(
                text = context.resources.getString(R.string.wrapped_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = onCard
            )
        }

        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.weight(1f, fill = false)
        ) {
            data.topTracks.forEachIndexed { index, (uri, plays) ->
                val track = tracksByUri[uri]
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "${index + 1}",
                        fontWeight = FontWeight.Black,
                        fontSize = 18.sp,
                        color = colors.primary,
                        modifier = Modifier.width(22.dp)
                    )
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(colors.surfaceContainerHighest)
                    ) {
                        Icon(Icons.Rounded.MusicNote, null, tint = onCard, modifier = Modifier.size(18.dp))
                        if (track != null) {
                            AsyncImage(
                                // Software bitmaps so the card can be saved as an image
                                model = ImageRequest.Builder(context)
                                    .data(track.coverArtUri)
                                    .allowHardware(false)
                                    .build(),
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = track?.title ?: context.resources.getString(R.string.unknown_title),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = onCard,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = track?.artist ?: context.resources.getString(R.string.unknown_artist),
                            style = MaterialTheme.typography.bodySmall,
                            color = onCard.copy(alpha = .7f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        text = "×$plays",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = onCard.copy(alpha = .8f)
                    )
                }
            }
        }

        Spacer(Modifier.weight(1f))

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            StatChip(
                icon = Icons.Rounded.MusicNote,
                value = data.distinctTracks.toString(),
                label = context.resources.getString(R.string.wrapped_songs),
                modifier = Modifier.weight(1f)
            )
            StatChip(
                icon = Icons.Rounded.LocalFireDepartment,
                value = data.bestStreak.toString(),
                label = context.resources.getString(R.string.wrapped_best_streak),
                modifier = Modifier.weight(1f)
            )
            StatChip(
                icon = Icons.Rounded.AutoAwesome,
                value = data.unlocks.toString(),
                label = context.resources.getString(R.string.wrapped_unlocked),
                modifier = Modifier.weight(1f)
            )
        }

        Spacer(Modifier.height(16.dp))
        Text(
            text = "Lotus",
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = onCard.copy(alpha = .6f),
            modifier = Modifier.align(Alignment.CenterHorizontally)
        )
    }
}

@Composable
private fun StatChip(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    value: String,
    label: String,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .clip(RoundedCornerShape(20.dp))
            .background(colors.surface.copy(alpha = .55f))
            .padding(vertical = 12.dp, horizontal = 6.dp)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(28.dp)
                .clip(CircleShape)
                .background(colors.primary)
        ) {
            Icon(icon, null, tint = colors.onPrimary, modifier = Modifier.size(16.dp))
        }
        Spacer(Modifier.height(6.dp))
        Text(value, fontWeight = FontWeight.Black, fontSize = 20.sp, color = colors.onSurface)
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = colors.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

private suspend fun shareImage(context: Context, bitmap: Bitmap, year: Int) {
    val uri: Uri = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "shared").apply { mkdirs() }
        val file = File(dir, "lotus-wrapped-$year.png")
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    }
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "image/png"
        putExtra(Intent.EXTRA_STREAM, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(intent, null))
}

private suspend fun saveToPictures(context: Context, bitmap: Bitmap, year: Int): Boolean =
    withContext(Dispatchers.IO) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return@withContext false
        runCatching {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, "lotus-wrapped-$year-${System.currentTimeMillis()}.png")
                put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Lotus")
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: return@runCatching false
            resolver.openOutputStream(uri)?.use {
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
            } != null
        }.getOrDefault(false)
    }
