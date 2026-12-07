package com.avito.teamcity.model

import kotlinx.serialization.Serializable

@Serializable
internal data class TeamcityMetricsSource(
    val configurationId: String,
    val fetchIntervalInHours: Long,
    val metricsPrefix: String? = null,
    val sla: SlaConfig? = null,
    val includeFailedToStart: Boolean = false,
) {
    init {
        require(metricsPrefix == null || metricsPrefix.isNotBlank()) { "metricsPrefix must not be blank" }
        require(metricsPrefix != null || sla != null) {
            "$configurationId sends neither build metrics nor sla counters, remove it from the config"
        }
    }

    @Serializable
    internal data class SlaConfig(
        /**
         * SLA threshold for the build duration (start → finish), in minutes.
         * Builds longer than the threshold are counted as `bad`; a build that lasts exactly the threshold is good.
         */
        val thresholdMinutes: Long,
        /**
         * Graphite prefix for SLA counters, e.g. `apps.mobile.statistic.sla.android.speed`.
         * The counters are sent as `<metricsPrefix>.total` and `<metricsPrefix>.bad` once per pass.
         */
        val metricsPrefix: String,
        /**
         * Builds whose branch name starts with one of these prefixes are excluded from both counters.
         */
        val excludeBranchPrefixes: List<String> = emptyList(),
    ) {
        init {
            require(thresholdMinutes > 0) { "sla.thresholdMinutes must be positive, got $thresholdMinutes" }
            require(metricsPrefix.isNotBlank()) { "sla.metricsPrefix must not be blank" }
            require(excludeBranchPrefixes.none { it.isBlank() }) { "sla.excludeBranchPrefixes must not contain blanks" }
        }
    }
}
