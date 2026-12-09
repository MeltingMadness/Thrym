package com.thrym.app.data.catalog

import com.thrym.app.data.db.TransactionRunner
import com.thrym.app.data.local.dao.ExerciseDao
import com.thrym.app.data.local.entity.ExerciseEntity
import com.thrym.app.data.seed.ExerciseSeedData
import com.thrym.shared.catalog.BuiltInCatalogUpgrades
import com.thrym.shared.catalog.BuiltInCatalogVersionStore
import com.thrym.shared.store.DefaultExerciseCatalog
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BuiltInCatalogMaintenanceTest {

    @Test
    fun `seed has the default catalog order so fresh installs share ids across platforms`() {
        assertEquals(
            DefaultExerciseCatalog.exercises().map { listOf(it.name, it.primaryMuscleGroup, it.secondaryMuscleGroups, it.category) },
            ExerciseSeedData.getAll().map { listOf(it.name, it.primaryMuscleGroup, it.secondaryMuscleGroups, it.category) }
        )
        assertEquals((1L..81L).toList(), DefaultExerciseCatalog.exercises().map { it.id })
    }

    @Test
    fun `fresh install only records the version`() {
        val db = FakeExerciseTable(seeded())
        val versions = MemoryVersionStore()

        val result = runBlocking { db.maintenance(versions).upgradeInstalledCatalog() }

        assertEquals(false, result?.changed)
        assertEquals(seeded(), db.rows)
        assertEquals(BuiltInCatalogUpgrades.currentVersion, versions.version)
    }

    @Test
    fun `installation with the 79 IronLog built-ins gets both new exercises`() {
        val legacy = seeded().take(79) + custom(80L, "Landmine Press (einarmig)")
        val db = FakeExerciseTable(legacy)
        val versions = MemoryVersionStore()

        runBlocking { db.maintenance(versions).upgradeInstalledCatalog() }

        assertEquals(legacy, db.rows.take(80))
        // Room assigns the ids of new rows.
        assertEquals(listOf(81L, 82L), db.rows.drop(80).map { it.id })
        assertEquals(
            listOf("Antirotations-Kabelzug (einarmig)", "Pallof Press"),
            db.rows.drop(80).map { it.name }
        )
        assertEquals(listOf(false, false), db.rows.drop(80).map { it.isCustom })
        assertEquals(1, db.transactions)
        assertEquals(2, versions.version)
    }

    @Test
    fun `custom exercise with the same name keeps the built-in out`() {
        val ownPallof = custom(80L, "PALLOF PRESS")
        val db = FakeExerciseTable(seeded().take(79) + ownPallof)

        runBlocking { db.maintenance(MemoryVersionStore()).upgradeInstalledCatalog() }

        assertEquals(listOf("PALLOF PRESS", "Antirotations-Kabelzug (einarmig)"), db.rows.drop(79).map { it.name })
        assertEquals(ownPallof, db.rows.single { it.id == 80L })
    }

    @Test
    fun `second start changes nothing`() {
        val db = FakeExerciseTable(seeded().take(79))
        val versions = MemoryVersionStore()
        runBlocking { db.maintenance(versions).upgradeInstalledCatalog() }
        val afterFirst = db.rows

        val second = runBlocking { db.maintenance(versions).upgradeInstalledCatalog() }

        assertNull(second)
        assertEquals(afterFirst, db.rows)
        assertEquals(1, db.transactions)
    }

    private fun seeded(): List<ExerciseEntity> =
        ExerciseSeedData.getAll().mapIndexed { index, exercise -> exercise.copy(id = index + 1L) }

    private fun custom(id: Long, name: String) = ExerciseEntity(
        id = id,
        name = name,
        primaryMuscleGroup = "CORE",
        secondaryMuscleGroups = "",
        category = "KABEL",
        isCustom = true
    )

    /** The exercises table as far as the maintenance touches it, with Room's id assignment. */
    private class FakeExerciseTable(initial: List<ExerciseEntity>) {
        var rows = initial
            private set
        var transactions = 0
            private set
        private var lastId = initial.maxOfOrNull { it.id } ?: 0L

        private val dao = mockk<ExerciseDao>().also { dao ->
            coEvery { dao.getAllExercisesList() } answers { rows.sortedBy { it.id } }
            coEvery { dao.updateExercise(any()) } answers {
                val row = firstArg<ExerciseEntity>()
                rows = rows.map { if (it.id == row.id) row else it }
            }
            coEvery { dao.insert(any()) } answers {
                val row = firstArg<ExerciseEntity>()
                check(row.id == 0L) { "Room assigns the id of a new row" }
                lastId += 1
                rows = rows + row.copy(id = lastId)
                lastId
            }
        }

        fun maintenance(versions: BuiltInCatalogVersionStore) = BuiltInCatalogMaintenance(
            transactionRunner = object : TransactionRunner {
                override suspend fun <T> runInTransaction(block: suspend () -> T): T {
                    transactions += 1
                    return block()
                }
            },
            exerciseDao = dao,
            versionStore = versions
        )
    }

    private class MemoryVersionStore(var version: Int? = null) : BuiltInCatalogVersionStore {
        override fun readVersion(): Int? = version

        override fun writeVersion(version: Int) {
            this.version = version
        }
    }
}
