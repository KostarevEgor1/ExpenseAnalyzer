# Модель данных

Проект реляционной модели для Room/SQLite. Имена в таблицах — логические имена Kotlin-полей; конкретные миграции создаются при реализации. MVP использует все сущности, кроме Budget.

```mermaid
erDiagram
    ACCOUNT ||--o{ OPERATION : contains
    CATEGORY ||--o{ OPERATION : classifies
    IMPORT_BATCH ||--|{ IMPORT_FILE : contains
    ACCOUNT ||--o{ IMPORT_FILE : covers
    IMPORT_FILE o|--o{ OPERATION : originates
    OPERATION ||--o{ TRANSFER_DECISION : outgoing
    OPERATION ||--o{ TRANSFER_DECISION : incoming
    CATEGORY ||--o{ BUDGET : limits
```

Связи TransferDecision допускают несколько отклонённых кандидатов; только одна подтверждённая связь на операцию. Необязательный источник Operation нужен для будущего ручного ввода.

## Сущности и атрибуты

| Сущность | Поля (тип; ограничения) | Назначение |
|---|---|---|
| Account | `id: String` PK; `bank: Bank` (ALFA, TBANK; SBER в S2 после проверки, CASH в S2 для наличных); `label: String`; `currency: String = RUB` | Собственный счёт. Название выбирает пользователь, ID не зависит от имени файла. Список банков для импорта определяется доступными адаптерами |
| Category | `id: String` PK; `name: String` unique | Стабильный справочник: GROCERIES, CAFE, TAXI, REPAIR, TRANSFER, INCOME, OTHER |
| ImportBatch | `id: String` PK; `createdAt: Long` epoch millis; `insertedCount: Int`; `duplicateCount: Int`; `skippedConflictCount: Int` | Успешная атомарная загрузка; отмены/ошибки в БД не пишутся |
| ImportFile | `id: String` PK; `batchId: String` FK; `accountId: String` FK; `displayName: String`; `format: String`; `contentSha256: String`; `periodStart: LocalDate`; `periodEnd: LocalDate`; `rowCount: Int`; `insertedCount: Int`; `duplicateCount: Int`; `skippedConflictCount: Int` | Источник, отпечаток исходных байтов, покрытие и результат по файлу |
| Operation | `id: String` PK; `accountId: String` FK; `importFileId: String?` FK; `externalId: String?`; `date: LocalDate`; `amountMinor: Long`; `currency: String`; `description: String`; `sourceCategory: String?`; `categoryId: String` FK; `origin: Origin` (IMPORTED/MANUAL) | Нормализованная финансовая операция |
| TransferDecision | `id: String` PK; `outgoingId: String` FK; `incomingId: String` FK; `status: DecisionStatus` (CONFIRMED/REJECTED); `decidedAt: Long` | Решение пользователя о конкретной паре; отсутствие записи означает нерешённую пару |
| Budget (S2) | `id: String` PK; `categoryId: String` FK; `month: YearMonth`; `limitMinor: Long` | Месячный лимит |

## Ключи, индексы и инварианты

- UUID в строковом виде — внутренние идентификаторы, `externalId` задаётся источником. Составной уникальный индекс Operation `(accountId, externalId)`. В учебных CSV внешний ID обязателен. У ручных записей и операций из реальных форматов без стабильного ID в S2 он равен null. SQLite допускает несколько NULL в уникальном индексе.
- Account: уникальность `(bank, label)` в MVP; не объединять два счёта только по банку. Переименование не меняет id. При повторном импорте выбрать тот же счёт.
- Operation: индекс по `(date, categoryId)`, отдельный индекс по `accountId`, индекс `importFileId`. Импортированный источник обязан принадлежать тому же счёту; ручная запись имеет CASH-счёт и null для источника.
- TransferDecision: уникальный индекс `(outgoingId, incomingId)`; индексы по `outgoingId`, `incomingId` и статусу. Подтверждение проверяет в транзакции, что ни одна сторона не входит в другую подтверждённую пару. Проверить знаки, суммы, валюты, собственные разные счета и даты. Отклонённые пары не исключаются из статистики. При изменении решения обновляется запись той же пары.
- ImportFile: `periodStart <= periodEnd`. Индексы по `batchId`, `accountId` и `contentSha256`. Отпечаток хранится отдельным полем и не заменяет ID операции. Точные повторы файла допускаются в истории импорта. Проверка счёта и интервала при совпадении отпечатка выполняется по BR-02.
- Budget: уникальность `(categoryId, month)`; `limitMinor > 0`.
- Категории фиксированы в MVP, произвольные категории не обязательны. Справочник инициализируется при создании базы. Удаление связанных записей не входит в MVP; внешние ключи RESTRICT/NO ACTION. Очистка данных — через системные настройки приложения.
- LocalDate сохраняется как ISO `YYYY-MM-DD` или epochDay (выбрать один вариант; предлагается epochDay); YearMonth — `YYYY-MM`. Денежные значения — INTEGER. Время импорта не используется как дата операции.

## Состояние, которое не хранится в базе

`ImportPreview`: нормализованные строки, их статусы, ошибки, временные счета и интервалы, отпечатки файлов, конфликты назначения и решения пользователя. Новые счета записываются только вместе с подтверждённой партией. `ComparisonState`: выбранный месяц, включённые счета и пробелы покрытия, набор исключённых ID, вычисленные итоги и состояние загрузки. Сводка и агрегаты вычисляются из операций и подтверждённых связей.

## Пример связей

Счета A и T имеют по одному файлу в общей партии. Операции `A007` (−500 000 коп.) и `T006` (+500 000 коп.) связываются подтверждённым решением, но остаются самостоятельными строками. Покупка `T007` (−230 000 коп.) относится к REPAIR. Её ID передаётся в фильтр аналитики, не меняя запись.

## Запросы слоя данных

| Запрос | Результат |
|---|---|
| observeOperations(start, end) | Операции диапазона с категориями, счетами и признаком подтверждённого перевода |
| findKnownOperations(keys) | Пакетная проверка стабильных ID операций |
| findImportedFiles(hashes) | Проверка счёта и интервала при совпадении отпечатка |
| loadUnlinkedOperations() | Кандидаты для переводов |
| observeCoverage() | Объединяемые интервалы файлов по счетам |
| commitImport(preview) | Атомарный результат сохранения партии с решениями из предпросмотра |
| saveTransferDecision(decision) | Транзакционное решение по ранее сохранённой паре вне импорта |
| observeBudgets(month) (S2) | Лимиты месяца и категории |
