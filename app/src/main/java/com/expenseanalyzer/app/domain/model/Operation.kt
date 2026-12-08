package com.expenseanalyzer.app.domain.model

import java.time.LocalDate

enum class Bank {
    ALFA,
    TBANK,
}

enum class CategoryId {
    GROCERIES,
    CAFE,
    TAXI,
    REPAIR,
    TRANSFER,
    INCOME,
    OTHER,
}

enum class OperationOrigin {
    IMPORTED,
    MANUAL,
}

data class Account(
    val id: String,
    val bank: Bank,
    val label: String,
    val currency: String = "RUB",
)

data class DateRange(
    val start: LocalDate,
    val endInclusive: LocalDate,
) {
    init {
        require(start <= endInclusive)
    }

    operator fun contains(date: LocalDate): Boolean = date >= start && date <= endInclusive
}

data class AccountCoverage(
    val account: Account,
    val periods: List<DateRange>,
)

data class ExternalKey(
    val accountId: String,
    val externalId: String,
)

/**
 * [id] remains stable across screens. [amountMinor] is signed: negative for a debit,
 * positive for a credit. [externalKey] identifies an operation within one account.
 */
data class Operation(
    val id: String,
    val accountId: String,
    val importFileId: String?,
    val externalId: String?,
    val date: LocalDate,
    val amountMinor: Long,
    val currency: String,
    val description: String,
    val sourceCategory: String?,
    val categoryId: CategoryId,
    val origin: OperationOrigin,
    val isConfirmedTransfer: Boolean = false,
) {
    val externalKey: ExternalKey?
        get() = externalId?.let { ExternalKey(accountId, it) }
}
