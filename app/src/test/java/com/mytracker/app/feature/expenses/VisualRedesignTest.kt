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
import com.mytracker.app.feature.insights.*
import com.mytracker.app.feature.calendar.*
import com.mytracker.app.core.database.ActivityRow
import com.mytracker.app.feature.home.dashboard
import com.mytracker.app.feature.home.Dashboard
import com.mytracker.app.feature.shell.SettingsScreen
import com.mytracker.app.feature.shell.SettingsActions
import com.mytracker.app.core.database.LocalDataState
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

    private fun homeData(): Dashboard {
        val date = LocalDate.of(2026, 12, 13)
        val book = LocalCollection(id(), id(), "expense_book", "Personal", 1)
        val rows = listOf("Coffee" to "Food", "Jeepney" to "Transport",
            "Groceries" to "Shopping", "Electricity" to "Bills").mapIndexed { i, (name, category) ->
            val item = ExpenseItem(ExpenseId(id()), name, PhpMoney(listOf(12500L, 1600L, 135050L, 174000L)[i]),
                category = ExpenseCategory(ExpenseId(id()), ExpenseId(book.id), category))
            SavedExpense(Expense(ExpenseId(id()), ExpenseId(book.id), date.minusDays(i.toLong()), listOf(item)), i == 0, book.ownerId)
        }
        return requireNotNull(dashboard(book.ownerId, ExpenseUiState(books = listOf(book), saved = rows), date))
    }

    @Test fun reportViews() {
        val data = homeData()
        val filter = ExpenseFilter(ExpensePeriod.MONTH, data.date.toString())
        val report = requireNotNull(PersonalSpending.from(data.book.ownerId, listOf(data.book), data.recent)).report(filter)
        var large by mutableStateOf(false)
        var next = ""
        var filters = false
        compose.setContent {
            MyTrackerTheme(darkTheme = large) {
                val density = LocalDensity.current
                CompositionLocalProvider(LocalDensity provides Density(density.density, if (large) 1.6f else 1f)) {
                    Surface(Modifier.fillMaxSize(), color = androidx.compose.material3.MaterialTheme.colorScheme.background) {
                        InsightsContent(report, filter, "Personal", Modifier.fillMaxSize(), "",
                            { filters = true }, { next = it.anchor }, {})
                    }
                }
            }
        }
        compose.onNodeWithText("₱3,231.50").assertIsDisplayed()
        compose.onNodeWithContentDescription("Next period").performClick()
        compose.onNodeWithContentDescription("Report filters").performClick()
        compose.runOnIdle { assertTrue(filters); assertEquals("2027-01-01", next) }
        capture("insights")
        compose.onNodeWithText("Show values").performScrollTo().performClick()
        compose.onNodeWithText("Dec 1, 2026").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Hide values").performScrollTo().performClick()
        compose.runOnIdle { large = true }
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("By category"))
        compose.onNodeWithText("Bills").performScrollTo().assertIsDisplayed()
        capture("insights-large")
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("1. Electricity"))
        compose.onNodeWithText("1. Electricity").performScrollTo().assertIsDisplayed()
        compose.onNodeWithContentDescription("Report filters").assertIsDisplayed()
        compose.onNodeWithText("Personal").assertIsDisplayed()
        capture("insights-ranked")
    }

    @Test fun reviewActivity() {
        val row = EventDraft(id(), title = "Phone title", allDay = true).record()
        val pair = com.mytracker.app.core.database.ActivityConflict(row, row.copy(title = "Cloud title", serverRevision = 2))
        var decision: Resolution? = null
        compose.setContent {
            MyTrackerTheme {
                Surface(Modifier.fillMaxSize()) {
                    ActivityReview(pair, false) { _, value -> decision = value }
                }
            }
        }
        compose.onNodeWithText("Review changes").performClick()
        compose.onNodeWithText("Cloud title").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Use cloud version").performScrollTo().performClick()
        compose.onNodeWithText("Cancel").performClick()
        compose.runOnIdle { assertNull(decision) }
        compose.onNodeWithText("Keep phone version").performScrollTo().performClick()
        compose.onNodeWithText("Confirm").performClick()
        compose.runOnIdle { assertEquals(Resolution.PHONE, decision) }
    }

    @Test @Config(qualifiers = "w360dp-h800dp") fun agendaNavigation() {
        val controller = CalendarController(scope)
        val calendar = LocalCollection(id(), id(), "calendar", "Personal", 1)
        val date = LocalDate.of(2026, 12, 31)
        val shift = EventDraft(calendar.id, title = "Evening shift", date = date, time = java.time.LocalTime.of(23, 30), hasEnd = true)
        val rows = listOf(shift.record(), shift.copy(id = id(), title = "Call", hasEnd = false).record(),
            EventDraft(calendar.id, title = "Holiday", date = date, allDay = true).record())
        controller.bind(object : CalendarSource {
            override suspend fun calendar() = calendar
            override suspend fun list(calendarId: String) = rows
            override suspend fun write(event: ActivityRow, operationId: String, delete: Boolean) = Unit
        })
        compose.setContent {
            MyTrackerTheme(darkTheme = false) {
                Surface(Modifier.fillMaxSize(), color = androidx.compose.material3.MaterialTheme.colorScheme.background) {
                    CalendarScreen(controller, Modifier.fillMaxSize())
                }
            }
        }
        compose.waitForIdle()
        compose.runOnIdle { controller.navigate(date) }
        compose.onNodeWithText("Holiday").assertIsDisplayed()
        capture("agenda-day")
        compose.onNodeWithText("Year").performClick()
        capture("calendar-year")
        compose.onNodeWithText("Dec").performScrollTo().performClick()
        compose.onNodeWithText("6").assertIsDisplayed()
        capture("calendar-month")
        compose.onNodeWithContentDescription("Thursday, December 31, 2026, 3 activities").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(CalendarView.DAY, controller.state.value.view); assertEquals(date, controller.state.value.day) }
        compose.onNodeWithContentDescription("Next day").performClick()
        compose.onNodeWithText("Evening shift").assertIsDisplayed()
        compose.onNodeWithText("Holiday").assertDoesNotExist()
        compose.onNodeWithContentDescription("Filter activities").performClick()
        compose.onNodeWithText("Title, location or notes").performTextInput("Holiday")
        compose.onNodeWithText("Apply").performClick()
        compose.onNodeWithText("No matching activities").assertIsDisplayed()
        compose.onNodeWithText("Week").performClick()
        capture("agenda-week")
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Thu, Dec 31, 2026"))
        compose.onNodeWithText("Thu, Dec 31, 2026").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(date, controller.state.value.day); assertFalse(controller.state.value.weekly) }
    }

    @Test fun reminderOptions() {
        val app = org.robolectric.RuntimeEnvironment.getApplication()
        org.robolectric.Shadows.shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        val notifications = app.getSystemService(android.app.NotificationManager::class.java)
        org.robolectric.Shadows.shadowOf(notifications).setNotificationsEnabled(true)
        org.robolectric.shadows.ShadowAlarmManager.setCanScheduleExactAlarms(false)
        var draft by mutableStateOf(EventDraft(id(), title = "Trip", allDay = true))
        compose.setContent {
            MyTrackerTheme(darkTheme = false) {
                androidx.compose.foundation.layout.Column(Modifier.fillMaxSize().padding(20.dp)) {
                    ReminderControls(draft, { draft = it(draft) }, true)
                }
            }
        }
        compose.runOnIdle {
            assertNull(draft.reminder)
            assertNull(notifications.getNotificationChannel(com.mytracker.app.core.notifications.REMINDER_CHANNEL))
        }
        compose.onNodeWithContentDescription("Remind me").performClick()
        compose.onNodeWithText("All-day alert · Manila").assertIsDisplayed()
        compose.onNodeWithText("Allow exact alarms").assertIsDisplayed()
        compose.onNodeWithText("At selected time").performClick()
        compose.onNodeWithText("15 minutes before").performClick()
        compose.runOnIdle { assertEquals(15, draft.reminder?.minutes) }
        capture("reminder-options")
        compose.onNodeWithContentDescription("Remind me").performClick()
        compose.runOnIdle { assertNull(draft.reminder) }
        org.robolectric.Shadows.shadowOf(notifications).setNotificationsEnabled(false)
        compose.onNodeWithContentDescription("Remind me").performClick()
        compose.onNodeWithText("Notification settings").assertIsDisplayed()
        compose.runOnIdle { assertNull(draft.reminder) }
    }

    @Test fun upcomingAndTap() {
        val controller = CalendarController(scope)
        val calendar = LocalCollection(id(), id(), "calendar", "Personal", 1)
        val date = LocalDate.now(agendaZone).plusDays(1)
        val rows = listOf(EventDraft(calendar.id, title = "Clinic appointment", date = date).record(),
            EventDraft(calendar.id, title = "Holiday", allDay = true, date = date).record())
        controller.bind(object : CalendarSource {
            override suspend fun calendar() = calendar
            override suspend fun list(calendarId: String) = rows
            override suspend fun write(event: ActivityRow, operationId: String, delete: Boolean) = Unit
        })
        var opened = 0
        compose.setContent {
            MyTrackerTheme(darkTheme = false) {
                CalendarRequests(calendar.ownerId, controller) { opened++ }
                Surface(Modifier.fillMaxSize().padding(20.dp)) {
                    androidx.compose.foundation.layout.Column { UpcomingActivities(calendar.ownerId, controller) { opened++ } }
                }
            }
        }
        compose.waitForIdle()
        capture("home-upcoming")
        compose.onNodeWithText("Clinic appointment").performClick()
        compose.waitForIdle()
        compose.runOnIdle {
            assertEquals(rows.first().id, controller.state.value.selected)
            controller.requestOpen(com.mytracker.app.core.notifications.ReminderTarget("wrong", rows.last().id))
        }
        compose.waitForIdle()
        compose.runOnIdle {
            assertEquals(1, opened)
            assertEquals(rows.first().id, controller.state.value.selected)
            val account = com.mytracker.app.core.database.AccountStorage.accountFileKey(calendar.ownerId)
            controller.requestOpen(com.mytracker.app.core.notifications.ReminderTarget(account, rows.last().id))
        }
        compose.waitForIdle()
        compose.runOnIdle { assertEquals(2, opened); assertEquals(rows.last().id, controller.state.value.selected) }
    }

    @Test fun activityViews() {
        val controller = CalendarController(scope)
        val calendar = LocalCollection(id(), id(), "calendar", "Personal", 1)
        val rows = mutableListOf<ActivityRow>()
        controller.bind(object : CalendarSource {
            override suspend fun calendar() = calendar
            override suspend fun list(calendarId: String) = rows.toList()
            override suspend fun write(event: ActivityRow, operationId: String, delete: Boolean) {
                rows.removeAll { it.id == event.id }
                if (!delete) rows.add(event)
            }
        })
        compose.setContent {
            MyTrackerTheme(darkTheme = false) {
                Surface(Modifier.fillMaxSize(), color = androidx.compose.material3.MaterialTheme.colorScheme.background) {
                    CalendarScreen(controller, Modifier.fillMaxSize())
                }
            }
        }
        compose.onNodeWithText("Add activity").performClick()
        compose.onNodeWithText("Activity title").performTextInput("Dentist")
        capture("calendar-editor")
        compose.onNodeWithText("Start date").performClick()
        compose.onNodeWithText("Use date").performClick()
        compose.onNodeWithText("Start time").performClick()
        compose.onNodeWithText("Use time").performClick()
        compose.onNodeWithText("Time zone").performClick()
        compose.onNodeWithText("Search city or zone").performTextInput("Tokyo")
        compose.onNodeWithText("Asia/Tokyo").performClick()
        compose.onNodeWithText("Asia/Tokyo").assertIsDisplayed()
        compose.onNodeWithContentDescription("All day").performClick()
        compose.onNodeWithText("Save activity").performScrollTo().performClick()
        compose.onNodeWithText("All day").assertIsDisplayed()
        compose.onNodeWithText("Edit activity").performClick()
        compose.onNodeWithText("Scheduled").performClick()
        compose.onNodeWithText("Completed").performClick()
        compose.onNodeWithText("Save activity").performScrollTo().performClick()
        compose.onNodeWithText("Completed").assertIsDisplayed()
        compose.onNodeWithContentDescription("Back to calendar").performClick()
        capture("calendar-list")
        compose.onNodeWithText("Dentist").performClick()
        compose.onNodeWithText("Delete activity").performClick()
        compose.onNodeWithText("Cancel").performClick()
        compose.onNodeWithText("Delete activity").performClick()
        compose.onNodeWithText("Delete").performClick()
        compose.onNodeWithText("No activities yet").assertIsDisplayed()
        compose.runOnIdle { assertTrue(rows.isEmpty()) }
    }

    @Test fun dashboardActions() {
        val data = homeData()
        var dark by mutableStateOf(false)
        var added = false
        var opened = ""
        var filter: ExpensePeriod? = null
        var sync = false
        compose.setContent {
            MyTrackerTheme(darkTheme = dark) {
                Surface(Modifier.fillMaxSize(), color = androidx.compose.material3.MaterialTheme.colorScheme.background) {
                    HomeScreen(data, data.date, { added = true }, { filter = it }, { opened = it }, { sync = true },
                        Modifier.fillMaxSize().verticalScroll(androidx.compose.foundation.rememberScrollState()).padding(24.dp),
                        pending = 1, offline = dark)
                }
            }
        }
        capture("home-dashboard-light")
        compose.onNodeWithText("₱3,231.50").performClick()
        compose.runOnIdle { assertEquals(ExpensePeriod.MONTH, filter) }
        compose.onNodeWithText("Today").performClick()
        compose.runOnIdle { assertEquals(ExpensePeriod.DAY, filter) }
        compose.onNodeWithText("Add expense").performClick()
        compose.onNodeWithText("1 pending").performClick()
        compose.onNodeWithText("Coffee").performScrollTo().performClick()
        compose.runOnIdle {
            assertTrue(added && sync)
            assertEquals(data.recent.first().expense.id.value, opened)
            dark = true
        }
        compose.onNodeWithText("Offline · 1 pending").performScrollTo().assertIsDisplayed()
        capture("home-dashboard-dark")
        compose.onNodeWithText("View all").performClick()
        compose.runOnIdle { assertEquals(ExpensePeriod.ALL, filter) }
    }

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

    @Test fun sharedViewerAndOwner() {
        val data = com.mytracker.app.feature.shared.SharedFixture()
        val controller = com.mytracker.app.feature.shared.SharedController(scope, data.rpc)
        controller.bind(data.account)
        // The IO result is dispatched onto Robolectric's paused main looper.
        fun awaitState(ready: () -> Boolean) {
            compose.waitUntil(10000) {
                org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
                ready()
            }
            compose.waitForIdle()
        }
        compose.setContent {
            MyTrackerTheme(darkTheme = false) {
                Surface(Modifier.fillMaxSize()) {
                    com.mytracker.app.feature.shared.SharedScreen(data.account, controller, Modifier.fillMaxSize())
                }
            }
        }
        awaitState { controller.state.value.ready }
        compose.onNodeWithText("Weekend trip").performClick()
        awaitState { controller.state.value.records.isNotEmpty() }
        compose.onNodeWithText("Read only").assertIsDisplayed()
        compose.onAllNodesWithText("₱311.00").assertCountEquals(2)
        compose.onNodeWithText("Lunch").performClick()
        compose.onNodeWithText("Edit").assertDoesNotExist()
        compose.onNodeWithText("Delete").assertDoesNotExist()
        capture("shared-viewer")
        compose.onNodeWithContentDescription("Export CSV").performClick()
        awaitState { compose.onAllNodesWithText("CSV preview").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Share CSV").assertIsDisplayed()
        compose.onNodeWithText("Cancel").performClick()
        compose.onNodeWithText("CSV preview").assertDoesNotExist()
        compose.onNodeWithText("Read only").assertIsDisplayed()
        data.role = "owner"
        compose.onNodeWithContentDescription("Refresh").performClick()
        awaitState { controller.state.value.selected?.role?.name == "OWNER" }
        compose.onNodeWithText("Add").assertIsDisplayed()
        capture("shared-owner")
        compose.onNodeWithText("Members").performClick()
        awaitState { controller.state.value.managing }
        compose.onNodeWithText("Invite someone").assertIsDisplayed()
        compose.onNodeWithText("Transfer ownership").performScrollTo().performClick()
        compose.onNodeWithText("Cancel").performClick()
        assertEquals("owner", data.role)
        compose.onNodeWithText("Transfer ownership").performClick()
        compose.onNodeWithText("Confirm").performClick()
        awaitState { controller.state.value.selected?.role?.name == "EDITOR" }
        compose.onNodeWithText("Members").assertDoesNotExist()
        compose.onNodeWithText("Add").assertIsDisplayed()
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
        val data = homeData()
        var settings by mutableStateOf(false)
        var start by mutableStateOf("Home")
        compose.setContent {
            val density=LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density,2f)) {
                MyTrackerTheme {
                    Surface(Modifier.fillMaxSize()) {
                        val modifier=Modifier.fillMaxSize().then(Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState())).padding(20.dp)
                        if(settings) SettingsScreen("test@example.com",null,false,false,{},start,3,{start=it},modifier,
                            settings = SettingsActions(LocalDataState(pendingCount = 3), {}, { _, _ -> }, { _, _ -> error("Unexpected deletion") }))
                        else HomeScreen(data, data.date, {settings=true}, {}, {}, {}, modifier)
                    }
                }
            }
        }
        capture("home-large-text")
        compose.onNodeWithText("Add expense").performScrollTo().assertIsDisplayed().performClick()
        compose.onNodeWithText("Start screen").performScrollTo().performClick()
        compose.onNodeWithText("Calendar").performScrollTo().performClick()
        compose.runOnIdle { assertEquals("Calendar",start) }
        compose.onNodeWithText("Block screenshots and previews").performScrollTo().assertIsDisplayed()
        capture("settings-large-text")
        compose.onNodeWithText("Delete account").performScrollTo().performClick()
        compose.onNodeWithText("Unsynced changes").assertIsDisplayed()
        compose.onNodeWithText("Delete permanently").assertDoesNotExist()
        compose.onNodeWithText("Cancel").performClick()
    }

    @Test fun themeSelection() {
        var theme = ""
        var deletes = 0
        val settings = SettingsActions(LocalDataState(), {}, { mode, _ -> theme = mode.name }, { _, _ -> deletes++ })
        compose.setContent {
            MyTrackerTheme(darkTheme = true) {
                Surface(Modifier.fillMaxSize()) {
                    SettingsScreen("test@example.com", null, false, false, {}, "Home", 0, {},
                        Modifier.fillMaxSize().verticalScroll(androidx.compose.foundation.rememberScrollState()).padding(20.dp),
                        settings = settings)
                }
            }
        }
        compose.onNodeWithText("Theme · System").performScrollTo().performClick()
        compose.onNodeWithText("Dark").performClick()
        compose.runOnIdle { assertEquals("Dark", theme); assertEquals(0, deletes) }
    }

    @Test @Config(qualifiers = "w320dp-h640dp") fun accountControlsRequireConfirmation() {
        var deletes = 0
        var canceled = false
        // Exercise the form without relying on Robolectric to settle a secure IME window.
        compose.setContent {
            MyTrackerTheme(darkTheme = true) {
                Surface(Modifier.fillMaxSize()) {
                    com.mytracker.app.feature.shell.DeletionForm("test@example.com", 0, false,
                        cancel = { canceled = true }) { _, _ -> deletes++ }
                }
            }
        }
        val confirm = compose.onNodeWithText("Delete permanently")
        confirm.assertIsNotEnabled()
        capture("delete-confirmation")
        compose.onAllNodes(hasSetTextAction())[0].performTextInput("sample")
        confirm.assertIsNotEnabled()
        compose.onAllNodes(hasSetTextAction())[1].performTextInput("DELETE")
        confirm.assertIsEnabled()
        compose.onNodeWithText("Cancel").performScrollTo().performClick()
        compose.runOnIdle { assertTrue(canceled); assertEquals(0, deletes) }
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
        val data = homeData()
        compose.setContent { MyTrackerTheme { Surface(Modifier.fillMaxSize()) {
            HomeScreen(data, data.date, {}, {}, {}, {}, Modifier.fillMaxSize().verticalScroll(androidx.compose.foundation.rememberScrollState()).padding(20.dp))
        } } }
        compose.onNodeWithText("Add expense").performScrollTo().assertIsDisplayed()
        capture("home-landscape")
    }
}
