package com.jotrorox.catconvert

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.jotrorox.catconvert.resources.Res
import com.jotrorox.catconvert.resources.already_small
import com.jotrorox.catconvert.resources.animation_lost
import com.jotrorox.catconvert.resources.automatic
import com.jotrorox.catconvert.resources.files_copy
import com.jotrorox.catconvert.resources.format
import com.jotrorox.catconvert.resources.hdr_lost
import com.jotrorox.catconvert.resources.ic_image
import com.jotrorox.catconvert.resources.ic_share
import com.jotrorox.catconvert.resources.large
import com.jotrorox.catconvert.resources.make_smaller
import com.jotrorox.catconvert.resources.make_smaller_batch
import com.jotrorox.catconvert.resources.max_each
import com.jotrorox.catconvert.resources.max_file_size
import com.jotrorox.catconvert.resources.medium
import com.jotrorox.catconvert.resources.mute
import com.jotrorox.catconvert.resources.save_copy
import com.jotrorox.catconvert.resources.saved_copy
import com.jotrorox.catconvert.resources.share
import com.jotrorox.catconvert.resources.small
import com.jotrorox.catconvert.resources.video_size
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun ColumnScope.QuickControls(model: ConverterViewModel, photo: Photo, settings: ConvertSettings) {
    val video = photo.video
    val title = when {
        video != null -> Res.string.video_size
        model.isBatch -> Res.string.max_each
        else -> Res.string.max_file_size
    }
    val label = stringResource(title)
    Panel(label, action = {
        if (video == null) {
            Text(
                sizeLabel(model.quickKilobytes),
                color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.titleMedium,
            )
        }
    }) {
        if (video == null) {
            SizeSlider(label, model.quickKilobytes, model::chooseSize)
        } else {
            SegmentedChoice(
                options = VideoPreset.entries,
                selected = model.videoPreset,
                label = { preset ->
                    stringResource(
                        when (preset) {
                            VideoPreset.SMALL -> Res.string.small
                            VideoPreset.MEDIUM -> Res.string.medium
                            VideoPreset.LARGE -> Res.string.large
                        },
                    )
                },
                onSelect = model::chooseVideoPreset,
            )
        }
        if (video?.hasSound == true) ToggleRow(stringResource(Res.string.mute), settings.video!!.mute, model::setMute)
        if (video?.isHdr == true) Text(stringResource(Res.string.hdr_lost), style = MaterialTheme.typography.bodySmall)
    }
    if (model.quickFormat != null && model.losesAnimation) {
        ErrorText(stringResource(Res.string.animation_lost, settings.format.label))
    }
    val alreadySmall = !model.isConverting && (model.result?.fileSize ?: 0) >= photo.fileSize
    val enabled = model.export == null && (model.isConverting || model.canExport) && !model.conversionFailed
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        ActionButton(
            text = stringResource(Res.string.share),
            onClick = { model.quickExport(share = true) },
            icon = Res.drawable.ic_share,
            enabled = enabled,
        )
        ActionButton(
            text = when {
                model.isBatch -> stringResource(Res.string.make_smaller_batch, model.photos.size)
                alreadySmall -> stringResource(Res.string.save_copy)
                else -> stringResource(Res.string.make_smaller)
            },
            onClick = { model.quickExport(share = false) },
            modifier = Modifier.weight(1f),
            primary = true,
            enabled = enabled,
        )
    }
    val hint = when {
        alreadySmall -> Res.string.already_small
        SaveTarget.LIBRARY in saveTargets -> Res.string.saved_copy
        else -> Res.string.files_copy
    }
    Text(
        text = stringResource(hint),
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        style = MaterialTheme.typography.bodySmall,
    )
}

@Composable
internal fun QuickFormatMenu(model: ConverterViewModel, photo: Photo) {
    var open by rememberSaveable { mutableStateOf(false) }
    val selected = model.quickFormat
    val automatic = stringResource(Res.string.automatic)
    val defaultLabel = if (model.isBatch) automatic else "$automatic · ${photo.automaticFormat.label}"
    val label = stringResource(Res.string.format)
    Box {
        TextAction(
            text = selected?.label ?: label,
            icon = Res.drawable.ic_image,
            modifier = Modifier.semantics { stateDescription = if (selected == null) defaultLabel else label },
            onClick = { open = true },
        )
        Menu(open, onClose = { open = false }) {
            for (format in listOf(null) + ImageFormat.entries.filter { it in writableFormats }) {
                MenuItem(text = format?.label ?: defaultLabel, selected = selected == format) {
                    open = false
                    model.chooseFormat(format)
                }
            }
        }
    }
}
