package com.thrym.app.data.catalog

import com.thrym.app.data.db.TransactionRunner
import com.thrym.app.data.local.dao.ExerciseDao
import com.thrym.app.data.local.entity.ExerciseEntity
import com.thrym.app.data.seed.ExerciseSeedData
import com.thrym.shared.catalog.BuiltInCatalogUpgrades
import com.thrym.shared.catalog.BuiltInCatalogVersionStore
import com.thrym.shared.catalog.LEGS_BEFORE_SPLIT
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
        assertEquals((1L..128L).toList(), DefaultExerciseCatalog.exercises().map { it.id })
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
    fun `installation with the 79 IronLog built-ins gets every new exercise`() {
        val landmine = custom(80L, "Landmine Press (einarmig)")
        val db = FakeExerciseTable(ironLogRows() + landmine)
        val versions = MemoryVersionStore()

        runBlocking { db.maintenance(versions).upgradeInstalledCatalog() }

        // Existing rows keep their ids; the leg exercises get the split groups (version 3).
        assertEquals(seeded().take(79) + landmine, db.rows.take(80))
        // Room assigns the ids of new rows.
        assertEquals((81L..129L).toList(), db.rows.drop(80).map { it.id })
        assertEquals(seeded().drop(79).map { it.copy(id = 0L) }, db.rows.drop(80).map { it.copy(id = 0L) })
        assertEquals(1, db.transactions)
        assertEquals(BuiltInCatalogUpgrades.currentVersion, versions.version)
    }

    @Test
    fun `installation at catalog version 2 moves only untouched built-in leg exercises`() {
        val ownLegPress = ExerciseEntity(
            id = 82L,
            name = "Beinpresse 45°",
            primaryMuscleGroup = "BEINE",
            secondaryMuscleGroups = "GESAESS",
            category = "MASCHINE",
            isCustom = true
        )
        val versionTwo = seeded().take(81).map { it.withLegsBeforeSplit() } + ownLegPress
        val db = FakeExerciseTable(versionTwo)
        val versions = MemoryVersionStore(version = 2)

        val result = runBlocking { db.maintenance(versions).upgradeInstalledCatalog() }

        assertEquals(seeded().take(81) + ownLegPress, db.rows.take(82))
        assertEquals(LEGS_BEFORE_SPLIT.keys, result?.updated?.map { it.name }?.toSet())
        assertEquals(1, db.transactions)
        assertEquals(BuiltInCatalogUpgrades.currentVersion, versions.version)
        assertEquals("QUADRIZEPS", db.rows.single { it.name == "Kniebeuge (Langhantel)" }.primaryMuscleGroup)
        assertEquals("BEINBIZEPS", db.rows.single { it.name == "Beinbeuger sitzend" }.primaryMuscleGroup)
    }

    @Test
    fun `load distribution switch neither blocks nor gets lost in the upgrade`() {
        val switchedOn = setOf("Kniebeuge (Langhantel)", "Beinpresse")
        val versionTwo = seeded().map { row ->
            row.withLegsBeforeSplit().let { if (it.name in switchedOn) it.copy(loadDistribution = true) else it }
        }
        val db = FakeExerciseTable(versionTwo)

        val result = runBlocking { db.maintenance(MemoryVersionStore(version = 2)).upgradeInstalledCatalog() }

        assertEquals(seeded().map { if (it.name in switchedOn) it.copy(loadDistribution = true) else it }, db.rows)
        assertEquals(LEGS_BEFORE_SPLIT.keys, result?.updated?.map { it.name }?.toSet())
        assertEquals("QUADRIZEPS", db.rows.single { it.name == "Kniebeuge (Langhantel)" }.primaryMuscleGroup)
    }

    @Test
    fun `custom exercise with the same name keeps the built-in out`() {
        val ownPallof = custom(80L, "PALLOF PRESS")
        val db = FakeExerciseTable(ironLogRows() + ownPallof)

        runBlocking { db.maintenance(MemoryVersionStore()).upgradeInstalledCatalog() }

        assertEquals(
            listOf("PALLOF PRESS", "Antirotations-Kabelzug (einarmig)") + seeded().drop(81).map { it.name },
            db.rows.drop(79).map { it.name }
        )
        assertEquals(ownPallof, db.rows.single { it.id == 80L })
    }

    @Test
    fun `second start changes nothing`() {
        val db = FakeExerciseTable(ironLogRows())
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

    /** The 79 built-ins of an IronLog installation: the leg exercises still on BEINE. */
    private fun ironLogRows(): List<ExerciseEntity> = seeded().take(79).map { it.withLegsBeforeSplit() }

    private fun ExerciseEntity.withLegsBeforeSplit(): ExerciseEntity =
        LEGS_BEFORE_SPLIT[name]
            ?.let { copy(primaryMuscleGroup = it.primary, secondaryMuscleGroups = it.secondary) }
            ?: this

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

    @Test
    fun `installation at catalog version 3 gets the assisted and the negative exercises`() {
        val db = FakeExerciseTable(seeded().take(81))
        val versions = MemoryVersionStore(version = 3)

        runBlocking { db.maintenance(versions).upgradeInstalledCatalog() }

        assertEquals(seeded(), db.rows)
        assertEquals(List(4) { "ASSISTIERT" } + List(5) { "EIGENGEWICHT" }, db.rows.subList(81, 90).map { it.category })
        assertEquals(BuiltInCatalogUpgrades.currentVersion, versions.version)
    }

    @Test
    fun `installation at catalog version 4 gets the exercises from common programs`() {
        val db = FakeExerciseTable(seeded().take(90))
        val versions = MemoryVersionStore(version = 4)

        val result = runBlocking { db.maintenance(versions).upgradeInstalledCatalog() }

        assertEquals(seeded(), db.rows)
        // 24 of version 5 and the 14 cardio exercises of version 6.
        assertEquals(38, result?.added?.size)
        assertEquals(BuiltInCatalogUpgrades.currentVersion, versions.version)
    }

    @Test
    fun `installation with 114 exercises gets the 14 cardio exercises once`() {
        val db = FakeExerciseTable(seeded().take(114))
        val versions = MemoryVersionStore(version = 5)

        val result = runBlocking { db.maintenance(versions).upgradeInstalledCatalog() }

        assertEquals(128, db.rows.size)
        assertEquals(seeded(), db.rows)
        assertEquals(14, result?.added?.size)
        assertEquals(List(14) { "CARDIO" }, db.rows.drop(114).map { it.category })
        assertEquals(6, versions.version)
        runBlocking { db.maintenance(versions).upgradeInstalledCatalog() }
        assertEquals(128, db.rows.size)
    }
}
