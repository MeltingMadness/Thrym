package com.thrym.app.data.parity

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.thrym.shared.backup.BackupPayloadV1
import com.thrym.shared.backup.BackupPayloadValidator
import com.thrym.shared.backup.CURRENT_BACKUP_SCHEMA_VERSION
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.util.TimeZone
import kotlin.random.Random

/**
 * Does the same random steps on the Android storage (Room and the repositories) and on the iOS
 * store (`SharedStateStore`) and compares the backups of both after every single one. The steps come
 * from fixed seeds, so every run does the same.
 *
 * A failure names the seed of the sequence, the shortest list of steps that still shows it and the
 * first difference. Both can be run again with instrumentation arguments:
 * `-Pandroid.testInstrumentationRunnerArguments.paritySeed=<seed>` for the sequence or
 * `…paritySeed=<seed>` with `…paritySteps=<steps>` for the short list. `…paritySequences=<n>` runs
 * more or fewer sequences.
 */
@RunWith(AndroidJUnit4::class)
class StoreParityTest {
    private val zone: TimeZone = TimeZone.getDefault()

    /** How often each action was accepted and refused: shows whether the steps get anywhere. */
    private val answerCounts = sortedMapOf<String, IntArray>()

    @Before
    fun setUp() = TimeZone.setDefault(TimeZone.getTimeZone("Europe/Berlin"))

    @After
    fun tearDown() = TimeZone.setDefault(zone)

    @Test
    fun randomStepsLeaveTheSameDataOnBothPlatforms() = runBlocking {
        val arguments = InstrumentationRegistry.getArguments()
        val onlySeed = arguments.getString("paritySeed")?.toLong()
        val onlySteps = arguments.getString("paritySteps")?.let(ParityStep::parse)
        val seeds = if (onlySeed != null) listOf(onlySeed)
        else (1L..(arguments.getString("paritySequences")?.toLong() ?: SEQUENCES))

        val started = System.nanoTime()
        var stepCount = 0
        val failures = linkedMapOf<String, Pair<Long, ParityFailure>>()
        for (seed in seeds) {
            val run = run(seed, onlySteps)
            stepCount += run.steps.size
            run.failure?.let { failure -> failures.putIfAbsent(failure.signature, seed to failure) }
        }
        val seconds = (System.nanoTime() - started) / 1_000_000_000.0
        Log.i(TAG, "$stepCount steps in ${seeds.count()} sequences took %.1f s".format(seconds))
        Log.i(TAG, "accepted/refused: " + answerCounts.entries.joinToString { (name, count) -> "$name ${count[0]}/${count[1]}" })
        val report = failures.values.map { (seed, failure) -> describe(seed, failure) }.joinToString("\n\n")
        report.lines().forEach { Log.e(TAG, it) }
        assertTrue("The platforms differ:\n$report", failures.isEmpty())
    }

    private class ParityFailure(val message: String, val steps: List<ParityStep>, val log: List<String>) {
        /** The same kind of failure, whatever row it hits. */
        val signature = message.replace(Regex("-?\\d+(\\.\\d+)?(E-?\\d+)?"), "#").take(SIGNATURE_LENGTH)
    }

    private class ParityRun(val steps: List<ParityStep>, val failure: ParityFailure?)

    /** Runs the sequence of [seed], or only [steps] with the clock and settings of that sequence. */
    private suspend fun run(seed: Long, steps: List<ParityStep>?): ParityRun {
        val random = Random(seed)
        val environment = ParityEnvironment(now = START + random.nextLong(START_RANGE))
        val android = AndroidParitySide(environment)
        val ios = IosParitySide(environment)
        try {
            android.seed()
            val runner = SequenceRunner(android, ios, environment, answerCounts)
            val done = mutableListOf<ParityStep>()
            runner.start()
            val planned = steps?.iterator()
            while (if (planned != null) planned.hasNext() else done.size < STEPS_PER_SEQUENCE) {
                val step = planned?.next() ?: ParityStep(ParityStepKind.random(random), random.nextInt(1, 1_000_000).toLong())
                val problem = runner.perform(step)
                if (problem != NOTHING_TO_DO) done += step
                if (problem != null && problem != NOTHING_TO_DO) return ParityRun(done, ParityFailure(problem, done, runner.log))
            }
            return ParityRun(done, null)
        } finally {
            android.close()
            ios.close()
        }
    }

    /** Leaves out steps in ever smaller blocks as long as the same failure stays. */
    private suspend fun shorten(seed: Long, failure: ParityFailure): ParityFailure {
        var shortest = failure
        var block = failure.steps.size / 2
        var attempts = 0
        while (block > 0) {
            var from = 0
            while (from < shortest.steps.size - 1 && attempts < SHORTEN_ATTEMPTS) {
                // The last step is the failing one and has to stay.
                val to = (from + block).coerceAtMost(shortest.steps.size - 1)
                val shorter = run(seed, shortest.steps.subList(0, from) + shortest.steps.drop(to)).failure
                attempts++
                if (shorter != null && shorter.signature == failure.signature) shortest = shorter else from += block
            }
            block /= 2
        }
        return shortest
    }

    private suspend fun describe(seed: Long, failure: ParityFailure): String {
        val short = shorten(seed, failure)
        return "paritySeed=$seed (${failure.steps.size} steps), shortened to ${short.steps.size}:\n" +
            "paritySteps=${short.steps.joinToString("+")}\n" +
            short.log.joinToString("\n") + "\n" +
            "=> ${short.message}"
    }

    companion object {
        const val TAG = "StoreParity"
        const val NOTHING_TO_DO = ""
        const val SEQUENCES = 50L
        const val STEPS_PER_SEQUENCE = 200
        const val SHORTEN_ATTEMPTS = 150
        const val SIGNATURE_LENGTH = 90

        /** 2025-09-01; the range covers the end of summer time. */
        const val START = 1_756_684_800_000L
        const val START_RANGE = 90L * 86_400_000L
    }
}

/** Does single steps on both sides and checks everything that has to hold afterwards. */
private class SequenceRunner(
    private val android: ParitySide,
    private val ios: ParitySide,
    private val environment: ParityEnvironment,
    private val answerCounts: MutableMap<String, IntArray>
) {
    val log = mutableListOf<String>()
    private lateinit var state: BackupPayloadV1
    private lateinit var androidIds: ParityIds
    private lateinit var iosIds: ParityIds
    private var checked: Pair<BackupPayloadV1, BackupPayloadV1>? = null
    private var kept: Pair<String, String>? = null

    suspend fun start() {
        check(compare() == null) { "The sides do not start with the same data: ${compare()}" }
    }

    /** The problem, null if there is none, or [StoreParityTest.NOTHING_TO_DO]. */
    suspend fun perform(step: ParityStep): String? {
        val random = Random(step.seed)
        environment.now += random.nextLong(1_000L, 120_000L)
        when (step.kind) {
            ParityStepKind.CLOCK -> {
                val minutes = listOf(-600_000L, -1_500L, -60L, -1L, 30L, 300L, 1_440L, 2_880L, 10_080L).random(random)
                environment.now = (environment.now + minutes * 60_000L).coerceAtLeast(StoreParityTest.START)
                log += "clock ${if (minutes < 0) "back" else "ahead"} by ${minutes * if (minutes < 0) -1 else 1} minutes to ${environment.now}"
                return null
            }
            ParityStepKind.PREFERENCES -> {
                environment.imperial = random.nextInt(4) == 0
                environment.autoApply = random.nextBoolean()
                log += "settings: imperial=${environment.imperial}, autoApply=${environment.autoApply}"
                return null
            }
            ParityStepKind.KEEP_BACKUP -> {
                kept = android.export() to ios.export()
                log += "keep a backup"
                return null
            }
            ParityStepKind.SWAP_BACKUPS -> return import("each imports the backup of the other", android.export(), ios.export())
            ParityStepKind.RESTORE_KEPT_BACKUP -> {
                val (androidJson, iosJson) = kept ?: return StoreParityTest.NOTHING_TO_DO
                return import("each imports the kept backup of the other", androidJson, iosJson)
            }
            ParityStepKind.BROKEN_BACKUP -> {
                val broken = listOf<(String) -> String>(
                    { it.dropLast(20) },
                    { it.replaceFirst("\"formatVersion\": 1", "\"formatVersion\": 9") },
                    { it.replaceFirst("\"primaryMuscleGroup\"", "\"unknownField\"") },
                    { it.replaceFirst("\"id\": 2,", "\"id\": 1,") }
                ).random(random)
                return import("each imports a broken backup", broken(android.export()), broken(android.export()), mustBeRefused = true)
            }
            else -> Unit
        }
        val planned = ParityActionGenerator(state, random, environment.now).next(step.kind) ?: return StoreParityTest.NOTHING_TO_DO
        (planned.action as? ParityAction.SwitchDeload)?.let { environment.deload = it.on }
        log += planned.action.toString() + if (planned.mustBeRefused) " (not allowed)" else ""
        return check(planned.action, planned.action, planned.mustBeRefused)
    }

    private suspend fun import(text: String, androidJson: String, iosJson: String, mustBeRefused: Boolean = false): String? {
        log += text
        return check(ParityAction.ImportBackup(iosJson), ParityAction.ImportBackup(androidJson), mustBeRefused)
    }

    private suspend fun check(onAndroid: ParityAction, onIos: ParityAction, mustBeRefused: Boolean): String? {
        val before = state
        val (androidAnswer, iosAnswer) = both(
            { answer { android.perform(onAndroid, androidIds) } },
            { answer { ios.perform(onIos, iosIds) } }
        )
        val answers = "Android ${androidAnswer ?: "accepts"}, iOS ${iosAnswer ?: "accepts"}"
        val name = onAndroid::class.simpleName!!
        val count = answerCounts.getOrPut(name) { IntArray(2) }
        count[if (androidAnswer == null) 0 else 1]++
        compare()?.let { return "$name: $it ($answers)" }
        if (mustBeRefused && (androidAnswer == null || iosAnswer == null)) return "$name must be refused: $answers"
        // If both sides refused to store what was trained, they would agree and the user would lose it.
        if (!mustBeRefused && onAndroid.keepsTraining && (androidAnswer != null || iosAnswer != null)) return "$name must be accepted: $answers"
        // Accepting an outdated suggestion is refused and marks it as outdated. Nothing else may change.
        val expected = if (onAndroid is ParityAction.AcceptSuggestions) {
            before.copy(progressionSuggestions = state.progressionSuggestions)
        } else {
            before
        }
        firstDifference(expected, state)?.let {
            if (androidAnswer != null && iosAnswer != null) return "$name was refused but changed ${it.replace("Android", "before").replace("iOS", "after")}"
        }
        if (onAndroid is ParityAction.StartWorkout && before.workoutSessions.any { it.endTime == null }) {
            // Not the same on purpose: Android opens the running workout, iOS names it as the reason.
            return firstDifference(before, state)?.let { "$name changed data during a workout: $it" }
        }
        if ((androidAnswer == null) != (iosAnswer == null)) return "$name, only one refuses: $answers"
        return null
    }

    /** Logs, corrects or finishes a workout, or brings one back. A valid one of these always goes through. */
    private val ParityAction.keepsTraining
        get() = this is ParityAction.AddSet || this is ParityAction.EditSet || this is ParityAction.DeleteSetAndUndo ||
            this is ParityAction.FinishWorkout || this is ParityAction.EditNotes || this is ParityAction.ImportBackup

    /** Why the action was refused, null if it was not. */
    private suspend fun answer(action: suspend () -> Boolean): String? = try {
        if (action()) null else "refuses"
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        "refuses with ${e::class.simpleName} ${e.message?.lines()?.first()}"
    }

    private suspend fun compare(): String? {
        val androidPayload = android.payload()
        val iosPayload = ios.payload()
        // The same data as after the last step was checked there.
        if (androidPayload == checked?.first && iosPayload == checked?.second) return null
        val (androidProblem, iosProblem) = both(
            {
                problem("Android", androidPayload)
                    ?: ios.importProblem(android.export())?.let { "iOS cannot import the Android backup: $it" }
            },
            {
                problem("iOS", iosPayload)
                    ?: android.importProblem(ios.export())?.let { "Android cannot import the iOS backup: $it" }
            }
        )
        (androidProblem ?: iosProblem)?.let { return it }
        checked = androidPayload to iosPayload

        androidIds = ParityIds(androidPayload)
        iosIds = ParityIds(iosPayload)
        state = androidPayload.withPositions(androidIds)
        return firstDifference(state, iosPayload.withPositions(iosIds))
    }

    private fun problem(side: String, payload: BackupPayloadV1): String? {
        val errors = BackupPayloadValidator.validate(payload, CURRENT_BACKUP_SCHEMA_VERSION).errors
        if (errors.isNotEmpty()) return "$side stores invalid data: ${errors.take(3)}"
        val repeated = payload.repeatedSetNumbers()
        return if (repeated.isEmpty()) null else "$side has set numbers twice: ${repeated.take(3)}"
    }

    /** The sides share nothing, so the work of both runs at the same time on the two cores of the CI. */
    private suspend fun <T> both(android: suspend () -> T, ios: suspend () -> T): Pair<T, T> = withContext(Dispatchers.Default) {
        val onIos = async { ios() }
        android() to onIos.await()
    }
}
