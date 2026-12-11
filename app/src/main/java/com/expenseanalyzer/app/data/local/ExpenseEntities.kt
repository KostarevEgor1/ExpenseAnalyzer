package com.expenseanalyzer.app.data.local

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/** Bank and other enum values are stored by their stable enum names. */
@Entity(
    tableName = "accounts",
    indices = [Index(value = ["bank", "label"], unique = true)],
)
data class AccountEntity(
    @PrimaryKey val id: String,
    val bank: String,
    val label: String,
    val currency: String = "RUB",
)

@Entity(
    tableName = "categories",
    indices = [Index(value = ["name"], unique = true)],
)
data class CategoryEntity(
    @PrimaryKey val id: String,
    val name: String,
)

@Entity(tableName = "import_batches")
data class ImportBatchEntity(
    @PrimaryKey val id: String,
    val createdAt: Long,
    val insertedCount: Int,
    val duplicateCount: Int,
    val skippedConflictCount: Int,
)

/** Period bounds are inclusive and stored as LocalDate.toEpochDay(). */
@Entity(
    tableName = "import_files",
    foreignKeys = [
        ForeignKey(
            entity = ImportBatchEntity::class,
            parentColumns = ["id"],
            childColumns = ["batchId"],
            onDelete = ForeignKey.RESTRICT,
        ),
        ForeignKey(
            entity = AccountEntity::class,
            parentColumns = ["id"],
            childColumns = ["accountId"],
            onDelete = ForeignKey.RESTRICT,
        ),
    ],
    indices = [
        Index(value = ["batchId"]),
        Index(value = ["accountId"]),
        Index(value = ["contentSha256"]),
    ],
)
data class ImportFileEntity(
    @PrimaryKey val id: String,
    val batchId: String,
    val accountId: String,
    val displayName: String,
    val format: String,
    val contentSha256: String,
    val periodStart: Long,
    val periodEnd: Long,
    val rowCount: Int,
    val insertedCount: Int,
    val duplicateCount: Int,
    val skippedConflictCount: Int,
)

/** Date is an epoch day; amounts are signed integer minor units. */
@Entity(
    tableName = "operations",
    foreignKeys = [
        ForeignKey(
            entity = AccountEntity::class,
            parentColumns = ["id"],
            childColumns = ["accountId"],
            onDelete = ForeignKey.RESTRICT,
        ),
        ForeignKey(
            entity = ImportFileEntity::class,
            parentColumns = ["id"],
            childColumns = ["importFileId"],
            onDelete = ForeignKey.RESTRICT,
        ),
        ForeignKey(
            entity = CategoryEntity::class,
            parentColumns = ["id"],
            childColumns = ["categoryId"],
            onDelete = ForeignKey.RESTRICT,
        ),
    ],
    indices = [
        Index(value = ["accountId", "externalId"], unique = true),
        Index(value = ["accountId"]),
        Index(value = ["importFileId"]),
        Index(value = ["date", "categoryId"]),
        Index(value = ["categoryId"]),
    ],
)
data class OperationEntity(
    @PrimaryKey val id: String,
    val accountId: String,
    val importFileId: String?,
    val externalId: String?,
    val date: Long,
    val amountMinor: Long,
    val currency: String,
    val description: String,
    val sourceCategory: String?,
    val categoryId: String,
    val origin: String,
)

/** A confirmed transfer is derived from these decisions, not stored on operations. */
@Entity(
    tableName = "transfer_decisions",
    foreignKeys = [
        ForeignKey(
            entity = OperationEntity::class,
            parentColumns = ["id"],
            childColumns = ["outgoingId"],
            onDelete = ForeignKey.RESTRICT,
        ),
        ForeignKey(
            entity = OperationEntity::class,
            parentColumns = ["id"],
            childColumns = ["incomingId"],
            onDelete = ForeignKey.RESTRICT,
        ),
    ],
    indices = [
        Index(value = ["outgoingId", "incomingId"], unique = true),
        Index(value = ["outgoingId"]),
        Index(value = ["incomingId"]),
        Index(value = ["status"]),
    ],
)
data class TransferDecisionEntity(
    @PrimaryKey val id: String,
    val outgoingId: String,
    val incomingId: String,
    val status: String,
    val decidedAt: Long,
)
