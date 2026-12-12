package com.mytracker.app.feature.expenses

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.unit.dp
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.mytracker.app.core.database.LocalCollection
import com.mytracker.app.core.database.ExpenseConflict
import com.mytracker.app.core.database.Resolution
import com.mytracker.app.core.designsystem.MyTrackerTheme
import com.mytracker.app.core.sync.UploadPhase
import com.mytracker.app.core.sync.UploadState
import com.mytracker.app.core.expense.*
import com.mytracker.app.feature.home.HomeScreen
import com.mytracker.app.feature.shell.SettingsScreen
import java.io.File
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h873dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class VisualRedesignTest {
    @get:Rule val compose = createComposeRule()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    @After fun close() { scope.cancel() }
    private fun id() = UUID.randomUUID().toString()

    @Test fun filtersAndScreenshots() {
        val controller = ExpenseController(scope)
        val book = LocalCollection(id(),id(),"expense_book","Personal expenses",1)
        val rows = listOf("Groceries" to 124550L,"Coffee" to 14500L,"Transport" to 8500L).map { (name, cents) ->
            SavedExpense(Expense(ExpenseId(id()),ExpenseId(book.id),LocalDate.of(2026,12,12),
                listOf(ExpenseItem(ExpenseId(id()),name,PhpMoney(cents)))),true,book.ownerId)
        }
        var dark by mutableStateOf(false)
        compose.setContent { MyTrackerTheme(darkTheme=dark) { Surface(Modifier.fillMaxSize()) { ExpenseScreen(controller, Modifier.fillMaxSize()) } } }
        compose.runOnIdle { controller.bind(object : ExpenseDataSource {
            override suspend fun books() = listOf(book)
            override suspend fun expenses() = rows
            override suspend fun save(expense: Expense, operationId: String) = Unit
            override suspend fun delete(id: String, operationId: String) = Unit
        }) }
        compose.waitForIdle()
        capture("expenses-light")
        compose.runOnIdle { dark = true }; compose.waitForIdle(); capture("expenses-dark")
        compose.runOnIdle { dark = false }
        compose.onNodeWithContentDescription("Filters and views").performClick()
        compose.onNodeWithText("Search items or notes").performTextInput("Coffee")
        compose.runOnIdle { assertEquals("",controller.state.value.filter.search) }
        capture("filters")
        compose.onNodeWithContentDescription("Close filters").performClick()
        compose.runOnIdle { assertEquals("",controller.state.value.filter.search) }
        compose.onNodeWithContentDescription("Filters and views").performClick()
        compose.onNodeWithText("Search items or notes").performTextInput("Coffee")
        compose.onNodeWithText("Apply filters").performScrollTo().performClick()
        compose.runOnIdle { assertEquals("Coffee",controller.state.value.filter.search) }
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Coffee"))
        compose.onNodeWithText("Coffee").performClick()
        capture("expense-detail")
        compose.onNodeWithText("Edit expense").performClick()
        capture("expense-form")
    }

    private fun capture(name: String) {
        compose.waitForIdle()
        val directory=File("build/ui-review").apply { mkdirs() }
        val view = (compose.onAllNodes(isRoot()).onLast().fetchSemanticsNode().root as ViewRootForTest).view
        compose.runOnIdle {
            val bitmap = Bitmap.createBitmap(view.width,view.height,Bitmap.Config.ARGB_8888)
            view.draw(Canvas(bitmap))
            File(directory,"$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG,100,it) }
            bitmap.recycle()
        }
    }

    @Test @Config(qualifiers = "w375dp-h812dp") fun smallPhoneAndLargeText() {
        var settings by mutableStateOf(false)
        var start by mutableStateOf("Home")
        compose.setContent {
            val density=LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density,2f)) {
                MyTrackerTheme {
                    Surface(Modifier.fillMaxSize()) {
                        val modifier=Modifier.fillMaxSize().then(Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState())).padding(20.dp)
                        if(settings) SettingsScreen("test@example.com",null,false,false,{},start,3,{start=it},modifier)
                        else HomeScreen({settings=true},{},modifier)
                    }
                }
            }
        }
        capture("home-large-text")
        compose.onNodeWithText("Open expenses").performScrollTo().assertIsDisplayed().performClick()
        compose.onNodeWithText("Start screen").performScrollTo().performClick()
        compose.onNodeWithText("Calendar").performScrollTo().performClick()
        compose.runOnIdle { assertEquals("Calendar",start) }
        capture("settings-large-text")
    }

    @Test fun compareAndConfirmLatestOnly() {
        val book = ExpenseId(id())
        val phone = Expense(ExpenseId(id()), book, LocalDate.of(2026,12,13),
            listOf(ExpenseItem(ExpenseId(id()), "Lunch", PhpMoney(15000))))
        val cloud = Expense(phone.id, book, phone.date, phone.items.map { it.copy(quantity = 2) })
        var review by mutableStateOf(ExpenseConflict(phone, false, 2, cloud, false, 5))
        var decision: Resolution? = null
        var dark by mutableStateOf(false)
        compose.setContent {
            MyTrackerTheme(darkTheme = dark) {
                ConflictReview(listOf(review), false, {}, {}, { _, choice -> decision = choice })
            }
        }
        compose.onNodeWithText("Lunch").performClick()
        compose.onNodeWithText("This phone").assertExists()
        compose.onNodeWithText("Cloud").assertExists()
        capture("conflict-light")
        compose.runOnIdle { dark = true }
        capture("conflict-dark")
        compose.onNodeWithText("Use phone version").performScrollTo().performClick()
        compose.onNodeWithText("Cancel").performClick()
        compose.runOnIdle { assertNull(decision) }
        compose.onNodeWithText("Use cloud version").performScrollTo().performClick()
        compose.runOnIdle { review = review.copy(cloudDeleted = true, cloudVersion = 6) }
        compose.onNodeWithText("Keep cloud copy").assertDoesNotExist()
        compose.onNodeWithText("Compare again").performClick()
        compose.onNodeWithText("Deleted").assertExists()
        compose.onNodeWithText("Use cloud version").performScrollTo().performClick()
        compose.onNodeWithText("Keep cloud copy").performClick()
        compose.runOnIdle { assertEquals(Resolution.CLOUD, decision) }
    }

    @Test fun uploadStatusAndManualRetry() {
        var retries = 0
        var signOuts = 0
        var count by mutableIntStateOf(2)
        compose.setContent {
            MyTrackerTheme { Surface(Modifier.fillMaxSize()) {
                SettingsScreen("test@example.com",null,false,false,{ signOuts++ },"Home",count,{},
                    Modifier.fillMaxSize().verticalScroll(androidx.compose.foundation.rememberScrollState()).padding(20.dp),
                    UploadState("owner",UploadPhase.PAUSED), { retries++ })
            } }
        }
        compose.onNodeWithText("Sync paused · Try again").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Retry upload").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(1,retries); count = 0 }
        compose.onNodeWithText("Sync now").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(2,retries) }
        compose.onNodeWithText("Retry upload").assertDoesNotExist()
        compose.onNodeWithText("Sign out").performScrollTo().performClick()
        compose.onNodeWithText("Stay signed in").performClick()
        compose.runOnIdle { assertEquals(0,signOuts) }
    }

    @Test @Config(qualifiers = "w873dp-h393dp-land") fun landscapeHome() {
        compose.setContent { MyTrackerTheme { Surface(Modifier.fillMaxSize()) {
            HomeScreen({}, {}, Modifier.fillMaxSize().verticalScroll(androidx.compose.foundation.rememberScrollState()).padding(20.dp))
        } } }
        compose.onNodeWithText("Open expenses").performScrollTo().assertIsDisplayed()
        capture("home-landscape")
    }
}
