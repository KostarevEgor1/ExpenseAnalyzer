package com.expenseanalyzer.app.domain.importer

import com.expenseanalyzer.app.domain.model.Account
import com.expenseanalyzer.app.domain.model.DateRange
import com.expenseanalyzer.app.domain.model.Operation
import java.io.InputStream

enum class StatementFormat {
    ALFA_DEMO_CSV,
    TBANK_DEMO_CSV,
}

data class ImportContext(
    val fileId: String,
    val account: Account,
    val format: StatementFormat,
    val period: DateRange,
)

data class ParseError(
    val lineNumber: Int?,
    val message: String,
)

data class ParsedRow(
    val lineNumber: Int,
    val operation: Operation,
)

data class ParseResult(
    val rows: List<ParsedRow>,
    val errors: List<ParseError>,
)

fun interface StatementParser {
    /** Поток [input] закрывает вызывающий код. Здесь только читаем и нормализуем строки. */
    fun parse(input: InputStream, context: ImportContext): ParseResult
}
