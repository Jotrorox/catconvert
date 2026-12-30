package com.jotrorox.catconvert

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue

/** What a name pattern can hold in braces. Named like in the desktop app, which has no numbers. */
enum class NamePart {
    /** The name of the original, without its extension. */
    NAME,

    /** The place in the batch, starting with 1. */
    NUMBER,
    DATE,

    /** The new size in pixels. */
    WIDTH,
    HEIGHT,

    /** The new extension. */
    FORMAT;

    val token: String = "{${name.lowercase()}}"
}

internal val DEFAULT_NAME_PATTERN = NamePart.NAME.token

private val partRegex = Regex("""\{(${NamePart.entries.joinToString("|") { it.name }})\}""", RegexOption.IGNORE_CASE)

/** Replaces the parts in a pattern such as `{name}-{number}`. Other braces stay as they are. */
internal fun fillIn(pattern: String, value: (NamePart) -> String): String =
    partRegex.replace(pattern) { value(NamePart.valueOf(it.groupValues[1].uppercase())) }

/** Where the parts are in a pattern. */
internal fun partsIn(pattern: String): List<IntRange> = partRegex.findAll(pattern).map { it.range }.toList()

/** The pattern with [part] instead of the selected text, and a dash between it and the parts next to it. */
internal fun TextFieldValue.insert(part: NamePart): TextFieldValue {
    // Never inside of another part.
    val parts = partsIn(text)
    val start = parts.find { selection.min in it && selection.min > it.first }?.let { it.last + 1 } ?: selection.min
    val end = parts.find { selection.max in it && selection.max > it.first }?.let { it.last + 1 } ?: selection.max
    val before = if (parts.any { it.last + 1 == start }) "-" else ""
    val behind = if (parts.any { it.first == end }) "-" else ""
    val inserted = before + part.token
    return TextFieldValue(
        text = text.replaceRange(start, maxOf(start, end), inserted + behind),
        selection = TextRange(start + inserted.length),
    )
}

/**
 * The pattern after an edit that changed it from [old] to [new], but with every part either complete or gone:
 * deleting one of its letters deletes all of it, and what is typed inside of it goes behind it.
 */
internal fun keepPartsWhole(old: TextFieldValue, new: TextFieldValue): TextFieldValue {
    if (old.text == new.text) return new
    // The text behind the cursor is not part of the edit. Without this, it would be unclear which
    // of two equal letters is the new one.
    val behindCursor = new.text.substring(new.selection.max)
    val behind = if (old.text.endsWith(behindCursor)) behindCursor else old.text.commonSuffixWith(new.text)
    // Likewise, the text before the cursor or selection is not.
    val before = old.text.dropLast(behind.length).take(old.selection.min)
        .commonPrefixWith(new.text.dropLast(behind.length))
    val typed = new.text.substring(before.length, new.text.length - behind.length)

    var start = before.length
    var end = old.text.length - behind.length
    val touched = partsIn(old.text).filter { it.first < end && start <= it.last && !(start <= it.first && it.last < end) }
        .ifEmpty { partsIn(old.text).filter { start == end && it.first < start && start <= it.last } }
    if (touched.isEmpty()) return new
    if (start == end) {
        start = touched.last().last + 1
        end = start
    } else {
        start = minOf(start, touched.first().first)
        end = maxOf(end, touched.last().last + 1)
    }
    return TextFieldValue(old.text.replaceRange(start, end, typed), TextRange(start + typed.length))
}
