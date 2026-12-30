package dev.jotrorox.catconvert

import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.jotrorox.catconvert.resources.Res
import dev.jotrorox.catconvert.resources.add_metadata
import dev.jotrorox.catconvert.resources.advanced
import dev.jotrorox.catconvert.resources.anamorphic
import dev.jotrorox.catconvert.resources.animation_lost
import dev.jotrorox.catconvert.resources.batch_hint
import dev.jotrorox.catconvert.resources.bit_depth
import dev.jotrorox.catconvert.resources.bit_depth_value
import dev.jotrorox.catconvert.resources.cancel
import dev.jotrorox.catconvert.resources.close
import dev.jotrorox.catconvert.resources.codec_h264
import dev.jotrorox.catconvert.resources.codec_hevc
import dev.jotrorox.catconvert.resources.compression
import dev.jotrorox.catconvert.resources.converting
import dev.jotrorox.catconvert.resources.crop
import dev.jotrorox.catconvert.resources.effort
import dev.jotrorox.catconvert.resources.effort_fast
import dev.jotrorox.catconvert.resources.effort_fixed
import dev.jotrorox.catconvert.resources.effort_fixed_hint
import dev.jotrorox.catconvert.resources.effort_hint
import dev.jotrorox.catconvert.resources.effort_maximum
import dev.jotrorox.catconvert.resources.effort_normal
import dev.jotrorox.catconvert.resources.effort_thorough
import dev.jotrorox.catconvert.resources.encoder
import dev.jotrorox.catconvert.resources.error_convert
import dev.jotrorox.catconvert.resources.error_quick
import dev.jotrorox.catconvert.resources.exporting
import dev.jotrorox.catconvert.resources.filename
import dev.jotrorox.catconvert.resources.format
import dev.jotrorox.catconvert.resources.frame_rate
import dev.jotrorox.catconvert.resources.frame_rate_value
import dev.jotrorox.catconvert.resources.height
import dev.jotrorox.catconvert.resources.ic_add
import dev.jotrorox.catconvert.resources.ic_close
import dev.jotrorox.catconvert.resources.ic_crop
import dev.jotrorox.catconvert.resources.ic_remove
import dev.jotrorox.catconvert.resources.ic_share
import dev.jotrorox.catconvert.resources.ic_sliders
import dev.jotrorox.catconvert.resources.invalid_scale
import dev.jotrorox.catconvert.resources.invalid_size
import dev.jotrorox.catconvert.resources.keep_location
import dev.jotrorox.catconvert.resources.keep_metadata
import dev.jotrorox.catconvert.resources.location_kept
import dev.jotrorox.catconvert.resources.location_removed
import dev.jotrorox.catconvert.resources.location_removed_batch
import dev.jotrorox.catconvert.resources.location_removed_video
import dev.jotrorox.catconvert.resources.lossless
import dev.jotrorox.catconvert.resources.lossy
import dev.jotrorox.catconvert.resources.metadata
import dev.jotrorox.catconvert.resources.name_pattern
import dev.jotrorox.catconvert.resources.no_metadata
import dev.jotrorox.catconvert.resources.not_available
import dev.jotrorox.catconvert.resources.original_size
import dev.jotrorox.catconvert.resources.part_date
import dev.jotrorox.catconvert.resources.part_name
import dev.jotrorox.catconvert.resources.part_number
import dev.jotrorox.catconvert.resources.pixel_size
import dev.jotrorox.catconvert.resources.quality
import dev.jotrorox.catconvert.resources.remove_entry
import dev.jotrorox.catconvert.resources.resolution
import dev.jotrorox.catconvert.resources.save
import dev.jotrorox.catconvert.resources.save_all
import dev.jotrorox.catconvert.resources.save_custom
import dev.jotrorox.catconvert.resources.save_custom_hint
import dev.jotrorox.catconvert.resources.save_library
import dev.jotrorox.catconvert.resources.save_library_hint
import dev.jotrorox.catconvert.resources.save_to
import dev.jotrorox.catconvert.resources.scale
import dev.jotrorox.catconvert.resources.scale_presets
import dev.jotrorox.catconvert.resources.scaling_method
import dev.jotrorox.catconvert.resources.share
import dev.jotrorox.catconvert.resources.size_result
import dev.jotrorox.catconvert.resources.stretch
import dev.jotrorox.catconvert.resources.stretch_hint
import dev.jotrorox.catconvert.resources.tag_convert_time
import dev.jotrorox.catconvert.resources.tag_custom
import dev.jotrorox.catconvert.resources.tag_date_time
import dev.jotrorox.catconvert.resources.tag_filename
import dev.jotrorox.catconvert.resources.tag_lens
import dev.jotrorox.catconvert.resources.this_image
import dev.jotrorox.catconvert.resources.use_pattern
import dev.jotrorox.catconvert.resources.width
import kotlin.math.roundToInt
import org.jetbrains.compose.resources.stringResource

@Composable
fun ConverterScreen(model: ConverterViewModel) {
    val photo = model.photo ?: return
    val settings = model.settings ?: return
    // Kept here so that the page is where it was after an export.
    val scrollState = rememberScrollState()
    val exporting = model.exporting
    val info = photo.video
    if (exporting != null && (model.isBatch || info != null || model.isBeginner)) {
        return ExportProgress(exporting, model.isLongExport, model::cancelExport)
    }

    Page(scrollState) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = photo.name,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.MiddleEllipsis,
                style = MaterialTheme.typography.titleMedium,
            )
            IconAction(Res.drawable.ic_close, stringResource(Res.string.close), model::close)
        }
        if (model.isBatch) PhotoStrip(model.photos, photo, model::select)
        ComparePreview(
            original = model.original,
            placeholder = model.videoPreview ?: photo.thumbnail,
            fileSize = photo.fileSize,
            result = model.result,
            isConverting = model.isConverting,
            clip = model.clip,
            onZoom = { model.isComparing = model.original != null },
        )
        if (model.conversionFailed) {
            ErrorText(stringResource(if (model.isBeginner) Res.string.error_quick else Res.string.error_convert))
        }
        if (model.isBeginner) QuickControls(model, photo, settings)

        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        ) {
            TextAction(
                text = stringResource(Res.string.crop),
                onClick = model::startCrop,
                icon = Res.drawable.ic_crop,
                enabled = model.original != null,
            )
            if (model.isBeginner && info == null) QuickFormatMenu(model, photo)
        }

        if (model.isBeginner) return@Page

        if (model.isBatch) {
            Text(
                text = stringResource(Res.string.batch_hint),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        OutputDetails(model, photo, settings)
        if (info != null && settings.video != null) VideoPanel(model, info, settings.video)
        FormatPanel(settings, model.losesAnimation, model.hasEffort, model::update)
        if (model.isBatch) ScalePanel(model, settings) else ResolutionPanel(settings, model)
        MetadataPanel(settings, model, model::update)
        FilePanel(model, photo, settings.extension)
        if (saveTargets.size > 1) SaveTargetPanel(model.saveTarget, onSelect = { model.saveTarget = it })

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ActionButton(
                text = stringResource(Res.string.share),
                onClick = { model.startExport(null) },
                icon = Res.drawable.ic_share,
                enabled = model.canExport,
            )
            ActionButton(
                text = when {
                    model.isBatch -> stringResource(Res.string.save_all, model.photos.size)
                    else -> stringResource(Res.string.save)
                },
                onClick = { model.startExport(model.saveTarget) },
                modifier = Modifier.weight(1f),
                primary = true,
                enabled = model.canExport,
            )
        }
    }
}

@Composable
private fun ExportProgress(progress: Progress, isLong: Boolean, onCancel: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().aboveTabBar().padding(horizontal = 40.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterVertically),
    ) {
        if (isLong) ProgressPermission()
        if (!isLong) {
            Spinner()
            Text(stringResource(Res.string.converting), style = MaterialTheme.typography.titleMedium)
            TextAction(stringResource(Res.string.cancel), onCancel)
            return@Column
        }
        val percent = "${(progress.fraction * 100).toInt()} %"
        Text(
            text = when (progress.total) {
                1 -> "${stringResource(Res.string.converting)} · $percent"
                else -> stringResource(Res.string.exporting, progress.current, progress.total)
            },
            style = MaterialTheme.typography.titleMedium,
        )
        ProgressBar(
            progress = progress.fraction,
            modifier = Modifier.widthIn(max = 400.dp).fillMaxWidth(),
        )
        TextAction(stringResource(Res.string.cancel), onCancel)
    }
}

@Composable
private fun PhotoStrip(photos: List<Photo>, selected: Photo, onSelect: (Photo) -> Unit) {
    LazyRow(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(photos, key = { it.id }) { photo ->
            val isSelected = photo.id == selected.id
            val shape = RoundedCornerShape(12.dp)
            val color = if (isSelected) MaterialTheme.colorScheme.primary else Color.Transparent
            Image(
                bitmap = photo.thumbnail,
                contentDescription = photo.name,
                modifier = Modifier
                    .size(60.dp)
                    .clip(shape)
                    .border(3.dp, color, shape)
                    .selectable(isSelected, role = Role.Tab) { onSelect(photo) },
                contentScale = ContentScale.Crop,
            )
        }
    }
}

@Composable
private fun FormatPanel(
    settings: ConvertSettings,
    losesAnimation: Boolean,
    hasEffort: Boolean,
    onChange: (ConvertSettings) -> Unit,
) = Panel {
    var formatsOpen by rememberSaveable { mutableStateOf(false) }
    var advancedOpen by rememberSaveable { mutableStateOf(true) }
    var qualityOpen by rememberSaveable { mutableStateOf(false) }
    val canBeLossless = !settings.writesVideo && settings.format in losslessFormats
    val isLossless = settings.isLossless

    val video = settings.video
    if (video != null && settings.writesVideo) CodecField(video) { onChange(settings.copy(video = it)) }
    if (!settings.writesVideo) SelectField(
        label = stringResource(Res.string.format),
        value = settings.format.label,
        options = ImageFormat.entries.filter { it.animated || video?.output != VideoOutput.ANIMATION }.map { format ->
            val available = format in writableFormats
            Option(
                label = format.label,
                hint = if (available) null else stringResource(Res.string.not_available),
                enabled = available,
                onSelect = { onChange(settings.copy(format = format)) },
            )
        },
        expanded = formatsOpen,
        onExpandedChange = { formatsOpen = it },
        modifier = Modifier.fillMaxWidth(),
    )
    if (losesAnimation) {
        Text(
            text = stringResource(Res.string.animation_lost, settings.format.label),
            color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodySmall,
        )
    }

    if (video?.output == VideoOutput.ANIMATION) FrameRateField(video) { onChange(settings.copy(video = it)) }

    CompressionSlider(settings, onChange)

    Expandable(stringResource(Res.string.advanced), advancedOpen, { advancedOpen = it }) {
        InfoRow(stringResource(Res.string.encoder), if (settings.writesVideo) videoEncoderName else encoderName(settings.format))
        InfoRow(stringResource(Res.string.bit_depth), stringResource(Res.string.bit_depth_value))
        val quality = stringResource(Res.string.quality)
        val value = stringResource(if (isLossless) Res.string.lossless else Res.string.lossy)
        if (canBeLossless) {
            SelectField(
                label = quality,
                value = value,
                options = listOf(
                    Option(stringResource(Res.string.lossy)) { onChange(settings.copy(lossless = false)) },
                    Option(stringResource(Res.string.lossless)) { onChange(settings.copy(lossless = true)) },
                ),
                expanded = qualityOpen,
                onExpandedChange = { qualityOpen = it },
                modifier = Modifier.fillMaxWidth(),
            )
        } else {
            InfoRow(quality, value)
        }
        EffortSlider(settings, hasEffort, onChange)
    }
}

@Composable
private fun EffortSlider(settings: ConvertSettings, enabled: Boolean, onChange: (ConvertSettings) -> Unit) = Column {
    val label = stringResource(Res.string.effort)
    val names = Effort.entries.map { effort ->
        stringResource(
            when (effort) {
                Effort.FAST -> Res.string.effort_fast
                Effort.NORMAL -> Res.string.effort_normal
                Effort.THOROUGH -> Res.string.effort_thorough
                Effort.MAXIMUM -> Res.string.effort_maximum
            },
        )
    }
    val value = names[settings.effort.ordinal]
    val haptics = LocalHapticFeedback.current
    InfoRow(label, if (enabled) value else stringResource(Res.string.effort_fixed))
    ValueSlider(
        value = settings.effort.ordinal.toFloat(),
        onValueChange = {
            val effort = Effort.entries[it.roundToInt()]
            if (effort != settings.effort) {
                haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                onChange(settings.copy(effort = effort))
            }
        },
        range = 0f..Effort.entries.lastIndex.toFloat(),
        modifier = Modifier.semantics {
            contentDescription = label
            stateDescription = value
        },
        enabled = enabled,
        steps = Effort.entries.size - 2,
    )
    Text(
        text = if (enabled) {
            stringResource(Res.string.effort_hint)
        } else {
            stringResource(Res.string.effort_fixed_hint, if (settings.writesVideo) "MP4" else settings.format.label)
        },
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodySmall,
    )
}

@Composable
private fun CodecField(video: VideoSettings, onChange: (VideoSettings) -> Unit) {
    var isOpen by rememberSaveable { mutableStateOf(false) }
    SelectField(
        label = stringResource(Res.string.format),
        value = "MP4, ${video.codec.label}",
        options = VideoCodec.entries.map { codec ->
            val available = codec in writableCodecs
            val hint = when {
                !available -> Res.string.not_available
                codec == VideoCodec.H264 -> Res.string.codec_h264
                else -> Res.string.codec_hevc
            }
            Option("MP4, ${codec.label}", stringResource(hint), available) { onChange(video.copy(codec = codec)) }
        },
        expanded = isOpen,
        onExpandedChange = { isOpen = it },
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun FrameRateField(video: VideoSettings, onChange: (VideoSettings) -> Unit) {
    var isOpen by rememberSaveable { mutableStateOf(false) }
    SelectField(
        label = stringResource(Res.string.frame_rate),
        value = stringResource(Res.string.frame_rate_value, video.frameRate),
        options = listOf(5, 10, 15, 20, 25).map { rate ->
            Option(stringResource(Res.string.frame_rate_value, rate)) { onChange(video.copy(frameRate = rate)) }
        },
        expanded = isOpen,
        onExpandedChange = { isOpen = it },
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
internal fun CompressionSlider(settings: ConvertSettings, onChange: (ConvertSettings) -> Unit) = Column {
    val label = stringResource(Res.string.compression)
    InfoRow(label, if (settings.isLossless) stringResource(Res.string.lossless) else "${settings.compression} %")
    ValueSlider(
        value = settings.compression.toFloat(),
        onValueChange = { onChange(settings.copy(compression = it.roundToInt())) },
        range = 0f..100f,
        modifier = Modifier.semantics { contentDescription = label },
        enabled = !settings.isLossless,
    )
}

@Composable
private fun ScalePanel(model: ConverterViewModel, settings: ConvertSettings) = Panel(
    title = stringResource(Res.string.resolution),
    action = { ScaleMenu(model::changeScale) },
) {
    val isValid = model.hasValidSize
    InputField(
        label = stringResource(Res.string.scale),
        value = if (model.scale == 0) "" else model.scale.toString(),
        onValueChange = { text -> model.changeScale(text.filter { it in '0'..'9' }.take(3).toIntOrNull() ?: 0) },
        suffix = "%",
        keyboardType = KeyboardType.Number,
        isError = !isValid,
    )
    if (isValid) {
        InfoRow(
            label = stringResource(Res.string.size_result),
            value = stringResource(Res.string.pixel_size, settings.width, settings.height),
        )
    } else {
        ErrorText(stringResource(Res.string.invalid_scale))
    }
    ScalingField(settings, model::update)
}

@Composable
private fun ScalingField(settings: ConvertSettings, onChange: (ConvertSettings) -> Unit) {
    var isOpen by rememberSaveable { mutableStateOf(false) }
    SelectField(
        label = stringResource(Res.string.scaling_method),
        value = settings.scaling.label,
        options = Scaling.entries.map { Option(it.label) { onChange(settings.copy(scaling = it)) } },
        expanded = isOpen,
        onExpandedChange = { isOpen = it },
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun ResolutionPanel(settings: ConvertSettings, model: ConverterViewModel) = Panel(
    title = stringResource(Res.string.resolution),
    action = { ScaleMenu(model::changeScale) },
) {
    val validSize = model.hasValidSize
    var anamorphicOpen by rememberSaveable { mutableStateOf(false) }

    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        SizeField(stringResource(Res.string.width), settings.width, model::setWidth, validSize, Modifier.weight(1f))
        SizeField(stringResource(Res.string.height), settings.height, model::setHeight, validSize, Modifier.weight(1f))
    }
    if (!validSize) ErrorText(stringResource(Res.string.invalid_size))

    // The system scales videos in its own way.
    if (settings.video == null || settings.video.output == VideoOutput.PHOTO) ScalingField(settings, model::update)

    Expandable(stringResource(Res.string.anamorphic), anamorphicOpen, { anamorphicOpen = it }) {
        ToggleRow(stringResource(Res.string.stretch), settings.stretch, model::setStretch)
        Text(
            text = stringResource(Res.string.stretch_hint),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
private fun SizeField(label: String, value: Int, onChange: (Int) -> Unit, valid: Boolean, modifier: Modifier) {
    InputField(
        label = label,
        value = if (value == 0) "" else value.toString(),
        onValueChange = { text -> onChange(text.filter { it in '0'..'9' }.take(5).toIntOrNull() ?: 0) },
        modifier = modifier,
        keyboardType = KeyboardType.Number,
        isError = !valid,
    )
}

@Composable
private fun ScaleMenu(onScale: (Int) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    Box {
        IconAction(Res.drawable.ic_sliders, stringResource(Res.string.scale_presets), onClick = { open = true })
        Menu(open, onClose = { open = false }) {
            for (percent in listOf(100, 75, 50, 25)) {
                MenuItem(
                    text = if (percent == 100) stringResource(Res.string.original_size) else "$percent %",
                    onClick = {
                        onScale(percent)
                        open = false
                    },
                )
            }
        }
    }
}

@Composable
private fun MetadataPanel(
    settings: ConvertSettings,
    model: ConverterViewModel,
    onChange: (ConvertSettings) -> Unit,
) = Panel(stringResource(Res.string.metadata)) {
    if (!settings.writesVideo && !settings.format.hasMetadata) {
        Text(
            text = stringResource(Res.string.no_metadata, settings.format.label),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall,
        )
        return@Panel
    }
    val sourceName = model.photo?.name.orEmpty()
    // Pictures taken out of a video have none of their own.
    val canKeep = settings.video == null || settings.writesVideo
    if (canKeep) {
        ToggleRow(stringResource(Res.string.keep_metadata), settings.keepMetadata) {
            onChange(settings.copy(keepMetadata = it))
        }
    }

    if (canKeep && settings.keepMetadata && model.hasLocation) {
        Column {
            ToggleRow(stringResource(Res.string.keep_location), settings.keepLocation) {
                onChange(settings.copy(keepLocation = it))
            }
            val hint = when {
                settings.keepLocation -> Res.string.location_kept
                model.isBatch -> Res.string.location_removed_batch
                settings.video != null -> Res.string.location_removed_video
                else -> Res.string.location_removed
            }
            Text(
                text = stringResource(hint),
                color = MaterialTheme.colorScheme.run { if (settings.keepLocation) error else onSurfaceVariant },
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }

    if (settings.writesVideo) return@Panel
    for ((tag, value) in settings.metadata) {
        val label = tag.label()
        Row(
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            InputField(
                label = label,
                value = value,
                onValueChange = { onChange(settings.copy(metadata = settings.metadata + (tag to it))) },
                modifier = Modifier.weight(1f),
                // In a batch every image gets its own file name.
                readOnly = model.isBatch && tag == MetadataTag.FILENAME,
            )
            IconAction(
                icon = Res.drawable.ic_remove,
                label = stringResource(Res.string.remove_entry, label),
                onClick = { onChange(settings.copy(metadata = settings.metadata - tag)) },
            )
        }
    }

    val unused = MetadataTag.entries - settings.metadata.keys
    if (unused.isNotEmpty()) {
        var open by rememberSaveable { mutableStateOf(false) }
        Box {
            TextAction(
                text = stringResource(Res.string.add_metadata),
                onClick = { open = true },
                icon = Res.drawable.ic_add,
            )
            Menu(open, onClose = { open = false }) {
                for (tag in unused) {
                    MenuItem(
                        text = tag.label(),
                        onClick = {
                            onChange(settings.copy(metadata = settings.metadata + (tag to tag.initialValue(sourceName))))
                            open = false
                        },
                    )
                }
            }
        }
    }
}

private fun MetadataTag.initialValue(sourceName: String): String = when (this) {
    MetadataTag.FILENAME -> sourceName
    // The date format Exif prescribes.
    MetadataTag.CONVERT_TIME, MetadataTag.DATE_TIME -> formatNow("yyyy:MM:dd HH:mm:ss")
    MetadataTag.LENS, MetadataTag.CUSTOM -> ""
}

@Composable
private fun MetadataTag.label(): String = stringResource(
    when (this) {
        MetadataTag.FILENAME -> Res.string.tag_filename
        MetadataTag.CONVERT_TIME -> Res.string.tag_convert_time
        MetadataTag.LENS -> Res.string.tag_lens
        MetadataTag.DATE_TIME -> Res.string.tag_date_time
        MetadataTag.CUSTOM -> Res.string.tag_custom
    },
)

@Composable
private fun FilePanel(
    model: ConverterViewModel,
    photo: Photo,
    extension: String,
) = Panel(stringResource(Res.string.filename)) {
    val name = model.nameOf(photo)
    if (model.isBatch) PatternField(model.namePattern, extension, onChange = { model.namePattern = it })
    Row(verticalAlignment = Alignment.CenterVertically) {
        InputField(
            label = stringResource(if (model.isBatch) Res.string.this_image else Res.string.filename),
            value = name,
            onValueChange = model::rename,
            modifier = Modifier.weight(1f),
            showLabel = model.isBatch,
            suffix = ".$extension",
            isError = name.isBlank(),
        )
        if (model.isBatch && photo.customName != null) {
            val label = stringResource(Res.string.use_pattern)
            IconAction(Res.drawable.ic_close, label, onClick = { model.rename(null) })
        }
    }
}

/** Where the save button puts the files. The hint says what happens then, as nothing opens until it is tapped. */
@Composable
private fun SaveTargetPanel(selected: SaveTarget, onSelect: (SaveTarget) -> Unit) = Panel(stringResource(Res.string.save_to)) {
    SegmentedChoice(
        options = saveTargets,
        selected = selected,
        label = { target ->
            stringResource(
                when (target) {
                    SaveTarget.LIBRARY -> Res.string.save_library
                    SaveTarget.CUSTOM -> Res.string.save_custom
                },
            )
        },
        onSelect = onSelect,
    )
    Text(
        text = stringResource(
            when (selected) {
                SaveTarget.LIBRARY -> Res.string.save_library_hint
                SaveTarget.CUSTOM -> Res.string.save_custom_hint
            },
        ),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodyMedium,
    )
}

/** One name for all photos of a batch. The parts that differ are put in with a tap and stand out in the text. */
@Composable
private fun PatternField(pattern: String, extension: String, onChange: (String) -> Unit) {
    // Starts with the cursor at the end, which is where the first part should go.
    val initial = TextFieldValue(pattern, TextRange(pattern.length))
    var state by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(initial) }
    val value = if (state.text == pattern) state else initial
    fun change(new: TextFieldValue) {
        state = new
        onChange(new.text)
    }

    val label = stringResource(Res.string.name_pattern)
    val partStyle = MaterialTheme.colorScheme.run { SpanStyle(onPrimaryContainer, background = primaryContainer) }
    BasicTextField(
        value = value,
        onValueChange = { change(keepPartsWhole(value, it)) },
        modifier = Modifier.semantics { contentDescription = label },
        singleLine = true,
        textStyle = fieldTextStyle(),
        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        visualTransformation = { text ->
            val parts = partsIn(text.text).map { AnnotatedString.Range(partStyle, it.first, it.last + 1) }
            TransformedText(AnnotatedString(text.text, parts), OffsetMapping.Identity)
        },
    ) { field -> FieldBox(label, ".$extension", isError = false) { field() } }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (part in NamePart.entries) {
            val name = stringResource(
                when (part) {
                    NamePart.NAME -> Res.string.part_name
                    NamePart.NUMBER -> Res.string.part_number
                    NamePart.DATE -> Res.string.part_date
                    NamePart.WIDTH -> Res.string.width
                    NamePart.HEIGHT -> Res.string.height
                    NamePart.FORMAT -> Res.string.format
                },
            )
            Chip(name, onClick = { change(value.insert(part)) }, icon = Res.drawable.ic_add)
        }
    }
}
