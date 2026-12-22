#!/usr/bin/env python3
"""Invented demo data for the store screenshots, as a backup that Thrym can import.

usage: demo-backup.py --lang en --state ready --now 2026-12-12T09:41 --timezone Europe/Berlin OUT.json

17 weeks of a push/pull/legs rotation with round weights. The same arguments always give the
same file. States:

  ready    everything done up to the last push workout, pull is next
  coach    the same, but the last workouts carry their plan targets, so the coach has suggestions
  running  a push workout runs since 12 minutes, 2 of 4 bench press sets are logged
"""
import argparse
import datetime as dt
import json
import pathlib
import random
import re
import zoneinfo

REPO = pathlib.Path(__file__).resolve().parents[3]
CATALOG = REPO / "shared/src/commonMain/kotlin/com/thrym/shared/store/DefaultExerciseCatalog.kt"

# Push, pull, legs as in the plan templates of the app (plan_template_day_*), then the meta plan.
NAMES = {
    "en": ("Push", "Pull", "Legs", "Push Pull Legs"),
    "de": ("Push", "Pull", "Beine", "Push Pull Beine"),
    "fr": ("Push", "Pull", "Jambes", "Push Pull Legs"),
    "es": ("Push", "Pull", "Piernas", "Push Pull Legs"),
    "pt": ("Push", "Pull", "Pernas", "Push Pull Legs"),
    "ru": ("Жим", "Тяга", "Ноги", "Жим Тяга Ноги"),
    "zh": ("推", "拉", "腿", "推拉腿"),
    "ja": ("プッシュ", "プル", "脚", "プッシュ・プル・レッグ"),
}
PUSH, PULL, LEGS = 1, 2, 3
BENCH_PRESS, SQUAT = 1, 26
WEEKS = 17
DELOAD_WEEK = 9
BENCH = [82.5, 85, 85, 87.5, 87.5, 90, 90, 92.5, 92.5, 85, 92.5, 95, 95, 97.5, 97.5, 97.5, 100]
SQUATS = [95, 97.5, 100, 102.5, 105, 107.5, 110, 110, 112.5, 100, 115, 117.5, 120, 122.5, 125, 127.5, 130]
MANUAL = {"scheme": "MANUAL"}


def linear(kg):
    return {"scheme": "LINEAR", "incrementValue": kg, "incrementUnit": "METRIC", "incrementKg": kg, "ruleRevision": 2}


def double(kg, low, high):
    return {**linear(kg), "scheme": "DOUBLE", "minReps": low, "maxReps": high}


def ramp(first, last, step):
    """Weights that grow over the weeks in steps the gym has."""
    weights = [
        round((first + (last - first) * (week / (WEEKS - 1)) ** 0.9) / step) * step
        for week in range(WEEKS)
    ]
    return weights[:-1] + [last]


# exercise id, sets, reps, weight per week, progression
PLANS = {
    PUSH: [
        (BENCH_PRESS, 4, 6, BENCH, linear(2.5)),
        (4, 3, 10, ramp(24, 32, 2), MANUAL),
        (44, 3, 8, ramp(47.5, 57.5, 2.5), linear(2.5)),
        (47, 3, 12, ramp(8, 12, 2), double(2.0, 12, 15)),
        (62, 3, 12, ramp(22.5, 32.5, 2.5), MANUAL),
    ],
    PULL: [
        (13, 4, 8, ramp(67.5, 85, 2.5), MANUAL),
        (17, 3, 10, ramp(60, 75, 5), MANUAL),
        (19, 3, 10, ramp(55, 70, 5), MANUAL),
        (24, 3, 15, ramp(17.5, 25, 2.5), MANUAL),
        (55, 3, 10, ramp(25, 35, 2.5), MANUAL),
    ],
    LEGS: [
        (SQUAT, 4, 5, SQUATS, linear(2.5)),
        (28, 3, 8, ramp(80, 110, 5), MANUAL),
        (30, 3, 10, ramp(150, 200, 10), MANUAL),
        (37, 3, 12, ramp(40, 55, 5), MANUAL),
        (77, 4, 12, ramp(70, 90, 5), MANUAL),
    ],
}


def millis(moment):
    return int(moment.timestamp() * 1000)


def catalog():
    pattern = r'exercise\((\d+), "([^"]*)", "([^"]*)", "([^"]*)", "([^"]*)"\)'
    exercises = [
        {"id": int(number), "name": name, "primaryMuscleGroup": primary,
         "secondaryMuscleGroups": secondary, "category": category, "isCustom": False}
        for number, name, primary, secondary, category in re.findall(pattern, CATALOG.read_text(encoding="utf-8"))
    ]
    used = {entry[0] for entries in PLANS.values() for entry in entries}
    assert used <= {exercise["id"] for exercise in exercises}, "exercise catalog not readable"
    return exercises


def records(sessions, sets):
    """Personal records by the rules of PersonalRecordRebuilder."""
    finished = {session["id"] for session in sessions if session["endTime"]}
    result = []
    for exercise in sorted({entry["exerciseId"] for entry in sets}):
        done = [
            entry for entry in sets
            if entry["exerciseId"] == exercise and entry["setType"] != "WARMUP" and entry["sessionId"] in finished
        ]

        def one_rep_max(entry):
            return entry["weightKg"] * (1 + entry["reps"] / 30)

        volume, last = {}, {}
        for entry in done:
            volume[entry["sessionId"]] = volume.get(entry["sessionId"], 0) + entry["weightKg"] * entry["reps"]
            last[entry["sessionId"]] = entry["completedAt"]
        heaviest = max(done, key=lambda entry: (entry["weightKg"], entry["completedAt"]))
        longest = max(done, key=lambda entry: (entry["reps"], entry["completedAt"]))
        strongest = max(done, key=lambda entry: (one_rep_max(entry), -entry["completedAt"]))
        biggest = max(volume, key=lambda session: (volume[session], session))
        for kind, value, moment in (
            ("MAX_WEIGHT", heaviest["weightKg"], heaviest["completedAt"]),
            ("MAX_REPS", float(longest["reps"]), longest["completedAt"]),
            ("MAX_E1RM", one_rep_max(strongest), strongest["completedAt"]),
            ("MAX_VOLUME", volume[biggest], last[biggest]),
        ):
            result.append({"id": len(result) + 1, "exerciseId": exercise, "type": kind, "value": value, "achievedAt": moment})
    return result


def build(lang, state, now):
    rng = random.Random(7)
    names = dict(zip((PUSH, PULL, LEGS), NAMES[lang]))
    created = millis(now - dt.timedelta(days=125))
    sessions, sets, targets = [], [], []

    def add_set(session, exercise, number, reps, weight, moment, kind="NORMAL", rpe=None, target=None):
        sets.append({
            "id": len(sets) + 1, "sessionId": session, "exerciseId": exercise, "setNumber": number,
            "reps": reps, "weightKg": float(weight), "setType": kind, "completedAt": millis(moment),
            "rpe": rpe, "planTargetSnapshotId": target,
        })

    def add_target(session, plan, order):
        exercise, count, reps, weights, progression = PLANS[plan][order]
        targets.append({
            "id": len(targets) + 1, "sessionId": session, "planId": plan, "exerciseId": exercise, "orderIndex": order,
            "target": {"sets": count, "reps": reps, "weightKg": float(weights[-1])}, "progression": progression,
        })
        return targets[-1]["id"]

    # Legs, push and pull per week. This week: legs 4 days ago, push 2 days ago, pull is next.
    schedule = []
    for week in range(WEEKS):
        back = 7 * (WEEKS - 1 - week)
        schedule += [(back + 4, LEGS, week), (back + 2, PUSH, week)] + ([(back, PULL, week)] if back else [])
    if state == "running":
        schedule.remove((2, PUSH, WEEKS - 1))
    schedule.sort(reverse=True)

    for back, plan, week in schedule:
        start = (now - dt.timedelta(days=back)).replace(hour=17, minute=rng.randint(25, 55), second=rng.randint(0, 59))
        session, moment, this_week = len(sessions) + 1, start + dt.timedelta(minutes=3), back < 7
        for order, (exercise, count, reps, weights, _) in enumerate(PLANS[plan]):
            target = add_target(session, plan, order) if state == "coach" and this_week else None
            number = 1
            if exercise == SQUAT:
                for weight, warmup_reps in ((60, 8), (90, 5)):
                    add_set(session, exercise, number, warmup_reps, weight, moment, "WARMUP", target=target)
                    number += 1
                    moment += dt.timedelta(seconds=100)
            for index in range(count):
                missed = 0
                if not this_week and index == count - 1:
                    missed = rng.choice([0, 0, 1, 1])
                    if week == DELOAD_WEEK and exercise in (BENCH_PRESS, SQUAT):
                        missed = 0
                rpe = min(9.0, 7.0 + 0.5 * index + (0 if this_week else 0.5))
                add_set(session, exercise, number, reps - missed, weights[week], moment, rpe=rpe, target=target)
                number += 1
                moment += dt.timedelta(seconds=rng.randint(140, 200) if order == 0 else rng.randint(105, 150))
            moment += dt.timedelta(seconds=90)
        sessions.append({
            "id": session, "startTime": millis(start), "endTime": millis(moment),
            "durationSeconds": int((moment - start).total_seconds()), "name": names[plan], "notes": "",
            "planId": plan, "metaPlanId": 1, "isDeload": False,
        })

    finished_records = records(sessions, sets)
    if state == "running":
        session = len(sessions) + 1
        sessions.append({
            "id": session, "startTime": millis(now - dt.timedelta(minutes=12)), "endTime": None, "durationSeconds": 0,
            "name": names[PUSH], "notes": "", "planId": PUSH, "metaPlanId": 1, "isDeload": False,
        })
        first = [add_target(session, PUSH, order) for order in range(len(PLANS[PUSH]))][0]
        for number, minutes in ((1, 7), (2, 4)):
            add_set(session, BENCH_PRESS, number, 6, BENCH[-1], now - dt.timedelta(minutes=minutes), target=first)

    plan_exercises = [
        (plan, order, *entry) for plan, entries in PLANS.items() for order, entry in enumerate(entries)
    ]
    return {
        "formatVersion": 1, "schemaVersion": 19, "appVersion": "1.5.0", "exportedAtEpochMillis": millis(now),
        "exercises": catalog(), "workoutSessions": sessions, "workoutSets": sets,
        "trainingPlans": [{"id": plan, "name": name, "createdAt": created} for plan, name in names.items()],
        "planExercises": [
            {"id": index + 1, "planId": plan, "exerciseId": exercise, "orderIndex": order, "targetSets": count,
             "targetReps": reps, "targetWeightKg": float(weights[-1]), "progression": progression}
            for index, (plan, order, exercise, count, reps, weights, progression) in enumerate(plan_exercises)
        ],
        "personalRecords": finished_records,
        "metaTrainingPlans": [{"id": 1, "name": NAMES[lang][3], "createdAt": created}],
        "metaPlanItems": [
            {"id": plan, "metaPlanId": 1, "trainingPlanId": plan, "orderIndex": plan - 1} for plan in names
        ],
        "workoutPlanTargets": targets,
    }


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--lang", choices=NAMES, required=True)
    parser.add_argument("--state", choices=("ready", "coach", "running"), required=True)
    parser.add_argument("--now", type=dt.datetime.fromisoformat, required=True, help="local time of the phone")
    parser.add_argument("--timezone", type=zoneinfo.ZoneInfo, required=True, help="timezone of the phone")
    parser.add_argument("output", type=pathlib.Path)
    args = parser.parse_args()
    payload = build(args.lang, args.state, args.now.replace(tzinfo=args.timezone))
    args.output.write_text(json.dumps(payload, ensure_ascii=False, separators=(",", ":")), encoding="utf-8")


if __name__ == "__main__":
    main()
