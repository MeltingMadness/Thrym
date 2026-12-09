package com.thrym.shared.importing

/** The encoding an import file was read with. */
enum class ImportTextEncoding { UTF_8, UTF_16_LE, UTF_16_BE, WINDOWS_1252 }

/** The text of an import file, without byte order mark. */
data class DecodedImportText(val text: String, val encoding: ImportTextEncoding)

/**
 * Turns the bytes of an export into text.
 *
 * A UTF-8 or UTF-16 byte order mark decides the encoding and is removed (Alpha Progression writes
 * one). Without a mark the bytes are read as UTF-8; if they are not valid UTF-8, as Windows-1252,
 * which spreadsheet programs on Windows save CSV files in. Every ASCII file reads the same either
 * way, so the fallback only changes umlauts and similar characters.
 */
object ImportTextDecoder {

    fun decode(bytes: ByteArray): DecodedImportText {
        val decoded = when {
            bytes.startsWith(UTF_8_BOM) ->
                DecodedImportText(bytes.decodeToString(UTF_8_BOM.size, bytes.size), ImportTextEncoding.UTF_8)
            bytes.startsWith(UTF_16_LE_BOM) ->
                DecodedImportText(decodeUtf16(bytes, 2, littleEndian = true), ImportTextEncoding.UTF_16_LE)
            bytes.startsWith(UTF_16_BE_BOM) ->
                DecodedImportText(decodeUtf16(bytes, 2, littleEndian = false), ImportTextEncoding.UTF_16_BE)
            else -> try {
                DecodedImportText(bytes.decodeToString(throwOnInvalidSequence = true), ImportTextEncoding.UTF_8)
            } catch (_: CharacterCodingException) {
                DecodedImportText(decodeWindows1252(bytes), ImportTextEncoding.WINDOWS_1252)
            }
        }
        return decoded.copy(text = decoded.text.removePrefix(BOM_CHAR))
    }

    private fun ByteArray.startsWith(prefix: ByteArray): Boolean =
        size >= prefix.size && prefix.indices.all { this[it] == prefix[it] }

    private fun decodeUtf16(bytes: ByteArray, offset: Int, littleEndian: Boolean): String {
        val builder = StringBuilder((bytes.size - offset) / 2)
        var index = offset
        while (index + 1 < bytes.size) {
            val first = bytes[index].toInt() and 0xFF
            val second = bytes[index + 1].toInt() and 0xFF
            val unit = if (littleEndian) (second shl 8) or first else (first shl 8) or second
            builder.append(unit.toChar())
            index += 2
        }
        return builder.toString()
    }

    private fun decodeWindows1252(bytes: ByteArray): String {
        val builder = StringBuilder(bytes.size)
        for (byte in bytes) {
            val value = byte.toInt() and 0xFF
            val char = if (value in 0x80..0x9F) WINDOWS_1252_HIGH[value - 0x80] else value.toChar()
            builder.append(char)
        }
        return builder.toString()
    }

    private val UTF_8_BOM = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())
    private val UTF_16_LE_BOM = byteArrayOf(0xFF.toByte(), 0xFE.toByte())
    private val UTF_16_BE_BOM = byteArrayOf(0xFE.toByte(), 0xFF.toByte())
    private const val BOM_CHAR = "﻿"

    /** 0x80 to 0x9F in Windows-1252; the five unassigned bytes keep their code point. */
    private val WINDOWS_1252_HIGH: CharArray = charArrayOf(
        '€', '\u0081', '‚', 'ƒ', '„', '…', '†', '‡',
        'ˆ', '‰', 'Š', '‹', 'Œ', '\u008D', 'Ž', '\u008F',
        '\u0090', '‘', '’', '“', '”', '•', '–', '—',
        '˜', '™', 'š', '›', 'œ', '\u009D', 'ž', 'Ÿ',
    )
}

/**
 * Splits one CSV line at [delimiter]. Double quotes group a field and may contain the delimiter;
 * `""` inside quotes is a literal quote. An unclosed quote runs to the end of the line. Fields are
 * not trimmed here.
 */
internal fun splitCsvLine(line: String, delimiter: Char): List<String> {
    val fields = mutableListOf<String>()
    val field = StringBuilder()
    var inQuotes = false
    var index = 0
    while (index < line.length) {
        val char = line[index]
        when {
            inQuotes && char == '"' && index + 1 < line.length && line[index + 1] == '"' -> {
                field.append('"')
                index++
            }
            char == '"' -> inQuotes = !inQuotes
            !inQuotes && char == delimiter -> {
                fields += field.toString()
                field.clear()
            }
            else -> field.append(char)
        }
        index++
    }
    fields += field.toString()
    return fields
}

/** The most frequent of `;`, `,` and tab in [headerLine]; `;` when none occurs. */
internal fun guessCsvDelimiter(headerLine: String): Char =
    listOf(';', ',', '\t')
        .maxByOrNull { candidate -> headerLine.count { it == candidate } }
        ?.takeIf { candidate -> headerLine.contains(candidate) }
        ?: ';'
