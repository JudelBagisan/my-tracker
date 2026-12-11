package com.mytracker.app.core.database

import androidx.room.*

@Entity(tableName = "expense_categories", foreignKeys = [ForeignKey(
    entity = LocalCollection::class, parentColumns = ["id"], childColumns = ["bookId"], onDelete = ForeignKey.CASCADE,
)], indices = [Index("bookId"), Index(value = ["id", "bookId"], unique = true)])
internal data class CategoryRow(@PrimaryKey val id: String, val bookId: String, val name: String)

@Entity(tableName = "expenses", foreignKeys = [ForeignKey(
    entity = LocalCollection::class, parentColumns = ["id"], childColumns = ["bookId"], onDelete = ForeignKey.CASCADE,
)], indices = [Index(value = ["bookId", "date"]), Index(value = ["id", "bookId"], unique = true)])
internal data class ExpenseRow(
    @PrimaryKey val id: String, val bookId: String, val date: String,
    val currency: String, val paymentMethod: String, val note: String,
    val serverRevision: Long?, val localRevision: Long,
    @ColumnInfo(defaultValue = "NULL") val deletedAt: Long? = null,
)

@Entity(tableName = "expense_items", foreignKeys = [
    ForeignKey(entity = ExpenseRow::class, parentColumns = ["id", "bookId"],
        childColumns = ["expenseId", "bookId"], onDelete = ForeignKey.CASCADE),
    ForeignKey(entity = CategoryRow::class, parentColumns = ["id", "bookId"],
        childColumns = ["categoryId", "bookId"]),
], indices = [Index(value = ["expenseId", "bookId"]), Index(value = ["categoryId", "bookId"]),
    Index(value = ["expenseId", "position"], unique = true)])
internal data class ItemRow(
    @PrimaryKey val id: String, val expenseId: String, val bookId: String, val position: Int,
    val name: String, val unitPriceCentavos: Long, val quantity: Int, val categoryId: String?,
)

@Dao
internal interface ExpenseDao {
    @Query("SELECT * FROM expenses WHERE deletedAt IS NULL ORDER BY date DESC, id") suspend fun all(): List<ExpenseRow>
    @Query("SELECT * FROM expenses WHERE id = :id") suspend fun expense(id: String): ExpenseRow?
    @Query("SELECT * FROM expense_items WHERE expenseId = :id ORDER BY position") suspend fun items(id: String): List<ItemRow>
    @Query("SELECT * FROM expense_categories WHERE id = :id") suspend fun category(id: String): CategoryRow?
    @Insert suspend fun addCategory(row: CategoryRow)
    @Upsert suspend fun putExpense(row: ExpenseRow)
    @Insert suspend fun addItems(rows: List<ItemRow>)
    @Query("DELETE FROM expense_items WHERE expenseId = :id") suspend fun removeItems(id: String)
}
