# Разбор расходов

Android-приложение сравнивает расходы по банковским счетам за два месяца. «Сводка» и «Аналитика» получают данные из Room. При первом запуске база пуста. В Compose Preview доступны учебные операции за октябрь и ноябрь 2026 года.

Форма импорта позволяет выбрать CSV, банк, счёт и период, проверяет поля и доступность файлов. Для загрузки данных через интерфейс осталось подключить разбор строк, предпросмотр и подтверждение партии.

## Как запустить

1. Открыть корневую папку проекта в Android Studio с поддержкой Android Gradle Plugin 9.4.
2. Установить Android SDK Platform 37 через SDK Manager и выбрать JDK 25 в настройках Gradle. Проект закрепляет JDK 25 для Gradle Daemon.
3. Дождаться Gradle Sync, выбрать конфигурацию `app` и запустить её на устройстве или эмуляторе с Android 8.0 (API 26) или новее.

В PowerShell из корня проекта:

```powershell
.\gradlew.bat :app:assembleDebug :app:lintDebug
```

На macOS и Linux используется `./gradlew`. Gradle Wrapper и версии зависимостей включены в репозиторий. Путь к SDK задаёт Android Studio в локальном `local.properties` либо переменная `ANDROID_HOME`. APK для ручной проверки появляется в `app/build/outputs/apk/debug/app-debug.apk`.

## Проверка и интеграция

Из корня проекта в PowerShell запустите модульные тесты и сборку тестового APK.

```powershell
.\gradlew.bat :app:testDebugUnitTest :app:assembleDebugAndroidTest
```

С подключённым Android-устройством запустите `.\gradlew.bat :app:connectedDebugAndroidTest`. Тесты Room используют отдельную временную базу. Сценарий `previewToRoomToAnalyticsAfterRestart` начинает с готового предпросмотра, проверяет сохранение и чтение после закрытия базы, затем сравнивает итоги. Разбор CSV проверяется отдельно.

### Подключение импорта

1. В `ImportFormViewModel` после проверки доступны `readyFiles`. Для каждой строки используйте идентификаторы файла и счёта из `ImportContext`. При новом импорте выдавайте файлу новый внутренний ID, сохраняя исходный SHA-256 и банковские ID операций.
2. Перед показом предпросмотра вызовите `findImportedFiles` и `findKnownOperations`. Для кандидатов переводов учитывайте `loadUnlinkedOperations` и `loadRejectedDecisions`. В решениях нужны внутренние ID сохранённых или новых операций.
3. После подтверждения передайте `ImportPreview` в `repository.commitImport`. Для подтверждённого пустого файла уберите разрешённый конфликт и добавьте ID в `confirmedEmptyFileIds`. У пропущенной спорной строки сохраните исходную операцию в `existingOperation`.
4. При `Saved` покажите счётчики и очистите форму. Сводка и аналитика обновятся через Flow. При `NeedsReview` покажите обновлённый предпросмотр и заново проверьте пары. При `Failed` оставьте форму открытой и покажите сообщение.

### Подключение детализации

В `ExpenseAnalyzerApp.kt` передайте в `AnalyticsScreen` блок `panelContent`. В `AnalyticsPanelActions.result` доступны операции обоих периодов и `excludedOperations`. Для исключения, возврата и сброса используйте `onExclude`, `onRestore` и `onResetExclusions`. Эти действия меняют только состояние сравнения. Если вклад категории обнулился, оставьте доступ к списку исключённых покупок.

## Контракты

| Контракт | За что отвечает |
|---|---|
| [Operation](app/src/main/java/com/expenseanalyzer/app/domain/model/Operation.kt) | Дата операции, сумма в копейках, счёт, исходная и нормализованная категории, связь с источником |
| [ExpenseRepository](app/src/main/java/com/expenseanalyzer/app/domain/repository/ExpenseRepository.kt) | Наблюдение за операциями и охватом выписок, поиск повторов, сохранение партии и решений по переводам |
| [StatementParser](app/src/main/java/com/expenseanalyzer/app/domain/importer/StatementParser.kt) и [ImportPreview](app/src/main/java/com/expenseanalyzer/app/domain/importer/ImportPreview.kt) | Результат разбора файла, предпросмотр партии, конфликты и результат сохранения |
| [DemoExpenseRepository](app/src/main/java/com/expenseanalyzer/app/data/repository/DemoExpenseRepository.kt) | Источник учебных данных для чтения. Применяется в предпросмотре интерфейса и тестах |

## Документация

- [Требования и границы проекта](ANALYSIS.md)
- [Все экраны и навигация](docs/SCREENS.md) и [пользовательские сценарии](docs/USE_CASES.md)
- [Архитектура](docs/ARCHITECTURE.md) и [модель данных](docs/DATA_MODEL.md)
- [Правила импорта и аналитики](docs/BUSINESS_RULES.md)
- [план тестирования и защиты](docs/TEST_PLAN.md)
- [Учебные CSV и проверка реальных форматов](examples/README.md)
