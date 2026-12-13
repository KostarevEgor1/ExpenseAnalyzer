package com.expenseanalyzer.app.data.importer

import com.expenseanalyzer.app.domain.importer.ImportContext
import com.expenseanalyzer.app.domain.importer.MAX_IMPORT_ROWS
import com.expenseanalyzer.app.domain.importer.MAX_OPERATION_MINOR
import com.expenseanalyzer.app.domain.importer.ParseError
import com.expenseanalyzer.app.domain.importer.ParseResult
import com.expenseanalyzer.app.domain.importer.ParsedRow
import com.expenseanalyzer.app.domain.importer.StatementFormat
import com.expenseanalyzer.app.domain.importer.StatementParser
import com.expenseanalyzer.app.domain.model.CategoryId
import com.expenseanalyzer.app.domain.model.Operation
import com.expenseanalyzer.app.domain.model.OperationOrigin
import java.io.InputStream
import java.io.InputStreamReader
import java.nio.charset.CharacterCodingException
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.time.format.ResolverStyle
import java.util.UUID

internal class DemoStatementParser : StatementParser {
    override fun parse(input: InputStream, context: ImportContext): ParseResult {
        val format = when (context.format) {
            StatementFormat.ALFA_DEMO_CSV -> alfa
            StatementFormat.TBANK_DEMO_CSV -> tbank
        }
        val rows = mutableListOf<ParsedRow>()
        val errors = mutableListOf<ParseError>()
        try {
            val csv = CsvRecords(InputStreamReader(input, Charsets.UTF_8.newDecoder()), format.separator)
            val header = csv.next()
            if (header?.fields?.map(String::trim) != format.columns) {
                return ParseResult(
                    emptyList(),
                    listOf(ParseError(
                        header?.line,
                        if (header == null) "Файл пуст." else "Заголовок не соответствует выбранному банку.",
                    )),
                )
            }
            var count = 0
            while (true) {
                val record = csv.next() ?: break
                if (record.fields == listOf("")) continue
                if (++count > MAX_IMPORT_ROWS) {
                    errors.add(ParseError(record.line, "В партии допускается до $MAX_IMPORT_ROWS строк."))
                    break
                }
                try {
                    rows.add(ParsedRow(record.line, parseOperation(record.fields, context, format)))
                } catch (invalid: IllegalArgumentException) {
                    errors.add(ParseError(record.line, requireNotNull(invalid.message)))
                }
            }
        } catch (invalid: CsvSyntax) {
            errors.add(ParseError(invalid.line, "Проверьте кавычки и разделители в CSV."))
        } catch (_: CharacterCodingException) {
            errors.add(ParseError(null, "Сохраните файл в кодировке UTF-8."))
        }
        return ParseResult(rows, errors)
    }

    private fun parseOperation(fields: List<String>, context: ImportContext, format: DemoFormat): Operation {
        require(fields.size == format.columns.size) { "Ожидается шесть колонок." }
        val (id, day, value, currency, category) = fields.map(String::trim)
        require(id.isNotEmpty()) { "Введите идентификатор операции." }
        val date = try {
            LocalDate.parse(day, format.date)
        } catch (_: DateTimeParseException) {
            throw IllegalArgumentException("Некорректная дата операции.")
        }
        require(date in context.period) { "Дата операции вне периода выписки." }
        require(currency == "RUB") { "Поддерживаются только суммы в рублях (RUB)." }
        require(format.amount.matches(value)) { "Введите сумму с точностью до двух знаков после разделителя." }
        val minor = value.replace(',', '.').toBigDecimal().movePointRight(2)
        val limit = MAX_OPERATION_MINOR.toBigDecimal()
        require(minor.signum() != 0 && minor.abs() <= limit) { "Сумма должна быть ненулевой и не больше 1 млрд ₽." }
        return Operation(
            id = UUID.randomUUID().toString(),
            accountId = context.account.id,
            importFileId = context.fileId,
            externalId = id,
            date = date,
            amountMinor = minor.longValueExact(),
            currency = currency,
            description = fields[5].trim(),
            sourceCategory = category.ifEmpty { null },
            categoryId = format.categories[category] ?: CategoryId.OTHER,
            origin = OperationOrigin.IMPORTED,
        )
    }

    private class DemoFormat(
        val separator: Char,
        decimal: Char,
        datePattern: String,
        val columns: List<String>,
        val categories: Map<String, CategoryId>,
    ) {
        val amount = Regex("[+-]?[0-9]+(?:${Regex.escape(decimal.toString())}[0-9]{1,2})?")
        val date = DateTimeFormatter.ofPattern(datePattern).withResolverStyle(ResolverStyle.STRICT)
    }

    private companion object {
        val alfa = DemoFormat(
            ';', ',', "dd.MM.uuuu",
            listOf("id", "date", "amount", "currency", "category", "description"),
            mapOf(
                "Продукты" to CategoryId.GROCERIES,
                "Кафе" to CategoryId.CAFE,
                "Такси" to CategoryId.TAXI,
                "Ремонт" to CategoryId.REPAIR,
                "Перевод" to CategoryId.TRANSFER,
                "Доход" to CategoryId.INCOME,
            ),
        )
        val tbank = DemoFormat(
            ',', '.', "uuuu-MM-dd",
            listOf("operation_id", "operation_date", "operation_amount", "currency", "category", "description"),
            mapOf(
                "Groceries" to CategoryId.GROCERIES,
                "Cafe" to CategoryId.CAFE,
                "Taxi" to CategoryId.TAXI,
                "Repair" to CategoryId.REPAIR,
                "Transfer" to CategoryId.TRANSFER,
                "Income" to CategoryId.INCOME,
            ),
        )
    }
}
