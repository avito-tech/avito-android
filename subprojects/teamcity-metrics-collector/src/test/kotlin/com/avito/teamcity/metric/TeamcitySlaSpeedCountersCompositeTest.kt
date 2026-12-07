package com.avito.teamcity.metric

import com.avito.teamcity.model.TeamcityMetricsSource
import com.google.common.truth.Truth.assertThat
import org.jetbrains.teamcity.rest.BuildCanceledInfo
import org.jetbrains.teamcity.rest.BuildStatus
import org.jetbrains.teamcity.rest.User
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.ZonedDateTime
import java.util.Date

/**
 * iOS "Blocking Builds" composite: `excludeBranchPrefixes = ["MBS-"]`, `build.composite = true`.
 * Status texts are copied from real composites of 02–09.11.2026.
 */
class TeamcitySlaSpeedCountersCompositeTest {

    private val iosSla = TeamcityMetricsSource.SlaConfig(
        thresholdMinutes = 90,
        metricsPrefix = "apps.mobile.statistic.sla.ios.speed",
        excludeBranchPrefixes = listOf("MBS-"),
    )

    private fun composite(
        duration: Duration,
        status: BuildStatus? = BuildStatus.SUCCESS,
        isFailedToStart: Boolean = false,
        statusText: String? = "Tests passed: 24222, ignored: 20; Build chain finished (success: 21)",
        branchName: String? = "AUTOV-24197-stories_bar",
        canceledInfo: BuildCanceledInfo? = null,
    ) = StubBuild(
        resultingParameters = listOf(StubParameter(TeamcitySlaSpeedCounters.TARGET_BRANCH_PARAMETER, "develop")),
        status = status,
        isFailedToStart = isFailedToStart,
        canceledInfo = canceledInfo,
        duration = duration,
        branchName = branchName,
        statusText = statusText,
        composite = true,
    )

    private fun redComposite(
        duration: Duration,
        statusText: String = "Tests passed: 96; Build chain finished (success: 15, failed: 6)",
        branchName: String = "AUTOV-24197-stories_bar",
    ) = composite(
        duration = duration,
        status = BuildStatus.FAILURE,
        isFailedToStart = true,
        statusText = statusText,
        branchName = branchName,
    )

    @Test
    fun `red composite is failedToStart - count - is a result, total and bad by duration`() {
        val counters = TeamcitySlaSpeedCounters(iosSla)

        counters.count(redComposite(Duration.ofMinutes(62)))
        counters.count(redComposite(Duration.ofMinutes(95), statusText = "Build chain finished (failed: 3)"))

        assertThat(counters.total).isEqualTo(2)
        assertThat(counters.bad).isEqualTo(1)
    }

    @Test
    fun `interrupted chain - count - excluded as canceled even though status is FAILURE`() {
        val counters = TeamcitySlaSpeedCounters(iosSla)

        counters.count(
            redComposite(
                Duration.ofMinutes(20),
                statusText = "Tests passed: 96; Build chain interrupted (success: 11, failed: 5, canceled: 5)",
            )
        )
        counters.count(
            redComposite(
                Duration.ofMinutes(5),
                statusText = "Build chain interrupted (success: 6, failed: 1, canceled: 14)",
            )
        )
        counters.count(
            redComposite(
                Duration.ofMinutes(120),
                statusText = "Tests passed: 257; Build chain interrupted (success: 19, canceled: 2)",
            )
        )

        assertThat(counters.total).isEqualTo(0)
        assertThat(counters.bad).isEqualTo(0)
    }

    @Test
    fun `canceled composite - count - excluded by canceledInfo as before`() {
        val counters = TeamcitySlaSpeedCounters(iosSla)
        @Suppress("OVERRIDE_DEPRECATION")
        val canceled = object : BuildCanceledInfo {
            override val cancelDateTime: ZonedDateTime get() = ZonedDateTime.now()
            override val text: String get() = "Stopped automatically due to pull request update"
            override val user: User? get() = null
            override val cancelDate: Date get() = Date()
        }

        counters.count(
            composite(
                Duration.ofMinutes(30),
                status = BuildStatus.UNKNOWN,
                statusText = "Canceled (Build chain interrupted (success: 5, failed: 1, canceled: 10))",
                canceledInfo = canceled,
            )
        )

        assertThat(counters.total).isEqualTo(0)
    }

    @Test
    fun `MBS branch - count - excluded, other branches and null branch are counted`() {
        val counters = TeamcitySlaSpeedCounters(iosSla)

        counters.count(composite(Duration.ofMinutes(100), branchName = "MBS-17409_release_avito_on_pr"))
        counters.count(redComposite(Duration.ofMinutes(100), branchName = "MBS-17468-separate-clt-from-puppet-agent"))
        counters.count(composite(Duration.ofMinutes(40), branchName = "mbs-lowercase-is-not-the-unit"))
        counters.count(composite(Duration.ofMinutes(40), branchName = "BX-56790-ios-inactive-similar-navigation"))
        counters.count(composite(Duration.ofMinutes(40), branchName = null))

        assertThat(counters.total).isEqualTo(3)
        assertThat(counters.bad).isEqualTo(0)
    }

    @Test
    fun `single-build source - count - failedToStart is still excluded and status text is ignored`() {
        val android = TeamcitySlaSpeedCounters(
            TeamcityMetricsSource.SlaConfig(
                thresholdMinutes = 90,
                metricsPrefix = "apps.mobile.statistic.sla.android.speed",
            )
        )
        val targetBranch = StubParameter(TeamcitySlaSpeedCounters.TARGET_BRANCH_PARAMETER, "develop")

        android.count(
            StubBuild(
                resultingParameters = listOf(targetBranch),
                status = BuildStatus.FAILURE,
                isFailedToStart = true,
                duration = Duration.ofMinutes(100),
                branchName = "MBS-1-android-branch-is-not-filtered",
            )
        )
        android.count(
            StubBuild(
                resultingParameters = listOf(targetBranch),
                status = BuildStatus.FAILURE,
                duration = Duration.ofMinutes(100),
                branchName = "MBS-1-android-branch-is-not-filtered",
                statusText = "Build chain interrupted (success: 1, canceled: 1)",
            )
        )

        assertThat(android.total).isEqualTo(1)
        assertThat(android.bad).isEqualTo(1)
    }
}
