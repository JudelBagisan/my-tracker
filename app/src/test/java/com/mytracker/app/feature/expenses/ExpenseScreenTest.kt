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
    }
}
