package com.thrym.app.presentation.workout

import com.thrym.shared.gamification.LevelCurve
import com.thrym.shared.gamification.LevelUp
import com.thrym.shared.gamification.LevelUpKind
import com.thrym.shared.gamification.SessionCelebration
import com.thrym.shared.gamification.XpEntry
import com.thrym.shared.gamification.XpSource

/**
 * The celebration as text for the saved state, "340|TIER|TRAINING:1:100,RECORD:1:40": the XP sum
 * after the workout, the level-up if there is one, and the breakdown. Everything else follows
 * from these.
 */
internal fun SessionCelebration.toSavedState(): String = listOf(
    after.totalXp.toString(),
    levelUp?.kind?.name.orEmpty(),
    entries.joinToString(",") { "${it.source.name}:${it.count}:${it.xp}" }
).joinToString("|")

/** Reads [toSavedState] back; null for a text it cannot read. */
internal fun celebrationFromSavedState(saved: String): SessionCelebration? = runCatching {
    val (total, kind, rows) = saved.split("|")
    val entries = rows.split(",").filter { it.isNotEmpty() }.map { row ->
        val (source, count, xp) = row.split(":")
        XpEntry(XpSource.valueOf(source), count.toInt(), xp.toInt())
    }
    val xp = entries.sumOf { it.xp }
    val after = LevelCurve.progress(total.toLong())
    SessionCelebration(
        xp = xp,
        entries = entries,
        before = LevelCurve.progress(after.totalXp - xp),
        after = after,
        levelUp = kind.takeIf { it.isNotEmpty() }?.let { LevelUp(LevelUpKind.valueOf(it), after) }
    )
}.getOrNull()
