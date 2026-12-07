# Teamcity build metrics

???+ warning
    This plugin is internal. Contact us if needed

## What metrics does plugin send

Plugin has teamcity `build duration` metric and `queue time` metric 

## How to send metrics

Execute
```shell
./gradlew :subprojects:teamcity-metrics-collector:sendTeamcityBuildsMetrics -PteamcityUrl -PteamcityApiUser -PteamcityApiPassword -PmetricsSourceBuildType -PgraphiteHost -PgraphitePort -PmetricsPrefix
```

Metrics will look like:

- `<-PmetricsPrefix>.teamcity.build;build_type=<-PmetricsSourceBuildType>,status=(success,failure,unknown)`
- `<-PmetricsPrefix>.teamcity.queue;build_type=<-PmetricsSourceBuildType>`

Sources with an `sla` block in the config additionally send two counters per pass, stamped with the current time: `<sla.metricsPrefix>.total` (finished PR builds) and `<sla.metricsPrefix>.bad` (those longer than `sla.thresholdMinutes`).

### SLA-only sources (iOS)

A source without `metricsPrefix` sends no per-build Graphite metrics and no Clickstream events; it must
have an `sla` block. The iOS Blocking Builds composite uses this mode.

- `excludeBranchPrefixes` — optional SLA population filter (iOS: `["MBS-"]`).
- `includeFailedToStart: true` adds `failedToStart:any` to the builds query. Composite sources need it:
  a red composite is usually reported as failed to start and is hidden by the default TeamCity filter.
- A completed red composite is counted as a result. A composite with `Build chain interrupted` in its status
  text is excluded, including mixed failed/canceled chains. The text is read at the time of the pass, so
  a later recount can differ by a few builds.
- The lookback (`fetchIntervalInHours`) limits the build start: a build started earlier is missed.

All sources share one pass and one `previousMetricsSendingTime` checkpoint. A fetch failure of any source
aborts the pass before the checkpoint is saved, and the next pass repeats the whole window. Per-build
metrics already sent in the failed pass are sent again: Graphite points are overwritten, Clickstream
events are duplicated. Resetting the checkpoint replays every source.

The checkpoint is saved before the SLA pairs are sent, so delivery is at-most-once: a failed send loses
the pair of that window. The logs contain the counts, window boundaries and send timestamp for
reconciliation.
