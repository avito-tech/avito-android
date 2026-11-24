package com.avito.runner.scheduler.runner.scheduler

import com.avito.android.Result
import com.avito.android.TestInApk
import com.avito.android.TestSuiteLoader
import com.avito.android.check.AllChecks
import com.avito.logger.LoggerFactory
import com.avito.logger.create
import com.avito.report.Report
import com.avito.runner.finalizer.Finalizer
import com.avito.runner.scheduler.TestRunnerFactory
import com.avito.runner.scheduler.runner.model.TestRunnerResults
import com.avito.runner.scheduler.suite.TestSuite
import com.avito.runner.scheduler.suite.TestSuiteProvider
import com.avito.runner.scheduler.suite.config.InstrumentationFilterData
import com.avito.runner.scheduler.suite.filter.ChangedTestsFilterInput
import com.avito.runner.scheduler.suite.filter.FilterInfoWriter
import com.avito.runner.scheduler.suite.filter.TestsFilter
import com.avito.test.model.TestCase
import com.google.gson.Gson
import com.google.gson.GsonBuilder
import kotlinx.coroutines.runBlocking
import java.io.File

internal class TestSchedulerImpl(
    private val report: Report,
    private val testSuiteProvider: TestSuiteProvider,
    private val testSuiteLoader: TestSuiteLoader,
    private val filterInfoWriter: FilterInfoWriter,
    private val testRunnerFactory: TestRunnerFactory,
    private val finalizer: Finalizer,
    private val filter: InstrumentationFilterData,
    private val testApk: File,
    private val outputDir: File,
    private val reportSkippedTests: Boolean,
    private val changedTestsFilterInput: ChangedTestsFilterInput,
    loggerFactory: LoggerFactory,
) : TestScheduler {

    private val gson: Gson = GsonBuilder().setPrettyPrinting().create()

    private val logger = loggerFactory.create<TestSchedulerImpl>()

    override fun schedule(): TestSchedulerResult {
        logger.info("Filter config: $filter")
        filterInfoWriter.writeFilterConfig(filter)

        val tests = testSuiteLoader.loadTestSuite(testApk, AllChecks())

        tests.fold(
            { result ->
                logger.info("Tests parsed from apk: ${result.size}")
                logger.verbose("Tests parsed from apk: ${result.map { it.testName }}")
            },
            { error -> logger.critical("Can't parse tests from apk", error) }
        )

        writeParsedTests(outputDir, tests)

        val parsedTests = tests.getOrThrow()
        val testSuite = testSuiteProvider.getTestSuite(
            tests = parsedTests
        )

        reportUnmatchedChangedTests(parsedTests, testSuite)

        if (reportSkippedTests) {
            val skippedTests = testSuite.skippedTests
                // do not report skip here, to prevent final test status rewrite (green from last run - ok)
                .filter { (_, verdict) ->
                    verdict !is TestsFilter.Verdict.Skipped.BySignatures ||
                        verdict.source != TestsFilter.Signatures.Source.PreviousRun
                }
                .map { (test, verdict) ->
                    test to verdict.reason
                }

            report.addSkippedTests(skippedTests)
        }

        val skippedTests = testSuite.skippedTests.map {
            "${it.first.name} on ${it.first.device} because ${it.second.reason}"
        }
        logger.verbose("Skipped tests: $skippedTests")

        val testsToRun = testSuite.testsToRun
        logger.verbose("Tests to run: ${testsToRun.map { "${it.name} on ${it.device}" }}")

        filterInfoWriter.writeAppliedFilter(testSuite.appliedFilter)
        filterInfoWriter.writeFilterExcludes(testSuite.skippedTests)

        writeTestSuite(outputDir, testSuite)
        val testCases = testsToRun.map { test -> TestCase(test.name, test.device) }

        var testRunnerThrowable: Throwable? = null
        if (testsToRun.isNotEmpty()) {
            runBlocking {
                testRunnerFactory.createTestRunner(testsToRun).runTests(testCases)
            }.onFailure {
                testRunnerThrowable = it
            }
        }

        val testRunnerResults = TestRunnerResults(
            testsToRun = testsToRun,
            testResults = report.getTestResults()
        )

        return finalizer.finalize(testRunnerResults, testRunnerThrowable)
    }

    // An unmatched name is either a helper class or a test whose path no longer resolves to it;
    // paths cannot tell these apart, so this only logs and never fails the run.
    private fun reportUnmatchedChangedTests(parsedTests: List<TestInApk>, testSuite: TestSuite) {
        val unmatched = changedTestsFilterInput.unmatchedIn(parsedTests.map { it.testName.name })
        if (unmatched.isEmpty()) return
        if (testSuite.testsToRun.isEmpty()) {
            logger.warn("Nothing to run: changed tests matched no test in apk. Unmatched: $unmatched")
        } else {
            logger.info("Changed tests matched no test in apk: $unmatched")
        }
    }

    private fun writeParsedTests(outputDir: File, parsedTests: Result<List<TestInApk>>) {
        val file = File(outputDir, "parsed-tests.json")
        parsedTests.fold(
            { tests -> file.writeText(gson.toJson(tests)) },
            { t -> file.writeText("There was an error while parsing tests:\n $t") }
        )
    }

    private fun writeTestSuite(outputDir: File, testSuite: TestSuite) {
        File(outputDir, "test-suite.json")
            .writeText(gson.toJson(testSuite.testsToRun.map { it.name }))
    }
}
