package com.thrym.app.fakes

import com.thrym.app.domain.repository.FolderBackup
import com.thrym.app.domain.repository.FolderBackupState
import kotlinx.coroutines.flow.MutableStateFlow

class FakeFolderBackup : FolderBackup {
    override val state = MutableStateFlow(FolderBackupState())

    override fun chooseFolder(folderUri: String) {
        state.value = FolderBackupState(folderChosen = true, hintAnswered = true)
    }

    override fun turnOff() {
        state.value = FolderBackupState(hintAnswered = true)
    }

    override fun dismissHint() {
        state.value = state.value.copy(hintAnswered = true)
    }
}
