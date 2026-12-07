package com.avito.teamcity.metric

import com.avito.android.graphite.GraphiteMetric
import com.avito.graphite.series.SeriesName
import com.avito.teamcity.model.TeamcityMetricsSource.SlaConfig
import org.jetbrains.teamcity.rest.Build
import org.jetbrains.teamcity.rest.BuildStatus
import java.time.Duration
import java.time.Instant

/**
 * Per-pass SLA counters for the "PR build speed" scenario of the tech platform registry (Plato).
 *
 * `total` — finished PR builds with status SUCCESS or FAILURE;
 * `bad` — those of them whose duration (start → finish) is longer than [thresholdMinutes].
 *
 * Excluded from both counters: canceled builds, builds without a non-blank `env.TARGET_BRANCH`
 * resulting parameter (not a PR build) and builds on branches with one of [excludeBranchPrefixes].
 *
 * `failedToStart` depends on the kind of source:
 * - a single build (`composite != true`) that failed to start has no result
 *   and is excluded;
 * - a composite chain (`composite == true`) can be `failedToStart` when red,
 *   because its own failure is "snapshot dependencies failed" — such a build is a FAILURE result and is counted.
 *   A composite whose status text contains [CHAIN_INTERRUPTED_STATUS_TEXT] had its dependencies canceled
 *   and is excluded as canceled by the SLA policy, including mixed failure/cancellation chains.
 *
 * Both counters are sent with the *current* timestamp, not the build timestamp:
 * the registry collector reads Graphite only for the previous hour and treats late points as missing.
 * Zero values are sent too, so that an idle hour is "0 of 0" and not a gap.
 */
internal class TeamcitySlaSpeedCounters(
    thresholdMinutes: Long,
    private val excludeBranchPrefixes: List<String> = emptyList(),
) {
    private val threshold: Duration = Duration.ofMinutes(thresholdMinutes)
    private val totalSeries: SeriesName = SeriesName.create(TOTAL, multipart = false)
    private val badSeries: SeriesName = SeriesName.create(BAD, multipart = false)

    var total: Int = 0
        private set

    var bad: Int = 0
        private set

    constructor(sla: SlaConfig) : this(
        thresholdMinutes = sla.thresholdMinutes,
        excludeBranchPrefixes = sla.excludeBranchPrefixes,
    )

    fun count(build: Build) {
        if (!build.isEligible()) return
        total++
        if (build.duration() > threshold) {
            bad++
        }
    }

    fun asGraphite(now: Instant): List<GraphiteMetric> {
        return listOf(
            GraphiteMetric(totalSeries, total.toString(), now),
            GraphiteMetric(badSeries, bad.toString(), now),
        )
    }

    private fun Build.isEligible(): Boolean {
        if (canceledInfo != null || isCanceledChain()) return false
        if (isFailedToStart && composite != true) return false
        if (status != BuildStatus.SUCCESS && status != BuildStatus.FAILURE) return false
        if (startDateTime == null || finishDateTime == null) return false
        if (isOnExcludedBranch()) return false
        return hasTargetBranch()
    }

    private fun Build.isCanceledChain(): Boolean {
        return composite == true && statusText?.contains(CHAIN_INTERRUPTED_STATUS_TEXT) == true
    }

    private fun Build.isOnExcludedBranch(): Boolean {
        val branchName = branch.name ?: return false
        return excludeBranchPrefixes.any { prefix -> branchName.startsWith(prefix) }
    }

    private fun Build.hasTargetBranch(): Boolean {
        return getResultingParameters()
            .any { parameter -> parameter.name == TARGET_BRANCH_PARAMETER && !parameter.value.isNullOrBlank() }
    }

    private fun Build.duration(): Duration = Duration.between(startDateTime, finishDateTime)

    companion object {
        const val TOTAL = "total"
        const val BAD = "bad"
        const val TARGET_BRANCH_PARAMETER = "env.TARGET_BRANCH"
        const val CHAIN_INTERRUPTED_STATUS_TEXT = "Build chain interrupted"
    }
}
