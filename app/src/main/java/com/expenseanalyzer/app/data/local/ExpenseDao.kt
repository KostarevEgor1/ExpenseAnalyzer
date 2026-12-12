package com.expenseanalyzer.app.data.local

import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

data class StoredOperation(
    @Embedded val operation: OperationEntity,
    val confirmed: Boolean,
)

data class CoverageRow(
    @Embedded val account: AccountEntity,
    val periodStart: Long,
    val periodEnd: Long,
)

data class StoredFile(
    @Embedded val file: ImportFileEntity,
    @Embedded(prefix = "owner_") val account: AccountEntity,
)

// Вторую сторону перевода ищем по всей базе, даже если она вне выбранного периода.
private const val LINKED = """
    EXISTS (SELECT 1 FROM transfer_decisions t
            WHERE t.status = 'CONFIRMED' AND (t.outgoingId = o.id OR t.incomingId = o.id))
"""
private const val READ_OPERATIONS = "SELECT o.*, " + LINKED + " AS confirmed FROM operations o "

@Dao
interface ExpenseDao {
    @Query(READ_OPERATIONS + "WHERE o.date BETWEEN :start AND :endDay ORDER BY o.date, o.id")
    fun observe(start: Long, endDay: Long): Flow<List<StoredOperation>>

    @Query("""
        SELECT DISTINCT a.*, f.periodStart, f.periodEnd
        FROM accounts a JOIN import_files f ON a.id = f.accountId
        ORDER BY a.id, f.periodStart, f.periodEnd
    """)
    fun coverage(): Flow<List<CoverageRow>>

    @Query(READ_OPERATIONS + "WHERE o.accountId = :account AND o.externalId IN (:keys)")
    suspend fun known(account: String, keys: List<String>): List<StoredOperation>

    @Query(READ_OPERATIONS + "WHERE NOT " + LINKED + " ORDER BY o.date, o.id")
    suspend fun unlinked(): List<StoredOperation>

    @Query(READ_OPERATIONS + "WHERE o.id = :id")
    suspend fun operation(id: String): StoredOperation?

    @Query("""
        SELECT f.*, a.id AS owner_id, a.bank AS owner_bank,
               a.label AS owner_label, a.currency AS owner_currency
        FROM import_files f JOIN accounts a ON f.accountId = a.id
        WHERE f.contentSha256 IN (:hashes)
    """)
    suspend fun files(hashes: List<String>): List<StoredFile>

    @Query("SELECT * FROM accounts WHERE id = :id")
    suspend fun account(id: String): AccountEntity?

    @Query("SELECT * FROM transfer_decisions WHERE outgoingId = :outId AND incomingId = :inId")
    suspend fun decision(outId: String, inId: String): TransferDecisionEntity?

    @Query("SELECT * FROM transfer_decisions WHERE status = 'REJECTED'")
    suspend fun rejected(): List<TransferDecisionEntity>

    @Insert suspend fun addAccount(account: AccountEntity)
    @Insert suspend fun addBatch(batch: ImportBatchEntity)
    @Insert suspend fun addFiles(files: List<ImportFileEntity>)
    @Insert suspend fun addOperations(operations: List<OperationEntity>)
    @Upsert suspend fun saveDecision(decision: TransferDecisionEntity)
}
