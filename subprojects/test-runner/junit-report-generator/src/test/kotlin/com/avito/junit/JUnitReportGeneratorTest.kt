package com.avito.junit

import com.avito.test.model.TestName
import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test
import org.xml.sax.InputSource
import java.io.StringReader
import javax.xml.parsers.DocumentBuilderFactory

internal class JUnitReportGeneratorTest {

    @Test
    fun `worker error with XML characters produces a parseable report without losing the error`() {
        val error = """
            java.lang.OutOfMemoryError: Java heap space
                at java.base/java.lang.String.<init>(String.java:576)
            diagnostics: left < right & right > left, "quoted" and 'single-quoted'
        """.trimIndent()
        val reportLink = "https://example.test/report/worker-error"
        val config = object : JunitTestSuiteConfig {
            override val testSuiteName: String = "regressionApi36"

            override fun getTestReportLink(name: TestName): String = reportLink
        }
        val report = JUnitReportGenerator(config).generateReport(
            listOf(
                JunitReportTestCase.Error(
                    name = TestName("com.avito.ExampleTest", "test"),
                    caseId = null,
                    duration = Duration.Executed(0),
                    error = error,
                )
            )
        )

        val document = DocumentBuilderFactory.newInstance()
            .newDocumentBuilder()
            .parse(InputSource(StringReader(report)))

        assertThat(document.documentElement.getAttribute("tests")).isEqualTo("1")
        assertThat(document.documentElement.getAttribute("errors")).isEqualTo("1")
        assertThat(document.documentElement.getAttribute("failures")).isEqualTo("0")
        assertThat(document.getElementsByTagName("testcase").length).isEqualTo(1)
        val errors = document.getElementsByTagName("error")
        assertThat(errors.length).isEqualTo(1)
        assertThat(errors.item(0).textContent).isEqualTo("\n$error\n$reportLink\n")
    }
}
