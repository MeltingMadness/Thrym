package com.thrym.shared.analytics

import com.thrym.shared.model.MuscleGroup

/** Weekly volume landmarks of a muscle group in weighted work sets: MEV <= MAV <= MRV. */
data class MuscleVolumeLandmark(val mev: Double, val mav: Double, val mrv: Double) {
    init {
        require(mev >= 0.0 && mav >= mev && mrv >= mav) {
            "Landmarks must satisfy MEV <= MAV <= MRV (got $mev / $mav / $mrv)"
        }
    }
}

/**
 * Weekly volume landmarks (MEV/MAV/MRV) per muscle group, in weighted work sets: a set counts 1.0
 * for the primary and 0.5 for each secondary group. Android (`MuscleVolumeCalculator` in
 * core/common) and the shared analytics read the same values from here.
 *
 * The values follow common hypertrophy volume recommendations, rounded to whole sets, with MAV as
 * a single target inside the recommended range:
 *
 * - [MuscleGroup.QUADRIZEPS] 8 / 15 / 20: Renaissance Periodization's volume landmarks for the
 *   quads (MEV about 8, MAV about 12–18, MRV about 20 sets per week; Israetel, Hoffmann, Smith,
 *   "Scientific Principles of Hypertrophy Training", RP 2021).
 * - [MuscleGroup.BEINBIZEPS] 4 / 10 / 16: lower than the quads, because the hamstrings recover
 *   worse from the long stretch under load and get a lot of indirect work from hinges and squats.
 *   RP names at least 4 direct sets as MEV and an MRV of about 12 (two sessions) to 16 (three
 *   sessions) per week (https://rpstrength.com/hamstring-training-tips-hyprtrophy/,
 *   https://help.rpstrength.com/hc/en-us/articles/32432689278999-Hamstrings); older RP tables give
 *   MAV 10–16.
 * - [MuscleGroup.BEINE], the legacy group from before the split, keeps its old values so old data
 *   is rated as before.
 */
object MuscleVolumeLandmarks {
    /** Landmarks of [group]. Total over the enum: a new group does not compile without values. */
    fun forGroup(group: MuscleGroup): MuscleVolumeLandmark = when (group) {
        // Large groups
        MuscleGroup.BRUST -> MuscleVolumeLandmark(mev = 10.0, mav = 16.0, mrv = 22.0)
        MuscleGroup.RUECKEN -> MuscleVolumeLandmark(mev = 10.0, mav = 16.0, mrv = 22.0)
        MuscleGroup.BEINE -> MuscleVolumeLandmark(mev = 10.0, mav = 16.0, mrv = 22.0)
        MuscleGroup.QUADRIZEPS -> MuscleVolumeLandmark(mev = 8.0, mav = 15.0, mrv = 20.0)
        // Medium groups
        MuscleGroup.SCHULTERN -> MuscleVolumeLandmark(mev = 8.0, mav = 12.0, mrv = 18.0)
        MuscleGroup.GESAESS -> MuscleVolumeLandmark(mev = 8.0, mav = 12.0, mrv = 18.0)
        MuscleGroup.BEINBIZEPS -> MuscleVolumeLandmark(mev = 4.0, mav = 10.0, mrv = 16.0)
        // Small groups
        MuscleGroup.BIZEPS -> MuscleVolumeLandmark(mev = 6.0, mav = 10.0, mrv = 16.0)
        MuscleGroup.TRIZEPS -> MuscleVolumeLandmark(mev = 6.0, mav = 10.0, mrv = 16.0)
        MuscleGroup.WADEN -> MuscleVolumeLandmark(mev = 6.0, mav = 10.0, mrv = 16.0)
        MuscleGroup.UNTERARME -> MuscleVolumeLandmark(mev = 6.0, mav = 10.0, mrv = 16.0)
        MuscleGroup.CORE -> MuscleVolumeLandmark(mev = 6.0, mav = 10.0, mrv = 16.0)
    }
}
