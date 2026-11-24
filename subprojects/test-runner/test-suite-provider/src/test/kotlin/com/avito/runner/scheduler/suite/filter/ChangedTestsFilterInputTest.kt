package com.avito.runner.scheduler.suite.filter

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

internal class ChangedTestsFilterInputTest {

    private val apkTests = listOf(
        "com.test.Test1#test",
        "com.test.Test2#test",
    )

    @Test
    fun `unmatchedIn - reports names no test matches`() {
        val input = ChangedTestsFilterInput(
            mode = ChangedTestsFilterMode.CHANGED,
            changedTests = listOf("com.test.Test1", "com.test.Helper"),
        )

        assertThat(input.unmatchedIn(apkTests)).containsExactly("com.test.Helper")
    }

    @Test
    fun `unmatchedIn - counts a class as matched by any of its methods`() {
        val input = ChangedTestsFilterInput(
            mode = ChangedTestsFilterMode.CHANGED,
            changedTests = listOf("com.test.Test1"),
        )

        assertThat(input.unmatchedIn(apkTests)).isEmpty()
    }

    @Test
    fun `unmatchedIn - reports nothing without a changed tests list`() {
        val input = ChangedTestsFilterInput(
            mode = ChangedTestsFilterMode.ALL,
            changedTests = emptyList(),
        )

        assertThat(input.unmatchedIn(apkTests)).isEmpty()
    }
}
