# Разбор расходов

Android-приложение сравнивает расходы по банковским счетам за два месяца. «Сводка» и «Аналитика» получают данные из Room. При первом запуске база пуста. В Compose Preview доступны учебные операции за октябрь и ноябрь 2026 года.

Импорт принимает два учебных CSV-формата. После выбора банка, счёта и периода экран проверяет строки, показывает повторы и возможные внутренние переводы. Подтверждённая партия целиком сохраняется в Room. Реальные форматы банков планируются для полной версии.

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

С подключённым Android-устройством запустите `.\gradlew.bat :app:connectedDebugAndroidTest`. Тесты Room используют отдельную временную базу. Они проверяют расчёты после перезапуска, сохранение подтверждённого перевода и повторный импорт после разбора CSV.

### Проверка импорта через приложение

1. Выберите оба файла из [examples/](examples/README.md). Назначьте каждому соответствующий банк и отдельный счёт. Укажите период с 01.10.2026 по 30.11.2026.
2. Откройте предпросмотр. На чистой базе появятся 14 новых операций и предложение связать перевод на 5 000 ₽. Подтвердите пару и сохраните партию.
3. Перейдите к сводке ноября. Расходы должны составить 12 600 ₽, а сравнение с октябрём должно показать +3 800 ₽.
4. Повторите импорт с теми же счетами и датами. Предпросмотр должен показать 14 известных операций и 0 новых. Кнопка «Проверить переводы» открывает предложения по уже сохранённым операциям.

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
