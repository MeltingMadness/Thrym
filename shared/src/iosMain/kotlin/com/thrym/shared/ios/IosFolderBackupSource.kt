package com.thrym.shared.ios

/**
 * The training data for the automatic backup into the user's folder. The folder itself is a matter
 * of the app (`IOSFolderBackup`): bookmarks, file coordination and background time.
 */
object IosFolderBackupSource {
    private var onDue: () -> Unit = {}

    /** [onDue] is called after a finished workout, an import or a restored copy is on disk. It must not block. */
    fun watch(onDue: () -> Unit) {
        this.onDue = onDue
    }

    internal fun notifyDue() = onDue()

    /** The end of the newest finished workout; null without one, or if the data cannot be opened. */
    fun newestWorkoutEndMillis(): Long? =
        IosTrainingStore.current()?.snapshot()?.workoutSessions?.mapNotNull { it.endTime }?.maxOrNull()

    /** The same backup as "Backup exportieren", or null if there is no finished workout to save. */
    @Throws(Exception::class)
    fun backupJson(): String? =
        if (newestWorkoutEndMillis() == null) null else IosTrainingStore.current()?.exportJson()
}
