package com.thrym.app.data.backup

import android.content.ContentResolver
import android.net.Uri
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream
import java.io.RandomAccessFile
import java.nio.channels.Channels
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ContentResolverBackupDocumentIoTest {

    @Test
    fun `write open failure propagates without deleting the URI`() =
        runBlocking {
            val resolver = mockk<ContentResolver>()
            val uri = mockk<Uri>()
            every { resolver.openOutputStream(uri, "wt") } returns null
            val io = ContentResolverBackupDocumentIo(resolver)

            assertThrows(IOException::class.java) {
                runBlocking { io.writeVerified(uri, ByteArray(10)) }
            }

            verify(exactly = 0) { resolver.delete(any(), any(), any()) }
        }

    @Test
    fun `readback hash mismatch propagates without deleting the URI`() =
        runBlocking {
            val resolver = mockk<ContentResolver>()
            val uri = mockk<Uri>()
            val output = ByteArrayOutputStream()
            every { resolver.openOutputStream(uri, "wt") } returns output
            every { resolver.openInputStream(uri) } returns ByteArrayInputStream(ByteArray(0))
            val io = ContentResolverBackupDocumentIo(resolver)

            assertThrows(IOException::class.java) {
                runBlocking { io.writeVerified(uri, "payload".encodeToByteArray()) }
            }

            assertEquals("payload".length, output.size())
            verify(exactly = 0) { resolver.delete(any(), any(), any()) }
        }

    @Test
    fun `temp file path verifies in cache before copying to the target URI`() =
        runBlocking {
            val resolver = mockk<ContentResolver>()
            val uri = mockk<Uri>()
            val output = ByteArrayOutputStream()
            every { resolver.openOutputStream(uri, "wt") } returns output
            every { resolver.openInputStream(uri) } returns
                ByteArrayInputStream("payload".encodeToByteArray())
            val cacheDir = Files.createTempDirectory("backup-io-cache").toFile()
            val io = ContentResolverBackupDocumentIo(resolver, cacheDir = cacheDir)

            runBlocking { io.writeVerified(uri, "payload".encodeToByteArray()) }

            assertEquals("payload", output.toByteArray().decodeToString())
            val leftover = cacheDir.listFiles()
                ?.filter { it.name.startsWith("backup-verify-") }
                .orEmpty()
            assertTrue("temp files must be cleaned up: $leftover", leftover.isEmpty())
        }

    @Test
    fun `export over a larger existing file replaces it completely`() = runBlocking {
        val file = File.createTempFile("backup", ".json").apply { writeText("{\"old\":\"${"x".repeat(200)}\"}") }
        try {
            ContentResolverBackupDocumentIo(fileResolver(file)).writeVerified(mockk(), "{\"new\":1}".encodeToByteArray())

            assertEquals("{\"new\":1}", file.readText())
        } finally {
            file.delete()
        }
    }

    @Test
    fun `a large export can be read again for the import`() = runBlocking {
        val size = 40 * 1024 * 1024
        val file = File.createTempFile("backup", ".json")
        try {
            val io = ContentResolverBackupDocumentIo(fileResolver(file))
            io.writeVerified(mockk(), ByteArray(size))

            assertEquals(size, io.readBytes(mockk()).size)
        } finally {
            file.delete()
        }
    }

    /** Opens the file like the system does since Android 10: only a mode with "t" truncates it. */
    private fun fileResolver(file: File): ContentResolver {
        fun open(mode: String): OutputStream =
            if ('t' in mode) FileOutputStream(file) else Channels.newOutputStream(RandomAccessFile(file, "rw").channel)
        return mockk {
            every { openOutputStream(any()) } answers { open("w") }
            every { openOutputStream(any(), any<String>()) } answers { open(secondArg()) }
            every { openInputStream(any()) } answers { file.inputStream() }
        }
    }
}
