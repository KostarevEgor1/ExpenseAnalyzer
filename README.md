## Каркас

В Android-проекте есть три маршрута: **Сводка**, **Импорт** и **Аналитика**. Можно открыть каждый экран через нижнюю навигацию. Сводка и аналитика читают 14 синтетических операций за октябрь и ноябрь 2026 года из общего репозитория в памяти. Экран импорта показывает файлы, которые используются для разработки. Чтение CSV, сохранение в Room и итоговые расчёты входят в следующие задачи.

## Как запустить

1. Открыть корневую папку проекта в Android Studio с поддержкой Android Gradle Plugin 9.4.
2. Установить Android SDK Platform 37 через SDK Manager и выбрать встроенный JDK в настройках Gradle. Для сборки также подойдёт JDK 17 или новее.
3. Дождаться Gradle Sync, выбрать конфигурацию `app` и запустить её на устройстве или эмуляторе с Android 8.0 (API 26) или новее.

В PowerShell из корня проекта:

```powershell
.\gradlew.bat :app:assembleDebug :app:lintDebug
```

На macOS и Linux используется `./gradlew`. Gradle Wrapper и версии зависимостей включены в репозиторий. Путь к SDK задаёт Android Studio в локальном `local.properties` либо переменная `ANDROID_HOME`. APK для ручной проверки появляется в `app/build/outputs/apk/debug/app-debug.apk`.

## Где работать

Экранные пакеты находятся в [ui/](app/src/main/java/com/expenseanalyzer/app/ui/). Панели аналитики можно реализовывать в отдельных файлах в `ui/analytics/`. Каркас использует один экземпляр `DemoExpenseRepository`. Состояние экранов можно подключать к этому репозиторию до готовности Room и CSV-адаптеров.

| Контракт | За что отвечает |
|---|---|
| [Operation](app/src/main/java/com/expenseanalyzer/app/domain/model/Operation.kt) | Дата операции, сумма в копейках, счёт, исходная и нормализованная категории, связь с источником |
| [ExpenseRepository](app/src/main/java/com/expenseanalyzer/app/domain/repository/ExpenseRepository.kt) | Наблюдение за операциями и охватом выписок, поиск повторов, сохранение партии и решений по переводам |
| [StatementParser](app/src/main/java/com/expenseanalyzer/app/domain/importer/StatementParser.kt) и [ImportPreview](app/src/main/java/com/expenseanalyzer/app/domain/importer/ImportPreview.kt) | Результат разбора файла, предпросмотр партии, конфликты и результат сохранения |
| [DemoExpenseRepository](app/src/main/java/com/expenseanalyzer/app/data/repository/DemoExpenseRepository.kt) | Источник учебных данных для чтения. Сохранение партии подключается в реализации Room |

## Документация

- [Требования и границы проекта](ANALYSIS.md)
- [Все экраны и навигация](docs/SCREENS.md) и [пользовательские сценарии](docs/USE_CASES.md)
- [Архитектура](docs/ARCHITECTURE.md) и [модель данных](docs/DATA_MODEL.md)
- [Правила импорта и аналитики](docs/BUSINESS_RULES.md)
- [план тестирования и защиты](docs/TEST_PLAN.md)
- [Учебные CSV и проверка реальных форматов](examples/README.md)
