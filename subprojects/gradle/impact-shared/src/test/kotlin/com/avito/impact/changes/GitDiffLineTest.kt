package com.avito.impact.changes

import com.avito.android.Result
import com.avito.truth.isInstanceOf
import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.DynamicTest.dynamicTest
import org.junit.jupiter.api.TestFactory

class GitDiffLineTest {

    private class Case(val line: String, val expected: GitDiffLine)

    @TestFactory
    fun `parseGitLine - parses correctly`(): List<DynamicTest> {
        return listOf(
            Case("A\ttest.kt", GitDiffLine("test.kt", ChangeType.ADDED)),
            Case("D\ttest.kt", GitDiffLine("test.kt", ChangeType.DELETED)),
            Case("M\ttest.kt", GitDiffLine("test.kt", ChangeType.MODIFIED)),
            Case("R095\told.kt\tnew.kt", GitDiffLine("new.kt", ChangeType.RENAMED)),
            Case("C095\told.kt\tnew.kt", GitDiffLine("new.kt", ChangeType.COPIED)),
            Case("R095\told name.kt\tnew name.kt", GitDiffLine("new name.kt", ChangeType.RENAMED)),
            Case("M\tproject/Оплата заказа.kt", GitDiffLine("project/Оплата заказа.kt", ChangeType.MODIFIED))
        )
            .map { case ->
                dynamicTest("${case.line} parses to ${case.expected.changeType}") {
                    val actual = case.line.parseGitDiffLine()
                    assertThat(actual.getOrThrow()).isEqualTo(case.expected)
                }
            }
    }

    @TestFactory
    fun `parseGitLine - returns failure - line has invalid format`(): List<DynamicTest> {
        return listOf(
            "warning: inexact rename detection was skipped due to too many files.",
            "Some meaningless line in git output"
        )
            .map { line ->
                dynamicTest("'$line' parses to Failure") {
                    val actual = line.parseGitDiffLine()
                    assertThat(actual).isInstanceOf<Result.Failure<Any>>()
                }
            }
    }
}
