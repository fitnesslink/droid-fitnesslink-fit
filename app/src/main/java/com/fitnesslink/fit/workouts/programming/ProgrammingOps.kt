package com.fitnesslink.fit.workouts.programming

import com.fitnesslink.fit.model.DistanceUnit
import com.fitnesslink.fit.model.ExerciseGroupType
import com.fitnesslink.fit.model.ProgramMetric
import com.fitnesslink.fit.model.TaskRow
import com.fitnesslink.fit.model.TaskSetConfig
import com.fitnesslink.fit.model.WorkoutTask
import com.fitnesslink.fit.workouts.WorkoutRowOps
import kotlin.math.roundToInt

// Pure task / row transformations behind the exercise programming card, block
// rounds, ungroup and member removal (Master Workout PRD §10, §11, §19.5;
// contract §3, §5, §8). 1:1 ports of the static helpers in iOS
// `WorkoutEditorViewModel+Programming.swift` so both platforms produce the
// same data for the same edits. The view model's extension functions in
// `viewmodel/WorkoutEditorViewModelProgramming.kt` apply them to the draft.

object ProgrammingOps {

    // MARK: - Metric values

    /** Task-level target of [metric] (weight in lbs, duration in seconds); null when unset / 0. */
    fun value(metric: ProgramMetric, task: WorkoutTask): Double? = when (metric) {
        ProgramMetric.REPS -> task.reps.takeIf { it > 0 }?.toDouble()
        ProgramMetric.WEIGHT -> task.weightKg?.takeIf { it > 0 }?.toDouble()
        ProgramMetric.DURATION -> task.durationSeconds?.takeIf { it > 0 }?.toDouble()
        ProgramMetric.DISTANCE -> task.distance
        ProgramMetric.RPE -> task.targetRpe?.toDouble()
        ProgramMetric.SPEED -> task.speed
        ProgramMetric.INCLINE -> task.incline
        ProgramMetric.RESISTANCE -> task.resistance
    }

    /** Per-set / per-round target of [metric]; null for the exercise-level keys (speed / incline / resistance). */
    fun value(metric: ProgramMetric, config: TaskSetConfig): Double? = when (metric) {
        ProgramMetric.REPS -> config.reps.takeIf { it > 0 }?.toDouble()
        ProgramMetric.WEIGHT -> config.weightKg?.takeIf { it > 0 }
        ProgramMetric.DURATION -> config.durationSeconds?.takeIf { it > 0 }?.toDouble()
        ProgramMetric.DISTANCE -> config.distance
        ProgramMetric.RPE -> config.targetRpe?.toDouble()
        ProgramMetric.SPEED, ProgramMetric.INCLINE, ProgramMetric.RESISTANCE -> null
    }

    private fun clampRpe(v: Double): Int = minOf(10, maxOf(1, v.roundToInt()))

    /**
     * Set the task-level target of [metric] (≤ 0 / null clears). In uniform
     * mode ([WorkoutTask.sameAcrossSets]) the per-set copies follow.
     */
    fun withValue(task: WorkoutTask, metric: ProgramMetric, value: Double?): WorkoutTask {
        val v = value?.takeIf { it > 0 }
        var t = when (metric) {
            ProgramMetric.REPS -> task.copy(reps = (v ?: 0.0).roundToInt())
            ProgramMetric.WEIGHT -> task.copy(weightKg = v?.roundToInt())
            ProgramMetric.DURATION -> task.copy(durationSeconds = v?.roundToInt())
            ProgramMetric.DISTANCE -> task.copy(
                distance = v,
                distanceUnit = if (v == null) task.distanceUnit else (task.distanceUnit ?: DistanceUnit.current.label)
            )
            ProgramMetric.RPE -> task.copy(targetRpe = v?.let(::clampRpe))
            ProgramMetric.SPEED -> task.copy(speed = v)
            ProgramMetric.INCLINE -> task.copy(incline = v)
            ProgramMetric.RESISTANCE -> task.copy(resistance = v)
        }
        if (t.sameAcrossSets && metric.supportsPerSet) {
            val unit = t.distanceUnit
            t = t.copy(setConfigs = t.setConfigs.map { withValue(it, metric, value, unit) })
        }
        return refreshMetricCache(t)
    }

    /** Set one per-set / per-round target; exercise-level keys are ignored. */
    fun withValue(config: TaskSetConfig, metric: ProgramMetric, value: Double?, distanceUnit: String?): TaskSetConfig {
        val v = value?.takeIf { it > 0 }
        return when (metric) {
            ProgramMetric.REPS -> config.copy(reps = (v ?: 0.0).roundToInt())
            ProgramMetric.WEIGHT -> config.copy(weightKg = v?.let { Math.round(it).toDouble() })
            ProgramMetric.DURATION -> config.copy(durationSeconds = v?.roundToInt())
            ProgramMetric.DISTANCE -> config.copy(distance = v, distanceUnit = if (v == null) null else (distanceUnit ?: DistanceUnit.current.label))
            ProgramMetric.RPE -> config.copy(targetRpe = v?.let(::clampRpe))
            ProgramMetric.SPEED, ProgramMetric.INCLINE, ProgramMetric.RESISTANCE -> config
        }
    }

    /** One set config carrying the task-level targets ([carrying] keeps its id and drop / warm-up flags). */
    fun uniformConfig(task: WorkoutTask, number: Int, carrying: TaskSetConfig? = null): TaskSetConfig {
        val metrics = ProgramMetrics.resolved(task)
        val c = TaskSetConfig(
            setNumber = number,
            reps = if (metrics.contains(ProgramMetric.REPS) || !task.usesDuration) task.reps else 0,
            weightKg = task.weightKg?.toDouble(),
            durationSeconds = if (metrics.contains(ProgramMetric.DURATION) || task.usesDuration) task.durationSeconds else null,
            distance = task.distance,
            distanceUnit = if (task.distance == null) null else task.distanceUnit,
            targetRpe = task.targetRpe
        )
        return if (carrying != null) c.copy(id = carrying.id, isDropSet = carrying.isDropSet, isWarmup = carrying.isWarmup) else c
    }

    /** Keeps the legacy `metric` cache string ("3 x 10 @ 30 lbs") in step. */
    fun refreshMetricCache(task: WorkoutTask): WorkoutTask = task.copy(
        metric = WorkoutRowOps.formatMetric(task.usesDuration, maxOf(task.sets, 1), task.reps, task.durationSeconds, task.weightKg?.toDouble())
    )

    // MARK: - Metric list

    /**
     * Show exactly [metrics] on the card: persist the list, derive the primary
     * (duration only when reps aren't shown) and clear the targets of metrics
     * no longer shown. Empty is a no-op (min 1 metric).
     */
    fun applyMetricList(task: WorkoutTask, metrics: List<ProgramMetric>): WorkoutTask {
        if (metrics.isEmpty()) return task
        var t = task.copy(programmedMetrics = metrics, usesDuration = ProgramMetrics.usesDuration(metrics))
        for (m in ProgramMetric.entries) {
            if (metrics.contains(m)) continue
            t = withValue(t, m, null)
            if (!t.sameAcrossSets && m.supportsPerSet) {
                val unit = t.distanceUnit
                t = t.copy(setConfigs = t.setConfigs.map { withValue(it, m, null, unit) })
            }
        }
        return t
    }

    /** A newly shown primary target starts at a usable value (10 reps / 30 sec) rather than 0. */
    fun seedMissingPrimary(task: WorkoutTask): WorkoutTask {
        val metrics = ProgramMetrics.resolved(task)
        var t = task
        if (metrics.contains(ProgramMetric.REPS) && t.reps <= 0) t = withValue(t, ProgramMetric.REPS, 10.0)
        if (metrics.contains(ProgramMetric.DURATION) && (t.durationSeconds ?: 0) <= 0) t = withValue(t, ProgramMetric.DURATION, 30.0)
        if (!t.sameAcrossSets) {
            val reps = maxOf(1, t.reps)
            val dur = t.durationSeconds ?: 30
            t = t.copy(setConfigs = t.setConfigs.map { c ->
                var out = c
                if (metrics.contains(ProgramMetric.REPS) && out.reps <= 0) out = out.copy(reps = reps)
                if (metrics.contains(ProgramMetric.DURATION) && (out.durationSeconds ?: 0) <= 0) out = out.copy(durationSeconds = dur)
                out
            })
        }
        return t
    }

    fun addingMetric(task: WorkoutTask, metric: ProgramMetric): WorkoutTask {
        val next = ProgramMetrics.adding(metric, ProgramMetrics.resolved(task))
        return refreshMetricCache(seedMissingPrimary(applyMetricList(task, next)))
    }

    fun removingMetric(task: WorkoutTask, metric: ProgramMetric): WorkoutTask {
        val current = ProgramMetrics.resolved(task)
        if (current.size <= 1) return task
        return refreshMetricCache(seedMissingPrimary(applyMetricList(task, ProgramMetrics.removing(metric, current))))
    }

    // MARK: - Sets, presets, per-set editing

    /** Sets stepper (individual exercises), 1…20. New sets copy the last set. */
    fun resizeSets(task: WorkoutTask, sets: Int): WorkoutTask {
        val n = minOf(20, maxOf(1, sets))
        var t = task.copy(sets = n)
        t = if (t.sameAcrossSets || t.setConfigs.isEmpty()) {
            val old = t.setConfigs
            t.copy(setConfigs = (1..n).map { i -> uniformConfig(t, i, old.firstOrNull { it.setNumber == i }) })
        } else {
            t.copy(setConfigs = GroupingRules.resized(t.setConfigs, n))
        }
        return refreshMetricCache(t)
    }

    /** Quick Programming chip (PRD §10.5): sets + primary target only — never weight, rest or instructions. */
    fun applyQuickPreset(task: WorkoutTask, preset: QuickProgrammingPreset): WorkoutTask {
        val primary = if (preset.timed) ProgramMetric.DURATION else ProgramMetric.REPS
        var t = withValue(resizeSets(task, preset.sets), primary, preset.value.toDouble())
        if (!t.sameAcrossSets) {
            val unit = t.distanceUnit
            t = t.copy(setConfigs = t.setConfigs.map { withValue(it, primary, preset.value.toDouble(), unit) })
        }
        return refreshMetricCache(t)
    }

    /**
     * "Edit Each Set Individually" / "Edit Each Round Individually". On: one
     * config per set ([count] = sets, or the block's rounds) seeded from the
     * card's targets. Off: set 1's targets become the card's targets again
     * (grouped members drop their per-round rows).
     */
    fun editIndividually(task: WorkoutTask, on: Boolean, count: Int, grouped: Boolean): WorkoutTask {
        val n = maxOf(1, count)
        var t = task
        if (on) {
            if (!t.sameAcrossSets) return t
            val old = t.setConfigs
            t = t.copy(sameAcrossSets = false)
            val base = t
            t = t.copy(setConfigs = (1..n).map { i -> uniformConfig(base, i, old.firstOrNull { it.setNumber == i }) })
        } else {
            if (t.sameAcrossSets) return t
            val first = t.setConfigs.minByOrNull { it.setNumber }
            t = t.copy(sameAcrossSets = true)
            if (first != null) {
                for (m in ProgramMetrics.resolved(t)) if (m.supportsPerSet) t = withValue(t, m, value(m, first))
            }
            val base = t
            t = t.copy(setConfigs = if (grouped) emptyList() else (1..maxOf(1, base.sets)).map { uniformConfig(base, it) })
        }
        return refreshMetricCache(t)
    }

    // MARK: - New / replaced exercise (PRD §10.3, §19.5)

    /**
     * Seed a freshly made movement task with its contextual metrics. Rep
     * exercises keep the 3 × 10 seed; timed ones become 3 × 30 sec and cardio
     * (duration + distance) one 10-minute set.
     */
    fun applyDefaultProgramming(task: WorkoutTask, equipment: List<String>): WorkoutTask {
        val metrics = ProgramMetrics.defaults(task.name, equipment)
        var t = task.copy(programmedMetrics = metrics, usesDuration = ProgramMetrics.usesDuration(metrics))
        if (t.usesDuration) {
            val cardio = metrics.contains(ProgramMetric.DISTANCE)
            t = t.copy(sets = if (cardio) 1 else 3, reps = 0, durationSeconds = if (cardio) 600 else 30)
        }
        val base = t
        t = t.copy(setConfigs = (1..maxOf(1, base.sets)).map { uniformConfig(base, it) })
        return refreshMetricCache(t)
    }

    /**
     * Replace Exercise keeps sets / rounds and the targets of metric keys the
     * new exercise also uses; Instructions are exercise-specific and cleared.
     * The caller swaps the movement identity / media.
     */
    fun applyReplacementProgramming(task: WorkoutTask, newName: String, equipment: List<String>): WorkoutTask {
        val old = ProgramMetrics.resolved(task)
        val defaults = ProgramMetrics.defaults(newName, equipment)
        val next = ProgramMetrics.afterReplacement(old, defaults)
        val t = seedMissingPrimary(applyMetricList(task, next)).copy(instructions = null)
        return refreshMetricCache(t)
    }

    // MARK: - Blocks (PRD §11)

    /**
     * Superset / circuit member at grouping time: sets mirror the shared
     * rounds, per-round targets extend by copying the last set, and the
     * member's own rest between sets is cleared (the block's Rest Between
     * Rounds owns recovery).
     */
    fun prepareBlockMember(task: WorkoutTask, rounds: Int): WorkoutTask {
        val n = maxOf(1, rounds)
        var t = task.copy(sets = n, restSeconds = 0, rest = "")
        if (!t.sameAcrossSets) {
            val base = t
            t = t.copy(setConfigs = if (t.setConfigs.isEmpty()) (1..n).map { uniformConfig(base, it) } else GroupingRules.resized(t.setConfigs, n))
        }
        return t
    }

    /**
     * Post-process a freshly grouped superset / circuit row (PRD §11.6): the
     * shared rounds are the MAX of the members' set counts [memberSetCounts]
     * (no confirm), every member follows, Rest Between Rounds defaults to 60 sec.
     * Interval rows are returned unchanged.
     */
    fun withSharedRounds(row: TaskRow, memberSetCounts: List<Int>): TaskRow {
        if (row.isInterval) return row
        val rounds = GroupingRules.sharedRounds(memberSetCounts)
        val lead = row.task?.let {
            prepareBlockMember(it, rounds).copy(rounds = rounds, totalRounds = rounds, roundRestSeconds = it.roundRestSeconds ?: 60)
        }
        return row.copy(
            task = lead, totalRounds = rounds, rounds = "$rounds rounds",
            advancedTasks = row.advancedTasks.map { prepareBlockMember(it, rounds).copy(rounds = rounds, totalRounds = rounds) }
        )
    }

    private fun resizeBlockMember(task: WorkoutTask, rounds: Int): WorkoutTask {
        var t = task.copy(sets = rounds, rounds = rounds, totalRounds = rounds)
        if (!t.sameAcrossSets) {
            val base = t
            t = t.copy(setConfigs = if (t.setConfigs.isEmpty()) (1..rounds).map { uniformConfig(base, it) } else GroupingRules.resized(t.setConfigs, rounds))
        }
        return t
    }

    /** Shared rounds for a superset / circuit (1…50): every member follows; added rounds copy each member's last round. */
    fun withBlockRounds(row: TaskRow, rounds: Int): TaskRow {
        if (row.isInterval) return row
        val n = minOf(50, maxOf(1, rounds))
        return row.copy(
            task = row.task?.let { resizeBlockMember(it, n) },
            advancedTasks = row.advancedTasks.map { resizeBlockMember(it, n) },
            totalRounds = n, rounds = "$n rounds"
        )
    }

    /** True when lowering a superset / circuit to [rounds] drops a customized per-round target (confirm first). */
    fun roundsDecreaseNeedsConfirm(row: TaskRow, rounds: Int): Boolean =
        (listOfNotNull(row.task) + row.advancedTasks).any { GroupingRules.dropsCustomizedRounds(it, rounds) }

    /**
     * A block member turned back into an individual exercise (PRD §11.9):
     * superset / circuit rounds become sets; metrics + instructions stay;
     * block rest and interval timing are dropped (not converted).
     */
    fun ungroupedMember(member: WorkoutTask, row: TaskRow): WorkoutTask {
        val wasInterval = row.isInterval || member.isInterval
        val sets = if (!wasInterval) {
            val r = if (row.totalRounds > 0) row.totalRounds else (member.rounds ?: maxOf(member.totalRounds, member.sets))
            maxOf(1, r)
        } else maxOf(1, member.sets)
        var t = member.copy(
            sets = sets, rounds = null, totalRounds = 0, groupId = "",
            isSuperset = false, isCircuit = false, isInterval = false, roundRestSeconds = null,
            intervalMode = null, intervalWorkSeconds = null, intervalRestSeconds = null, intervalWindowSeconds = null,
            intervalSets = null, intervalSetRestSeconds = null, intervalSequence = null, coachNotes = null,
            restTypeId = null, restMovementId = null, restMovementName = null,
            restMovementThumbnailId = null, restMovementThumbnailUrl = null,
            restMovementVideoId = null, restMovementVideoUrl = null, restMovementVideoStatus = null,
            restMovementPhoneVideoId = null, restMovementPhoneVideoUrl = null, restMovementPhoneVideoStatus = null
        )
        t = if (t.sameAcrossSets || t.setConfigs.isEmpty()) {
            val old = t.setConfigs
            val base = t.copy(sameAcrossSets = true)
            base.copy(setConfigs = (1..base.sets).map { i -> uniformConfig(base, i, old.firstOrNull { it.setNumber == i }) })
        } else {
            t.copy(setConfigs = GroupingRules.resized(t.setConfigs, t.sets))
        }
        return refreshMetricCache(t)
    }

    /** Ungroup the block led by [leadTaskId]: members become individual rows in place, order preserved. */
    fun ungrouped(rows: List<TaskRow>, leadTaskId: String): List<TaskRow> {
        val idx = rows.indexOfFirst { it.task?.id == leadTaskId }
        if (idx < 0) return rows
        val row = rows[idx]
        val members = listOfNotNull(row.task) + row.advancedTasks
        val out = rows.toMutableList()
        out.removeAt(idx)
        out.addAll(idx, members.map { TaskRow(task = ungroupedMember(it, row)) })
        return out
    }

    /** What removing a member of a block asks first (PRD §11.10). */
    enum class MemberRemoval {
        /** Remove without asking (circuit of 4+, interval with 2+). */
        DIRECT,
        /** Superset (or a legacy 2-exercise circuit): Replace Exercise or Ungroup. */
        SUPERSET,
        /** Circuit of 3 would drop to 2: Replace Exercise or Convert to Superset. */
        CIRCUIT_TO_SUPERSET,
        /** The interval's only exercise: Replace Exercise or Remove Interval. */
        LAST_INTERVAL_EXERCISE
    }

    fun memberRemoval(row: TaskRow): MemberRemoval {
        val count = (if (row.task == null) 0 else 1) + row.advancedTasks.size
        if (row.isInterval) return if (count <= 1) MemberRemoval.LAST_INTERVAL_EXERCISE else MemberRemoval.DIRECT
        if (row.isSuperset || count <= 2) return MemberRemoval.SUPERSET
        if (count == 3) return MemberRemoval.CIRCUIT_TO_SUPERSET
        return MemberRemoval.DIRECT
    }

    /** Re-flag a circuit row (and its members) as a superset; rounds, round rest and targets unchanged. */
    fun convertedToSuperset(row: TaskRow): TaskRow = row.copy(
        isCircuit = false, isSuperset = true, advanced = ExerciseGroupType.Superset.label,
        task = row.task?.copy(isCircuit = false, isSuperset = true),
        advancedTasks = row.advancedTasks.map { it.copy(isCircuit = false, isSuperset = true) }
    )

    /**
     * Move a member onto another member's slot inside the same block. When
     * the lead changes, the lead-owned block config migrates to the new lead.
     */
    fun reorderedMember(row: TaskRow, draggedTaskId: String, ontoTaskId: String): TaskRow {
        val lead = row.task ?: return row
        if (draggedTaskId == ontoTaskId) return row
        val members = (listOf(lead) + row.advancedTasks).toMutableList()
        val from = members.indexOfFirst { it.id == draggedTaskId }
        val to = members.indexOfFirst { it.id == ontoTaskId }
        if (from < 0 || to < 0) return row
        members.add(to, members.removeAt(from))
        if (members[0].id != lead.id) {
            val oldIdx = members.indexOfFirst { it.id == lead.id }
            if (oldIdx >= 0) {
                val (demoted, promoted) = WorkoutRowOps.migrateGroupLeadConfig(members[oldIdx], members[0])
                // Rounds live on the lead too.
                members[oldIdx] = demoted
                members[0] = promoted.copy(rounds = lead.rounds ?: promoted.rounds, totalRounds = maxOf(lead.totalRounds, promoted.totalRounds))
            }
        }
        return row.copy(task = members[0], advancedTasks = members.drop(1))
    }
}
