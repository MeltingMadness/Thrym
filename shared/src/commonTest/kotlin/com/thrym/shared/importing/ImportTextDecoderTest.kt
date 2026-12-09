package com.thrym.shared.importing

import kotlin.test.Test
import kotlin.test.assertEquals

class ImportTextDecoderTest {

    @Test
    fun readsUtf8AndDropsItsBom() {
        val bytes = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + "Rücken · 5".encodeToByteArray()

        assertEquals(DecodedImportText("Rücken · 5", ImportTextEncoding.UTF_8), ImportTextDecoder.decode(bytes))
        assertEquals(
            DecodedImportText("Rücken", ImportTextEncoding.UTF_8),
            ImportTextDecoder.decode("Rücken".encodeToByteArray()),
        )
    }

    @Test
    fun readsUtf16WithBom() {
        val littleEndian = byteArrayOf(0xFF.toByte(), 0xFE.toByte(), 'R'.code.toByte(), 0, 0xFC.toByte(), 0)
        val bigEndian = byteArrayOf(0xFE.toByte(), 0xFF.toByte(), 0, 'R'.code.toByte(), 0, 0xFC.toByte())

        assertEquals(DecodedImportText("Rü", ImportTextEncoding.UTF_16_LE), ImportTextDecoder.decode(littleEndian))
        assertEquals(DecodedImportText("Rü", ImportTextEncoding.UTF_16_BE), ImportTextDecoder.decode(bigEndian))
    }

    @Test
    fun fallsBackToWindows1252ForInvalidUtf8() {
        // "Rücken – 5 €" as a spreadsheet on Windows saves it.
        val bytes = byteArrayOf(
            'R'.code.toByte(), 0xFC.toByte(), 'c'.code.toByte(), 'k'.code.toByte(), 'e'.code.toByte(), 'n'.code.toByte(),
            ' '.code.toByte(), 0x96.toByte(), ' '.code.toByte(), '5'.code.toByte(), ' '.code.toByte(), 0x80.toByte(),
        )

        assertEquals(DecodedImportText("Rücken – 5 €", ImportTextEncoding.WINDOWS_1252), ImportTextDecoder.decode(bytes))
    }

    @Test
    fun splitsCsvLinesWithQuotes() {
        assertEquals(listOf("a", "b;c", "d \"e\"", ""), splitCsvLine("a;\"b;c\";\"d \"\"e\"\"\";", ';'))
        assertEquals(listOf("open; quote"), splitCsvLine("\"open; quote", ';'))
        assertEquals(';', guessCsvDelimiter("Date;Duration;Exercise"))
        assertEquals(',', guessCsvDelimiter("Date,Duration,Exercise"))
        assertEquals('\t', guessCsvDelimiter("Date\tDuration"))
        assertEquals(';', guessCsvDelimiter("Date"))
    }
}
