package com.avito.android.ui.test

import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.UiController
import androidx.test.espresso.ViewAction
import androidx.test.espresso.matcher.ViewMatchers.withId
import androidx.test.filters.SdkSuppress
import com.avito.android.test.app.core.screenRule
import com.avito.android.test.espresso.action.recycler.scrollToElementInsideRecyclerViewItem
import com.avito.android.test.espresso.action.recycler.scrollToPosition
import com.avito.android.ui.LongRecyclerActivity
import com.avito.android.ui.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

internal class RecyclerLayoutSyncTest {

    @get:Rule
    val rule = screenRule<LongRecyclerActivity>()

    @Test
    fun scrollToPosition_bindsTargetBeforeReturning() {
        checkSynchronousScroll(::scrollToPosition)
    }

    @Test
    fun scrollToChild_bindsTargetBeforeReturning() {
        checkSynchronousScroll { position -> scrollToElementInsideRecyclerViewItem(position, R.id.title) }
    }

    @Test
    @SdkSuppress(minSdkVersion = 29)
    fun attachedRow_doesNotWaitForUnrelatedLayout() = onRecycler { ui, recycler ->
        val parent = recycler.parent as ViewGroup
        parent.suppressLayout(true)
        try {
            recycler.requestLayout()
            scrollToPosition(0).perform(ui, recycler)
            assertTrue(recycler.isLayoutRequested)
            assertNotNull(recycler.findViewHolderForAdapterPosition(0))
        } finally {
            parent.suppressLayout(false)
        }
    }

    @Test
    fun missingRow_doesNotBlockWhenNoLayoutIsPending() = onRecycler { ui, recycler ->
        recycler.suppressLayout(true)
        try {
            scrollToPosition(LAST_POSITION).perform(ui, recycler)
            assertFalse(recycler.isLayoutRequested)
            assertNull(recycler.findViewHolderForAdapterPosition(LAST_POSITION))
        } finally {
            recycler.suppressLayout(false)
        }
    }

    private fun checkSynchronousScroll(action: (Int) -> ViewAction) = onRecycler { ui, recycler ->
        for (position in listOf(LAST_POSITION, 0, LAST_POSITION / 2)) {
            // An extra Espresso call could allow another frame and hide this race.
            action(position).perform(ui, recycler)
            val row = recycler.findViewHolderForAdapterPosition(position)?.itemView
            assertNotNull("Missing row at $position", row)
            assertFalse("Pending layout at $position", recycler.isLayoutRequested)
            assertEquals("label_$position", checkNotNull(row).findViewById<TextView>(R.id.title).text)
        }
    }

    private fun onRecycler(block: (UiController, RecyclerView) -> Unit) {
        rule.launchActivity(LongRecyclerActivity.intent(ArrayList((0..LAST_POSITION).map { "label_$it" })))
        onView(withId(R.id.recycler)).perform(object : ViewAction {
            override fun getConstraints() = withId(R.id.recycler)
            override fun getDescription() = "Check the bound row inside the same Espresso action"

            override fun perform(uiController: UiController, view: View) {
                block(uiController, view as RecyclerView)
            }
        })
    }

    private companion object {
        const val LAST_POSITION = 200
    }
}
