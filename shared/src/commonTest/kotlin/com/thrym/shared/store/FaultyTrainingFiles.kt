package com.thrym.shared.store

import com.thrym.shared.catalog.BuiltInCatalogVersionStore

/** The training data folder in memory, with failures on command. */
internal class FaultyTrainingFiles(val content: MutableMap<String, String> = mutableMapOf()) : TrainingDataFiles {
    enum class Fault {
        /** Nothing reaches the disk, for example a full disk or missing rights. */
        THROW,

        /** The temporary file is half written when the write fails; the old file stays. */
        HALF,

        /** The write reports success, but the file holds only half of the text. */
        SILENTLY_HALF,
    }

    /** The fault for a write of the file with this name, null for none. */
    var writeFault: (String) -> Fault? = { null }
    var copyFails = false

    /** Files that exist but cannot be opened, as before the first unlock. */
    val locked = mutableSetOf<String>()

    /** Files whose bytes are no text. */
    val binary = mutableSetOf<String>()
    var failures = 0
        private set
    val reads = mutableListOf<String>()

    override fun names(): List<String> = (content.keys + binary).toList()

    override fun read(name: String): String? {
        reads += name
        if (name in locked) throw TrainingFileException("$name is locked")
        require(name !in binary) { "$name is not UTF-8 text" }
        return content[name]
    }

    override fun writeAtomically(name: String, content: String) {
        val fault = writeFault(name)
        if (fault != null) failures++
        val half = content.take(content.length / 2)
        when (fault) {
            null -> this.content[name] = content
            Fault.THROW -> throw TrainingFileException("injected: $name")
            Fault.HALF -> {
                this.content[".dat.nosync0001"] = half
                throw TrainingFileException("injected after half: $name")
            }
            Fault.SILENTLY_HALF -> this.content[name] = half
        }
        binary -= name
    }

    override fun copy(from: String, to: String) {
        if (copyFails || from in locked) throw TrainingFileException("injected: copy of $from")
        if (from in binary) binary += to else content[to] = content.getValue(from)
    }

    override fun delete(name: String) {
        content -= name
        binary -= name
    }

    val state: String? get() = content[TrainingDataVault.STATE_FILE]

    fun failAllWrites(fault: Fault?) {
        writeFault = { fault }
    }
}

internal class MemoryCatalogVersion(var version: Int? = null) : BuiltInCatalogVersionStore {
    override fun readVersion(): Int? = version

    override fun writeVersion(version: Int) {
        this.version = version
    }
}
