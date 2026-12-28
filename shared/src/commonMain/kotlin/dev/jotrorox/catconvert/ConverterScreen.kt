package dev.jotrorox.catconvert

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.jotrorox.catconvert.resources.Res
import dev.jotrorox.catconvert.resources.add_metadata
import dev.jotrorox.catconvert.resources.advanced
import dev.jotrorox.catconvert.resources.anamorphic
import dev.jotrorox.catconvert.resources.bit_depth
import dev.jotrorox.catconvert.resources.bit_depth_value
import dev.jotrorox.catconvert.resources.close
import dev.jotrorox.catconvert.resources.compression
import dev.jotrorox.catconvert.resources.done
import dev.jotrorox.catconvert.resources.encoder
import dev.jotrorox.catconvert.resources.error_convert
import dev.jotrorox.catconvert.resources.filename
import dev.jotrorox.catconvert.resources.format
import dev.jotrorox.catconvert.resources.height
import dev.jotrorox.catconvert.resources.ic_add
import dev.jotrorox.catconvert.resources.ic_close
import dev.jotrorox.catconvert.resources.ic_remove
import dev.jotrorox.catconvert.resources.ic_sliders
import dev.jotrorox.catconvert.resources.invalid_size
import dev.jotrorox.catconvert.resources.keep_metadata
import dev.jotrorox.catconvert.resources.lossless
import dev.jotrorox.catconvert.resources.lossy
import dev.jotrorox.catconvert.resources.metadata
import dev.jotrorox.catconvert.resources.not_available
import dev.jotrorox.catconvert.resources.original_size
import dev.jotrorox.catconvert.resources.quality
import dev.jotrorox.catconvert.resources.remove_entry
import dev.jotrorox.catconvert.resources.resolution
import dev.jotrorox.catconvert.resources.save_custom
import dev.jotrorox.catconvert.resources.save_library
import dev.jotrorox.catconvert.resources.scale_presets
import dev.jotrorox.catconvert.resources.scaling_method
import dev.jotrorox.catconvert.resources.stretch
import dev.jotrorox.catconvert.resources.stretch_hint
import dev.jotrorox.catconvert.resources.tag_convert_time
import dev.jotrorox.catconvert.resources.tag_custom
import dev.jotrorox.catconvert.resources.tag_date_time
import dev.jotrorox.catconvert.resources.tag_filename
import dev.jotrorox.catconvert.resources.tag_lens
import dev.jotrorox.catconvert.resources.width
import kotlin.math.roundToInt
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

@Composable
fun ConverterScreen(model: ConverterViewModel) {
    val source = model.source ?: return
    val settings = model.settings ?: return
    val validSize = settings.hasValidSize(source)
    val saveImage = rememberImageSaver(model.result, model::onSaved)

    Page {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = source.name,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.MiddleEllipsis,
                style = MaterialTheme.typography.titleMedium,
            )
            IconButton(onClick = model::close) {
                Icon(painterResource(Res.drawable.ic_close), stringResource(Res.string.close), Modifier.size(20.dp))
            }
        }
        ComparePreview(source, model.result, model.isConverting)
        if (model.conversionFailed) ErrorText(stringResource(Res.string.error_convert))

        FormatPanel(settings, model::update)
        ResolutionPanel(settings, validSize, model)
        MetadataPanel(settings, source.name, model::update)
        FilePanel(model, settings.format)

        Button(
            onClick = { saveImage(model.saveTarget, outputName(model.fileName, settings.format)) },
            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
            enabled = model.result != null && !model.isConverting && validSize && model.fileName.isNotBlank(),
            shape = RoundedCornerShape(16.dp),
        ) {
            Text(stringResource(Res.string.done), style = MaterialTheme.typography.titleLarge)
        }
    }
}

@Composable
private fun FormatPanel(settings: ConvertSettings, onChange: (ConvertSettings) -> Unit) = Panel {
    var formatsOpen by rememberSaveable { mutableStateOf(false) }
    var advancedOpen by rememberSaveable { mutableStateOf(false) }
    var qualityOpen by rememberSaveable { mutableStateOf(false) }
    val canBeLossless = settings.format in losslessFormats
    val isLossless = !settings.format.lossy || (settings.lossless && canBeLossless)

    SelectField(
        label = stringResource(Res.string.format),
        value = settings.format.label,
        options = ImageFormat.entries.map { format ->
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

    Column {
        val label = stringResource(Res.string.compression)
        InfoRow(label, if (isLossless) stringResource(Res.string.lossless) else "${settings.compression} %")
        Slider(
            value = settings.compression.toFloat(),
            onValueChange = { onChange(settings.copy(compression = it.roundToInt())) },
            modifier = Modifier.semantics { contentDescription = label },
            enabled = !isLossless,
            valueRange = 0f..100f,
        )
    }

    Expandable(stringResource(Res.string.advanced), advancedOpen, { advancedOpen = it }) {
        InfoRow(stringResource(Res.string.encoder), encoderName)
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
    }
}

@Composable
private fun ResolutionPanel(settings: ConvertSettings, validSize: Boolean, model: ConverterViewModel) = Panel(
    title = stringResource(Res.string.resolution),
    action = { ScaleMenu(model::setScale) },
) {
    var scalingOpen by rememberSaveable { mutableStateOf(false) }
    var anamorphicOpen by rememberSaveable { mutableStateOf(false) }

    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        SizeField(stringResource(Res.string.width), settings.width, model::setWidth, validSize, Modifier.weight(1f))
        SizeField(stringResource(Res.string.height), settings.height, model::setHeight, validSize, Modifier.weight(1f))
    }
    if (!validSize) ErrorText(stringResource(Res.string.invalid_size))

    SelectField(
        label = stringResource(Res.string.scaling_method),
        value = settings.scaling.label,
        options = Scaling.entries.map { Option(it.label) { model.update(settings.copy(scaling = it)) } },
        expanded = scalingOpen,
        onExpandedChange = { scalingOpen = it },
        modifier = Modifier.fillMaxWidth(),
    )

    Expandable(stringResource(Res.string.anamorphic), anamorphicOpen, { anamorphicOpen = it }) {
        ControlRow(
            label = stringResource(Res.string.stretch),
            modifier = Modifier.toggleable(settings.stretch, role = Role.Switch, onValueChange = model::setStretch),
        ) { Switch(settings.stretch, onCheckedChange = null) }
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
        IconButton(onClick = { open = true }) {
            Icon(painterResource(Res.drawable.ic_sliders), stringResource(Res.string.scale_presets))
        }
        DropdownMenu(open, onDismissRequest = { open = false }) {
            for (percent in listOf(100, 75, 50, 25)) {
                DropdownMenuItem(
                    text = { Text(if (percent == 100) stringResource(Res.string.original_size) else "$percent %") },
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
private fun MetadataPanel(settings: ConvertSettings, sourceName: String, onChange: (ConvertSettings) -> Unit) = Panel(
    title = stringResource(Res.string.metadata),
) {
    ControlRow(
        label = stringResource(Res.string.keep_metadata),
        modifier = Modifier.toggleable(settings.keepMetadata, role = Role.Checkbox) {
            onChange(settings.copy(keepMetadata = it))
        },
    ) { Checkbox(settings.keepMetadata, onCheckedChange = null) }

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
            )
            IconButton(onClick = { onChange(settings.copy(metadata = settings.metadata - tag)) }) {
                Icon(painterResource(Res.drawable.ic_remove), stringResource(Res.string.remove_entry, label))
            }
        }
    }

    val unused = MetadataTag.entries - settings.metadata.keys
    if (unused.isNotEmpty()) {
        var open by rememberSaveable { mutableStateOf(false) }
        Box {
            TextButton(onClick = { open = true }) {
                Icon(painterResource(Res.drawable.ic_add), null, Modifier.size(20.dp))
                Text(stringResource(Res.string.add_metadata), Modifier.padding(start = 8.dp))
            }
            DropdownMenu(open, onDismissRequest = { open = false }) {
                for (tag in unused) {
                    DropdownMenuItem(
                        text = { Text(tag.label()) },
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
private fun FilePanel(model: ConverterViewModel, format: ImageFormat) = Panel(stringResource(Res.string.filename)) {
    if (saveTargets.size > 1) {
        Row(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            for (target in saveTargets) {
                val label = when (target) {
                    SaveTarget.LIBRARY -> Res.string.save_library
                    SaveTarget.CUSTOM -> Res.string.save_custom
                }
                val selected = model.saveTarget == target
                ControlRow(
                    label = stringResource(label),
                    modifier = Modifier.weight(1f).selectable(selected, role = Role.RadioButton) {
                        model.saveTarget = target
                    },
                ) { RadioButton(selected, onClick = null) }
            }
        }
    }
    InputField(
        label = stringResource(Res.string.filename),
        value = model.fileName,
        onValueChange = { model.fileName = it },
        showLabel = false,
        suffix = ".${format.extension}",
        isError = model.fileName.isBlank(),
    )
}
