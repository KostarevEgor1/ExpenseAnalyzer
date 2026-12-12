# Архитектура приложения

## 1. Технологии и обоснование

| Технология | Роль |
|---|---|
| Kotlin, Android Studio, Gradle Kotlin DSL | Разработка и сборка Android-приложения |
| Jetpack Compose, Material 3 | Декларативный UI и стандартные компоненты |
| ViewModel, StateFlow | Управление состоянием экранов и однонаправленный поток данных |
| Kotlin Coroutines | Асинхронный ввод-вывод и вычисления без блокировки UI |
| Room / SQLite | Локальные операции, транзакции и ограничения БД |
| Navigation Compose | Три маршрута MVP, расширяемые во втором семестре |
| Storage Access Framework | Выбор конкретных файлов через Android без полного доступа к накопителю |
| CSV-парсер | Корректная обработка кавычек, разделителей, BOM; библиотеку согласовать |
| JUnit, Room in-memory, Compose UI tests | Модульные, интеграционные и UI-проверки |

Стартовый проект использует один Gradle-модуль `app`. MainActivity передаёт RoomExpenseRepository в Compose. ExpenseDatabase создаётся один раз на процесс. Минимальный API — 26. Версии AGP, Kotlin и зависимостей закреплены в [каталоге версий](../gradle/libs.versions.toml).

Официальные источники: [архитектурные рекомендации Android](https://developer.android.com/topic/architecture/recommendations), [выбор файлов](https://developer.android.com/training/data-storage/shared/documents-files), [Room](https://developer.android.com/codelabs/basic-android-kotlin-compose-persisting-data-room), [хранение данных](https://developer.android.com/training/data-storage/).

## 2. Слои и зависимости

```mermaid
flowchart TD
  UI[Compose: Сводка / Импорт / Аналитика] --> VM[ViewModel + StateFlow]
  VM --> UC[Use cases: Import / Summary / Compare / Transfer]
  UC --> RI[Repository interfaces]
  UC --> RULES[Pure Kotlin: validation / dedup / math]
  UC --> PARSE[StatementParser interface]
  CSV[AlfaDemoParser / TBankDemoParser] -. implements .-> PARSE
  REAL[Verified statement adapters / S2] -. implements .-> PARSE
  REPO[Room repository] -. implements .-> RI
  REPO --> DAO[Room DAO]
  DAO --> DB[(SQLite)]
  FILE[Android file picker] --> UI
```

UI отправляет события в ViewModel. ViewModel вызывает сценарии и публикует неизменяемый UiState. Чтение из Android URI выполняет адаптер слоя data. Сценарий импорта получает поток, а парсер работает с байтами и не зависит от Android. Слой domain не зависит от Android и Room. Data-реализации преобразуют сущности Room в доменные модели. Для небольшого MVP не нужно создавать отдельный use case на каждое простое действие.

## 3. Предлагаемая структура пакетов

```text
app/src/main/java/com/expenseanalyzer/app/
├── MainActivity.kt      # Точка входа и общий репозиторий
├── ui/
│   ├── navigation/
│   ├── theme/
│   ├── summary/
│   ├── importscreen/
│   └── analytics/
├── domain/
│   ├── model/
│   ├── repository/
│   ├── importer/
│   └── usecase/         # правила и сравнение
└── data/
    ├── local/          # entities, DAO, database, converters
    ├── repository/
    └── parser/         # адаптеры учебных CSV
```

В проекте есть три маршрута, доменные контракты, расчёты и реализация Room. Для чистой логики и парсеров предусмотрен `app/src/test`, для Room и Compose — `app/src/androidTest`. Исходные учебные CSV лежат в `examples/`.

## 4. Контракты компонентов

Контракты реализованы как Kotlin-типы в [domain/](../app/src/main/java/com/expenseanalyzer/app/domain/). Учебный репозиторий используется в Compose Preview и тестах. Рабочий репозиторий повторно проверяет предпросмотр и сохраняет всю партию в транзакции. SummaryCalculator учитывает все доступные счета. AnalyticsCalculator выбирает счета с полным покрытием обоих периодов. AnalyticsViewModel хранит временные исключения отдельно от базы данных.

`Operation` в домене содержит признак подтверждённого перевода, полученный репозиторием. `ImportContext` содержит счёт, формат и заявленные даты. `ParseResult` содержит строки и ошибки, `ImportPreview` — статусы, отпечатки, конфликты файлов и решения. `CommitResult` возвращает успех с количеством строк, обновлённый предпросмотр при конфликте или ошибку. Парсер не пишет в базу.

`DateRange` включителен. Сценарий аналитики получает дату из внедряемого `Clock`, строит два интервала и определяет счета с полным покрытием обоих (BR-05). В чистую функцию сравнения передаёт операции только этих счетов. Список исключений хранит стабильные ID операций и доступен отдельно от категорий с ненулевой дельтой.

Реальные форматы в S2 подключаются через тот же `StatementParser`. Для СберБанка планируется адаптер одного проверенного шаблона текстового PDF. Адаптер распознаёт шаблон, извлекает строки и доступные метаданные счёта и периода, затем передаёт их общему импорту. Варианты PDF без читаемого текста или с неизвестным шаблоном возвращают ошибку формата. Подключать адаптер в пользовательском списке после проверки T33 и T39.

## 5. Поток импорта

```mermaid
sequenceDiagram
    actor U as Пользователь
    participant V as ImportViewModel
    participant P as ImportUseCase / Parser
    participant R as Repository / Room
    U->>V: Выбор файлов и счетов
    V->>P: prepare(files, contexts)
    P->>R: Отпечатки файлов, известные ключи и несвязанные операции
    R-->>P: Снимок данных
    P-->>V: Предпросмотр
    V-->>U: Статусы и кандидаты переводов
    U->>V: Решения и подтверждение
    V->>P: confirm(preview)
    P->>R: commitImport(preview)
    R->>R: Повторная проверка файлов, строк и связей в транзакции
    R-->>P: Результат или обновлённый предпросмотр
    P-->>V: Результат импорта
    V-->>U: Итог импорта
```

## 6. Состояния экранов

- SummaryUiState: Loading, Empty, Content (месяц, сумма, категории, покрытие, предупреждения), Error.
- ImportUiState: Selecting, Parsing, Preview, Saving, Success, Error. Preview содержит и конфликты назначения файла. Повторное нажатие «Сохранить» во время Saving блокируется. Решение по ранее импортированному переводу проходит через сценарий переводов и `saveTransferDecision` отдельно от сохранения партии.
- AnalyticsUiState: Loading, Unavailable, Content (интервалы, набор счетов, пробелы, итоги, дельты, исключённые операции), Error.

Поворот экрана сохраняет состояние ViewModel. После уничтожения процесса незавершённый импорт можно начать заново; подтверждённая транзакция хранится в Room. Исключения аналитики сбрасываются при новом запуске. Ошибки файлов и БД преобразуются в понятный текст; не передавать содержимое выписок в логи.

## 7. Конфиденциальность и надёжность

Использовать ContentResolver для чтения выбранного URI; не требовать разрешения на все файлы. Потоки закрывать после разбора, не хранить URI и сырые выписки без необходимости. Не запрашивать INTERNET для MVP; не подключать внешнюю телеметрию. База в приватном хранилище, настроить правила резервного копирования и исключить БД из облачного/устройственного переноса, где поддерживается; не заявлять прикладное шифрование, которого нет. Обезличенные тестовые файлы — единственные данные в репозитории. Внешний файл остаётся под контролем пользователя. Транзакции Room, уникальные индексы и повторная проверка обеспечивают целостность при сохранении.
