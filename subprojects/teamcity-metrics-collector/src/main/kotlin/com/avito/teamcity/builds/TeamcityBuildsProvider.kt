package com.avito.teamcity.builds

import com.avito.logger.Logger
import com.avito.logger.LoggerFactory
import com.avito.teamcity.TeamcityApi
import com.avito.teamcity.model.TeamcityMetricsSource
import org.jetbrains.teamcity.rest.Build
import org.jetbrains.teamcity.rest.BuildLocatorSettings.BuildField
import java.time.Instant
import java.time.temporal.ChronoUnit

internal interface TeamcityBuildsProvider {
    fun provide(
        metricsSource: TeamcityMetricsSource,
        since: Instant,
        until: Instant,
    ): Sequence<Build>

    companion object {
        fun create(
            api: TeamcityApi,
            loggerFactory: LoggerFactory,
        ): TeamcityBuildsProvider {
            return Impl(api, loggerFactory)
        }
    }

    private class Impl(
        private val api: TeamcityApi,
        loggerFactory: LoggerFactory,
    ) : TeamcityBuildsProvider {

        private val logger: Logger = loggerFactory.create("TeamcityBuildsProvider")

        private val buildPrefetchFields: Array<BuildField> =
            (BuildField.defaultFields + BuildField.RESULTING_PARAMETERS + BuildField.STATUS_TEXT).toTypedArray()

        override fun provide(
            metricsSource: TeamcityMetricsSource,
            since: Instant,
            until: Instant,
        ): Sequence<Build> {
            logger.info("Provide builds for configuration ${metricsSource.configurationId}")
            logger.info("Provide builds end since $since until $until")
            return getBuilds(
                metricsSource.configurationId,
                since.minus(metricsSource.fetchIntervalInHours, ChronoUnit.HOURS),
                until,
                includeFailedToStart = metricsSource.includeFailedToStart,
            ).filter { build ->
                val finishTime = requireNotNull(build.finishDateTime) {
                    "Can't be null. Because we don't fetch running builds"
                }
                val finishInstant = finishTime.toInstant()
                !finishInstant.isBefore(since) && finishInstant.isBefore(until)
            }
        }

        private fun getBuilds(
            metricsSourceConfigurationId: String,
            since: Instant,
            until: Instant,
            includeFailedToStart: Boolean,
        ) = api.getBuilds(metricsSourceConfigurationId) {
            if (includeFailedToStart) includeFailedToStart()
            withAllBranches()
                .includeFailed()
                .includeCanceled()
                .since(since)
                .until(until)
                .prefetchFields(*buildPrefetchFields)
        }
    }
}
