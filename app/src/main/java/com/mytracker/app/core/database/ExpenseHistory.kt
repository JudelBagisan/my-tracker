package com.mytracker.app.core.database

import androidx.room.withTransaction
import com.mytracker.app.core.expense.*
import java.time.LocalDate
import java.time.OffsetDateTime
import java.util.UUID
import kotlinx.serialization.json.*

data class ExpenseConflict(
    val phone: Expense, val phoneDeleted: Boolean, val phoneVersion: Long,
    val cloud: Expense, val cloudDeleted: Boolean, val cloudVersion: Long,
) {
    val id get() = phone.id.value
}

enum class Resolution { PHONE, CLOUD }

internal data class PurchaseState(val expense: Expense, val version: Long, val pending: Boolean)
internal data class Ledger(val purchases: List<PurchaseState>, val conflicts: List<ExpenseConflict>)

internal fun PendingOperation.purchaseId(): String? {
    val json = Json.parseToJsonElement(payload).jsonObject
    return when (json["action"]?.jsonPrimitive?.content) {
        "upsert_expense", "delete_expense" -> json.getValue("id").jsonPrimitive.content
        else -> null
    }
}

// A purchase under review must not block uploads for other purchases.
internal suspend fun TrackerDao.nextUpload(): PendingOperation? {
    val blocked = conflicts().mapTo(hashSetOf()) { it.expenseId }
    return if (blocked.isEmpty()) head() else pending().firstOrNull { it.purchaseId() !in blocked }
}

internal data class Snapshot(val expense: Expense, val revision: Long, val deletedAt: Long?)

private fun JsonObject.field(name: String) = getValue(name).jsonPrimitive
internal fun JsonObject.decode(bookId: String): Snapshot {
    require(field("book_id").content == bookId && field("currency").content == "PHP")
    val book = ExpenseId(bookId)
    val items = getValue("items").jsonArray.map { element ->
        val item = element.jsonObject
        val category = item.field("category_id").contentOrNull?.let {
            ExpenseCategory(ExpenseId(it), book, requireNotNull(item.field("category_name").contentOrNull))
        }
        ExpenseItem(ExpenseId(item.field("id").content), item.field("name").content,
            PhpMoney(item.field("unit_price_centavos").long), item.field("quantity").int, category)
    }
    val expense = Expense(ExpenseId(field("id").content), book, LocalDate.parse(field("date").content),
        items, PaymentMethod.valueOf(field("payment_method").content), requireNotNull(field("note").contentOrNull))
    val deleted = field("deleted_at").contentOrNull?.let { OffsetDateTime.parse(it).toInstant().toEpochMilli() }
    return Snapshot(expense, field("revision").long.also { require(it > 0) }, deleted)
}

internal suspend fun ExpenseDao.readPurchase(row: ExpenseRow): Expense {
    check(row.currency == "PHP")
    val book = ExpenseId(row.bookId)
    return Expense(ExpenseId(row.id), book, LocalDate.parse(row.date), items(row.id).map { item ->
        val category = item.categoryId?.let { ExpenseCategory(ExpenseId(it), book, checkNotNull(category(it)).name) }
        ExpenseItem(ExpenseId(item.id), item.name, PhpMoney(item.unitPriceCentavos), item.quantity, category)
    }, PaymentMethod.valueOf(row.paymentMethod), row.note)
}

internal suspend fun TrackerDatabase.ledger() = withTransaction {
    val pending = records().pending().mapNotNullTo(hashSetOf()) { it.purchaseId() }
    val dao = expenses()
    val rows = dao.all().map { PurchaseState(dao.readPurchase(it), it.localRevision, it.id in pending) }
    val conflicts = records().conflicts().map { conflict ->
        val phone = checkNotNull(dao.expense(conflict.expenseId))
        val cloud = Json.parseToJsonElement(conflict.snapshot).jsonObject.decode(phone.bookId)
        ExpenseConflict(dao.readPurchase(phone), phone.deletedAt != null, phone.localRevision,
            cloud.expense, cloud.deletedAt != null, cloud.revision)
    }
    Ledger(rows, conflicts)
}

internal suspend fun ExpenseDao.storePurchase(expense: Expense, revision: Long?, version: Long, deleted: Long? = null) {
    val book = expense.bookId.value
    val id = expense.id.value
    expense.items.mapNotNull { it.category }.distinctBy { it.id }.forEach { value ->
        val row = CategoryRow(value.id.value, book, value.name)
        val old = category(row.id)
        if (old == null) addCategory(row) else require(old == row) { "Category snapshot has changed" }
    }
    putExpense(ExpenseRow(id, book, expense.date.toString(), "PHP", expense.paymentMethod.name,
        expense.note, revision, version, deleted))
    removeItems(id)
    addItems(expense.items.mapIndexed { index, item -> ItemRow(item.id.value, id, book, index, item.name,
        item.unitPrice.centavos, item.quantity, item.category?.id?.value) })
}

/** The page and its resume point become visible together, even across process death. */
internal suspend fun TrackerDatabase.applyPage(owner: String, book: String, after: Long, page: JsonArray) = withTransaction {
    val records = records()
    val collection = checkNotNull(records.collection(book))
    require(collection.ownerId == owner && collection.kind == "expense_book")
    check((records.position(book) ?: 0L) == after)
    require(page.size in 1..100)
    val pending = records.pending().filter { it.recordId == book }.mapNotNullTo(hashSetOf()) { it.purchaseId() }
    val dao = expenses()
    var cursor = after
    for (element in page) {
        val change = element.jsonObject
        // F10 serializes cursor allocation under a book lock. A gap requires recovery.
        cursor = Math.addExact(cursor, 1L)
        require(change.field("cursor").long == cursor)
        val raw = change.getValue("expense").jsonObject
        val snapshot = raw.decode(book)
        val id = snapshot.expense.id.value
        val current = dao.expense(id)
        require(current == null || current.bookId == book)
        if (snapshot.revision <= (current?.serverRevision ?: 0L)) continue
        if (id in pending) {
            if (snapshot.revision > (records.conflict(id)?.revision ?: 0L)) {
                records.putConflict(ConflictRow(id, snapshot.revision, raw.toString()))
            }
        } else {
            dao.storePurchase(snapshot.expense, snapshot.revision, Math.addExact(current?.localRevision ?: 0L, 1L),
                snapshot.deletedAt)
        }
    }
    records.advance(CursorRow(book, cursor))
    cursor
}

/** Only the exact pair the user reviewed can be resolved. A later server write still has to pass F10. */
internal suspend fun TrackerDatabase.resolveConflict(review: ExpenseConflict, choice: Resolution): Boolean = withTransaction {
    val records = records()
    val conflict = records.conflict(review.id) ?: return@withTransaction false
    val phone = checkNotNull(expenses().expense(review.id))
    if (phone.localRevision != review.phoneVersion || conflict.revision != review.cloudVersion)
        return@withTransaction false
    val cloud = Json.parseToJsonElement(conflict.snapshot).jsonObject.decode(phone.bookId)
    check(cloud.expense.id.value == phone.id && cloud.revision == conflict.revision)
    val operations = records.pending().filter { it.recordId == phone.bookId && it.purchaseId() == phone.id }
    check(operations.isNotEmpty())
    operations.forEach { check(records.acknowledge(it.operationId) == 1) }
    val version = Math.addExact(phone.localRevision, 1L)
    if (choice == Resolution.CLOUD || (phone.deletedAt != null && cloud.deletedAt != null)) {
        expenses().storePurchase(cloud.expense, cloud.revision, version, cloud.deletedAt)
    } else {
        // Collapse only this purchase's superseded operations into one new, revision-checked write.
        val payload = Json.parseToJsonElement(operations.last().payload).jsonObject
        val updated = JsonObject(payload + ("expected_revision" to JsonPrimitive(cloud.revision)))
        expenses().putExpense(phone.copy(serverRevision = cloud.revision, localRevision = version))
        records.enqueue(PendingOperation(operationId = UUID.randomUUID().toString(), recordId = phone.bookId,
            payload = updated.toString(), createdAtMillis = System.currentTimeMillis()))
    }
    records.removeConflict(phone.id)
    true
}
