package com.avito.teamcity.config

import com.avito.teamcity.model.TeamcityMetricsSource
import com.google.common.truth.Truth.assertThat
import kotlinx.serialization.SerializationException
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.io.File

class TeamcityMetricsSourceConfigDeserializationTest {

    @Test
    fun deserialization() {
        val configJson = """
            |{
            |   "sources": [
            |       {"configurationId": "configuration1", "fetchIntervalInHours": "3", "metricsPrefix": "some.namespace"},
            |       {"configurationId": "configuration2", "fetchIntervalInHours": "10", "metricsPrefix": "other.namespace"}
            |   ]
            |}
        """.trimMargin()
        val config = Json.decodeFromString<TeamcityMetricsSourceConfig>(configJson)
        assertThat(config).isEqualTo(TeamcityMetricsSourceConfig(
            sources = listOf(
                TeamcityMetricsSource("configuration1", 3, metricsPrefix = "some.namespace"),
                TeamcityMetricsSource("configuration2", 10, metricsPrefix = "other.namespace"),
            )
        ))
    }

    @Test
    fun `source with sla fields - deserialization - exposes sla config, other sources have none`() {
        val configJson = """
            |{
            |   "sources": [
            |       {
            |           "configurationId": "configuration1", "fetchIntervalInHours": "3", "metricsPrefix": "some.namespace",
            |           "sla": {"thresholdMinutes": 90, "metricsPrefix": "some.sla.speed"}
            |       },
            |       {"configurationId": "configuration2", "fetchIntervalInHours": "10", "metricsPrefix": "other.namespace"}
            |   ]
            |}
        """.trimMargin()
        val config = Json.decodeFromString<TeamcityMetricsSourceConfig>(configJson)
        assertThat(config.sources[0].sla).isEqualTo(
            TeamcityMetricsSource.SlaConfig(thresholdMinutes = 90, metricsPrefix = "some.sla.speed")
        )
        assertThat(config.sources[1].sla).isNull()
    }

    @Test
    fun `sla without metricsPrefix - deserialization fails`() {
        val configJson = """
            |{
            |   "sources": [
            |       {"configurationId": "configuration1", "fetchIntervalInHours": "3", "metricsPrefix": "some.namespace", "sla": {"thresholdMinutes": 90}}
            |   ]
            |}
        """.trimMargin()
        assertThrows<SerializationException> {
            Json.decodeFromString<TeamcityMetricsSourceConfig>(configJson)
        }
    }

    @Test
    fun `sla with blank metricsPrefix - deserialization fails`() {
        val configJson = """
            |{
            |   "sources": [
            |       {"configurationId": "configuration1", "fetchIntervalInHours": "3", "metricsPrefix": "some.namespace", "sla": {"thresholdMinutes": 90, "metricsPrefix": " "}}
            |   ]
            |}
        """.trimMargin()
        assertThrows<IllegalArgumentException> {
            Json.decodeFromString<TeamcityMetricsSourceConfig>(configJson)
        }
    }

    @Test
    fun `sla with non-positive threshold - deserialization fails`() {
        val configJson = """
            |{
            |   "sources": [
            |       {"configurationId": "configuration1", "fetchIntervalInHours": "3", "metricsPrefix": "some.namespace", "sla": {"thresholdMinutes": 0, "metricsPrefix": "some.sla.speed"}}
            |   ]
            |}
        """.trimMargin()
        assertThrows<IllegalArgumentException> {
            Json.decodeFromString<TeamcityMetricsSourceConfig>(configJson)
        }
    }

    @Test
    fun `source without metricsPrefix - deserialization fails`() {
        val configJson = """
            |{
            |   "sources": [
            |       {"configurationId": "configuration1", "fetchIntervalInHours": "3"}
            |   ]
            |}
        """.trimMargin()
        assertThrows<IllegalArgumentException> {
            Json.decodeFromString<TeamcityMetricsSourceConfig>(configJson)
        }
    }

    @Test
    fun `sla-only source without metricsPrefix - deserialization - defaults are explicit`() {
        val configJson = """
            |{
            |   "sources": [
            |       {
            |           "configurationId": "BuildID_65EAAF9C_439A_44FD_A648_E6D8576C73A3", "fetchIntervalInHours": "6",
            |           "includeFailedToStart": true,
            |           "sla": {
            |               "thresholdMinutes": 90, "metricsPrefix": "apps.mobile.statistic.sla.ios.speed",
            |               "excludeBranchPrefixes": ["MBS-"]
            |           }
            |       },
            |       {"configurationId": "configuration2", "fetchIntervalInHours": "10", "metricsPrefix": "other.namespace"}
            |   ]
            |}
        """.trimMargin()
        val config = Json.decodeFromString<TeamcityMetricsSourceConfig>(configJson)
        assertThat(config.sources[0]).isEqualTo(
            TeamcityMetricsSource(
                configurationId = "BuildID_65EAAF9C_439A_44FD_A648_E6D8576C73A3",
                fetchIntervalInHours = 6,
                metricsPrefix = null,
                sla = TeamcityMetricsSource.SlaConfig(
                    thresholdMinutes = 90,
                    metricsPrefix = "apps.mobile.statistic.sla.ios.speed",
                    excludeBranchPrefixes = listOf("MBS-"),
                ),
                includeFailedToStart = true,
            )
        )
        assertThat(config.sources[1].metricsPrefix).isNotNull()
        assertThat(config.sources[1].sla).isNull()
        assertThat(config.sources[1].includeFailedToStart).isFalse()
    }

    @Test
    fun `sla without new fields - deserialization - no branch filter, single build semantics`() {
        val configJson = """
            |{
            |   "sources": [
            |       {"configurationId": "c", "fetchIntervalInHours": "3", "metricsPrefix": "p", "sla": {"thresholdMinutes": 90, "metricsPrefix": "s"}}
            |   ]
            |}
        """.trimMargin()
        val sla = requireNotNull(Json.decodeFromString<TeamcityMetricsSourceConfig>(configJson).sources[0].sla)
        assertThat(sla.excludeBranchPrefixes).isEmpty()
    }

    @Test
    fun `sla with blank branch prefix - deserialization fails`() {
        val configJson = """
            |{
            |   "sources": [
            |       {"configurationId": "c", "fetchIntervalInHours": "3", "metricsPrefix": "p", "sla": {"thresholdMinutes": 90, "metricsPrefix": "s", "excludeBranchPrefixes": [" "]}}
            |   ]
            |}
        """.trimMargin()
        assertThrows<IllegalArgumentException> {
            Json.decodeFromString<TeamcityMetricsSourceConfig>(configJson)
        }
    }

    @Test
    fun `repository config - deserialization - android keeps build metrics, ios is sla-only`() {
        val configFile = File("../../ci/config/teamcity_build_metrics_config.json")
        val config = Json.decodeFromString<TeamcityMetricsSourceConfig>(configFile.readText())

        val android = config.sources.single { it.configurationId == "AvitoAndroid_Build" }
        assertThat(android.metricsPrefix).isNotNull()
        assertThat(android.metricsPrefix).isEqualTo("apps.mobile.statistic.android")
        assertThat(android.sla?.excludeBranchPrefixes).isEmpty()

        val ios = config.sources.single { it.configurationId == "BuildID_65EAAF9C_439A_44FD_A648_E6D8576C73A3" }
        assertThat(ios.metricsPrefix).isNull()
        assertThat(ios.includeFailedToStart).isTrue()
        assertThat(config.sources.last()).isEqualTo(ios)
        assertThat(ios.fetchIntervalInHours).isEqualTo(6)
        assertThat(ios.sla).isEqualTo(
            TeamcityMetricsSource.SlaConfig(
                thresholdMinutes = 90,
                metricsPrefix = "apps.mobile.statistic.sla.ios.speed",
                excludeBranchPrefixes = listOf("MBS-"),
            )
        )
        assertThat(config.sources.filter { it.sla != null }.map { it.sla?.metricsPrefix }.distinct()).hasSize(2)
    }

    @Test
    fun `blank build metrics prefix is rejected even with sla`() {
        assertThrows<IllegalArgumentException> {
            TeamcityMetricsSource("c", 6, " ", TeamcityMetricsSource.SlaConfig(90, "sla.test"))
        }
    }
}
