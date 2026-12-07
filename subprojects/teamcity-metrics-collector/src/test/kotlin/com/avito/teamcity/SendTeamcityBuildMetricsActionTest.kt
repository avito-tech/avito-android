package com.avito.teamcity

import com.avito.android.Result
import com.avito.android.clickstream.ClickStreamEventTracker
import com.avito.android.clickstream.ClickStreamSender
import com.avito.android.clickstream.api.ClickStreamEventRequest
import com.avito.android.graphite.GraphiteMetric
import com.avito.android.graphite.GraphiteSender
import com.avito.teamcity.builds.PreviousMetricsSendingTimeProvider
import com.avito.teamcity.builds.TeamcityBuildsProvider
import com.avito.teamcity.metric.StubBuild
import com.avito.teamcity.metric.StubParameter
import com.avito.teamcity.metric.TeamcitySlaSpeedCounters
import com.avito.teamcity.model.TeamcityMetricsSource
import com.avito.teamcity.saturate.bitbucket.BitbucketInfoSaturator
import com.google.common.truth.Truth.assertThat
import org.jetbrains.teamcity.rest.Build
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit

class SendTeamcityBuildMetricsActionTest {

    private val events = mutableListOf<String>()
    private val sentMetrics = mutableListOf<Pair<String, GraphiteMetric>>()
    private var cursor = Instant.parse("2026-10-29T12:00:00Z")

    private val source = TeamcityMetricsSource(
        configurationId = "AvitoAndroid_Build",
        fetchIntervalInHours = 3,
        metricsPrefix = "apps.mobile.statistic.android",
        sla = TeamcityMetricsSource.SlaConfig(
            thresholdMinutes = 90,
            metricsPrefix = "apps.mobile.statistic.sla.android.speed",
        ),
    )

    private val prBuild = StubBuild(
        resultingParameters = listOf(StubParameter(TeamcitySlaSpeedCounters.TARGET_BRANCH_PARAMETER, "develop")),
        duration = Duration.ofMinutes(100),
    )

    private val iosSource = TeamcityMetricsSource(
        configurationId = "BuildID_65EAAF9C_439A_44FD_A648_E6D8576C73A3",
        fetchIntervalInHours = 6,
        sla = TeamcityMetricsSource.SlaConfig(
            thresholdMinutes = 90,
            metricsPrefix = "apps.mobile.statistic.sla.ios.speed",
            excludeBranchPrefixes = listOf("MBS-"),
        ),
        includeFailedToStart = true,
    )

    private val iosComposite = StubBuild(
        resultingParameters = listOf(StubParameter(TeamcitySlaSpeedCounters.TARGET_BRANCH_PARAMETER, "develop")),
        duration = Duration.ofMinutes(95),
        branchName = "BX-56790-ios-inactive-similar-navigation",
        statusText = "Tests passed: 17346; Build chain finished (success: 21)",
        composite = true,
    )

    private val clock = Clock.fixed(Instant.parse("2026-10-29T13:34:56.789Z"), ZoneOffset.UTC)

    private fun action(
        slaSenderFailsOn: String? = null,
        failingPrefix: String? = null,
        failingSource: String? = null,
        builds: Map<String, List<Build>> = mapOf(source.configurationId to listOf(prBuild)),
    ) = SendTeamcityBuildMetricsAction(
        teamcityBuildsProvider = object : TeamcityBuildsProvider {
            override fun provide(
                metricsSource: TeamcityMetricsSource,
                since: Instant,
                until: Instant,
            ): Sequence<Build> {
                events += "provide until=$until"
                events += "provide ${metricsSource.configurationId} since=$since"
                if (metricsSource.configurationId == failingSource) {
                    return sequence { throw IllegalStateException("TeamCity source failed") }
                }
                return builds.getOrDefault(metricsSource.configurationId, emptyList()).asSequence()
            }
        },
        previousMetricsSendingTimeProvider = object : PreviousMetricsSendingTimeProvider {
            override fun getPreviousSendingTime(): Instant = cursor
            override fun saveSendingTime(time: Instant) {
                cursor = time
                events += "save"
                events += "cursor=$time"
            }
        },
        graphiteSenderFactory = { prefix ->
            object : GraphiteSender {
                override fun send(metric: GraphiteMetric) {
                    val path = metric.path.toString()
                    if (prefix.endsWith(".speed") && path == slaSenderFailsOn &&
                        (failingPrefix == null || prefix == failingPrefix)
                    ) {
                        throw IllegalStateException("Fail to create Socket")
                    }
                    events += "send $prefix $path"
                    sentMetrics += prefix to metric
                }
            }
        },
        clickstreamTracker = ClickStreamEventTracker(
            clickStreamSender = object : ClickStreamSender {
                override fun sendEvents(envelope: ClickStreamEventRequest): Result<Unit> {
                    events += "clickstream"
                    return Result.Success(Unit)
                }
            }
        ),
        bitbucketInfoSaturator = BitbucketInfoSaturator(bitbucketHost = "http://localhost", bitbucketToken = "token"),
        clock = clock,
    )

    @Test
    fun `execute - until and the saved cursor are whole seconds`() {
        action().execute(listOf(source))

        assertThat(events).contains("provide until=2026-10-29T13:34:56Z")
        assertThat(events).contains("cursor=2026-10-29T13:34:56Z")
    }

    @Test
    fun `execute - sla counters are sent after the cursor is saved, per-build metrics before it`() {
        action().execute(listOf(source))

        val saveIndex = events.indexOf("save")
        val perBuildSends = events.filter { it.startsWith("send ${source.metricsPrefix} ") }
        val slaSends = events.filter { it.startsWith("send ${source.sla?.metricsPrefix} ") }

        assertThat(perBuildSends).hasSize(2)
        assertThat(perBuildSends.all { events.indexOf(it) < saveIndex }).isTrue()
        assertThat(slaSends).containsExactly(
            "send ${source.sla?.metricsPrefix} total",
            "send ${source.sla?.metricsPrefix} bad",
        ).inOrder()
        assertThat(slaSends.all { events.indexOf(it) > saveIndex }).isTrue()
    }

    @Test
    fun `execute - sla send fails - cursor is already saved, so a retry does not count the same builds twice`() {
        assertThrows<IllegalStateException> {
            action(slaSenderFailsOn = "total").execute(listOf(source))
        }

        assertThat(events).contains("save")
        assertThat(events.none { it.startsWith("send ${source.sla?.metricsPrefix} ") }).isTrue()
    }

    @Test
    fun `execute - sla-only source - no per-build metrics or clickstream, counters are sent`() {
        action(builds = mapOf(iosSource.configurationId to listOf(iosComposite))).execute(listOf(iosSource))

        assertThat(events.filter { it.startsWith("send ") }).containsExactly(
            "send ${iosSource.sla?.metricsPrefix} total",
            "send ${iosSource.sla?.metricsPrefix} bad",
        ).inOrder()
        assertThat(events).doesNotContain("clickstream")
        assertThat(cursor).isEqualTo(clock.instant().truncatedTo(ChronoUnit.SECONDS))
    }

    @Test
    fun `execute - android and ios sources together - android keeps per-build metrics, both send counters`() {
        action(
            builds = mapOf(
                source.configurationId to listOf(prBuild),
                iosSource.configurationId to listOf(iosComposite),
            )
        ).execute(listOf(source, iosSource))

        assertThat(events.filter { it.startsWith("send ${source.metricsPrefix} ") }).hasSize(2)
        assertThat(events.filter { it == "clickstream" }).hasSize(1)
        assertThat(events.filter { it.startsWith("send apps.mobile.statistic.sla.") }).containsExactly(
            "send ${source.sla?.metricsPrefix} total",
            "send ${source.sla?.metricsPrefix} bad",
            "send ${iosSource.sla?.metricsPrefix} total",
            "send ${iosSource.sla?.metricsPrefix} bad",
        ).inOrder()
    }

    @Test
    fun `execute - sla-only source with no builds - explicit zeros are still sent`() {
        action(builds = emptyMap()).execute(listOf(iosSource))

        assertThat(events.filter { it.startsWith("send ") }).containsExactly(
            "send ${iosSource.sla?.metricsPrefix} total",
            "send ${iosSource.sla?.metricsPrefix} bad",
        ).inOrder()
        assertThat(sentMetrics.map { it.second.value }).containsExactly("0", "0")
    }

    @Test
    fun `ios fetch failure - shared cursor stays, no counters are sent and the next pass repeats the window`() {
        val initial = cursor
        assertThrows<IllegalStateException> {
            action(failingSource = iosSource.configurationId).execute(listOf(source, iosSource))
        }
        assertThat(cursor).isEqualTo(initial)
        assertThat(events).doesNotContain("save")
        assertThat(sentMetrics.none { it.first.endsWith(".speed") }).isTrue()

        events.clear()
        sentMetrics.clear()
        action(
            builds = mapOf(
                source.configurationId to listOf(prBuild),
                iosSource.configurationId to listOf(iosComposite),
            )
        ).execute(listOf(source, iosSource))

        assertThat(events).contains("provide ${source.configurationId} since=$initial")
        assertThat(events).contains("provide ${iosSource.configurationId} since=$initial")
        assertThat(sentMetrics.filter { it.first.endsWith(".speed") }.map { it.second.value })
            .containsExactly("1", "1", "1", "1")
    }
}
