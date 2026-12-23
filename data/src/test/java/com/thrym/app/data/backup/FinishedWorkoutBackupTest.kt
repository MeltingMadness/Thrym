package com.thrym.app.data.backup

import android.util.Log
import com.thrym.app.domain.repository.BackupRepository
import com.thrym.shared.backup.SafetyCopyKind
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import io.mockk.verify
import java.io.IOException
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class FinishedWorkoutBackupTest {

    @Test
    fun `a failed copy is logged and neither fails the workout nor later copies`() = runTest {
        mockkStatic(Log::class)
        try {
            every { Log.e(any(), any(), any()) } returns 0
            val repository = mockk<BackupRepository>()
            val noSpace = IOException("No space left on device")
            coEvery { repository.saveSafetyCopy(any()) } throws noSpace andThen null
            var folderBackups = 0
            val backup = FinishedWorkoutBackup(repository, this) { folderBackups++ }

            backup.onWorkoutFinished()
            advanceUntilIdle()
            backup.onWorkoutFinished()
            advanceUntilIdle()

            coVerify(exactly = 2) { repository.saveSafetyCopy(SafetyCopyKind.DAILY) }
            verify(exactly = 1) { Log.e(any(), any(), noSpace) }
            assertEquals("the backup into the folder does not depend on the copy", 2, folderBackups)
        } finally {
            unmockkStatic(Log::class)
        }
    }
}
