package com.mytracker.app.feature.expenses

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.mytracker.app.core.database.LocalCollection
import com.mytracker.app.core.designsystem.MyTrackerTheme
import com.mytracker.app.core.expense.Expense
import java.util.UUID
import kotlinx.coroutines.*
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h873dp")
class ExpenseScreenTest {
    @get:Rule val compose = createComposeRule()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    @After fun close() { scope.cancel() }

    @Test fun enterSaveAndRead() {
        val controller = ExpenseController(scope)
        var writes = 0
        compose.setContent { MyTrackerTheme { ExpenseScreen(controller) } }
        compose.runOnIdle {
            controller.bind(object : ExpenseDataSource {
                override suspend fun books() = listOf(LocalCollection(UUID.randomUUID().toString(), UUID.randomUUID().toString(), "expense_book", "Personal expenses", 1))
                override suspend fun expenses() = emptyList<SavedExpense>()
                override suspend fun save(expense: Expense, operationId: String) { writes++ }
                override suspend fun delete(id: String, operationId: String) = Unit
            })
        }
        compose.waitForIdle()
        compose.onNodeWithText("Add expense").performClick()
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Item 1 name"))
        compose.onNodeWithText("Item 1 name").performTextInput("Lunch")
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Unit price (PHP)"))
        compose.onNodeWithText("Unit price (PHP)").performTextInput("125.50")
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Quantity"))
        compose.onNodeWithText("Quantity").performTextReplacement("2")
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Save expense"))
        compose.onNodeWithText("Grand total: ₱251.00").assertExists()
        compose.onNodeWithText("Save expense").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Expense details").assertExists()
        compose.onAllNodesWithText("₱251.00").onFirst().assertExists()
        compose.onNodeWithText("Back to expenses").performClick()
        compose.onNodeWithText("Lunch").assertExists()
        compose.runOnIdle { assertEquals(1,writes) }

        compose.onNodeWithText("Lunch").performClick()
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Edit expense"))
        compose.onNodeWithText("Edit expense").performClick()
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Quantity"))
        compose.onNodeWithText("Quantity").performTextReplacement("3")
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Save expense"))
        compose.onNodeWithText("Grand total: ₱376.50").assertExists()
        compose.onNodeWithText("Save expense").performClick()
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Delete expense"))
        compose.onNodeWithText("Delete expense").performClick()
        compose.onNodeWithText("Keep expense").performClick()
        compose.onNodeWithText("Delete expense").performClick()
        compose.onNodeWithText("Confirm delete").performClick()
        compose.onNodeWithText("No expenses yet. Add your first purchase.").assertExists()
        compose.onNodeWithText("Undo delete").performClick()
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Back to expenses"))
        compose.onNodeWithText("Back to expenses").performClick()
        compose.onNodeWithText("Filters and views").performClick()
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Search items or notes"))
        compose.onNodeWithText("Search items or notes").performTextInput("missing")
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("No expenses match these filters. Clear filters to see all purchases."))
        compose.onNodeWithText("No expenses match these filters. Clear filters to see all purchases.").assertExists()
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Clear filters"))
        compose.onNodeWithText("Clear filters").performClick()
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Lunch"))
        compose.onNodeWithText("Lunch").assertExists()
        compose.runOnIdle { assertEquals(3,writes) }
    }
}
