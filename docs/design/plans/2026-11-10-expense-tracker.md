# Учёт расходов «Топор» — Implementation Plan


**Goal:** Android-приложение для учёта расходов в один экран: сумма → на что → готово, без сервера, с подсказками, амортизацией, прогнозом и чеками через vision-LLM.

**Architecture:** Два Gradle-модуля. `:core` — чистый Kotlin/JVM: весь расчёт (`domain`) и клиент LLM (`llm`), покрыт юнит-тестами и не требует Android SDK. `:app` — Android: Room и настройки (`data`), экраны на Compose (`ui`); логики, кроме склейки, не содержит.

**Tech Stack:** Kotlin 2.0.21, JDK 17, Gradle 8.10.2, AGP 8.7.2, Compose BOM 2024.10.01 (Material 3), Room 2.6.1 + KSP 2.0.21-1.0.28, DataStore Preferences 1.1.1, OkHttp 4.12.0 (+ mockwebserver в тестах), kotlinx-serialization-json 1.7.3, kotlinx-coroutines 1.9.0, JUnit 4.13.2. GitHub Actions для сборки.

**Spec:** `docs/design/specs/2026-11-10-expense-tracker-design.md`

## Global Constraints

- `applicationId` и корневой пакет: `app.topor`; `:core` — `app.topor.core`.
- minSdk 26, compileSdk и targetSdk 35.
- Язык интерфейса — русский; все строки в `app/src/main/res/values/strings.xml`.
- Только тёмная тема. Цвета: фон `#0E0E0E`; поверхности `#1C1C1E`, `#2C2C2E`; текст `#F2F2F2`; вторичный текст `#8E8E93`; акцент `#FF9F0A`. Без теней и градиентов.
- Валюты ровно три: RUB, USD, THB. Курсы — два числа: 1 USD в RUB, 1 USD в THB.
- Категории ровно: еда вне дома, продукты, транспорт, жильё, связь, здоровье, развлечения, одежда, техника, прочее, без категории.
- Клавиатура только системная и только по тапу на поле: числовая для суммы, полная для текста. Автофокуса нет.
- Ошибка сети или LLM никогда не блокирует сохранение траты.
- Приложение не запрашивает разрешений, кроме `INTERNET`.
- На машине разработки нет JDK, Gradle и Android SDK: единственная проверка — GitHub Actions (`gradle :core:test :app:assembleDebug`) и ручная проверка APK на телефоне. Шаг «запустить тесты» означает: закоммитить, запушить, дождаться зелёного прогона. Если JDK и Gradle появятся локально — `gradle :core:test`.
- Каждая задача заканчивается коммитом; сообщение в стиле `feat: …` / `test: …`.

## Review Focus

Что спека подразумевает, но прямо не описывает, и что вероятнее всего сломается у пользователя:

1. **Ввод суммы**: `12,50` (запятая с русской клавиатуры), `012`, пустая строка, `0`, `.` — запятая равна точке, ноль и мусор не дают перейти дальше. → тест в Task 2.
2. **Курсы ещё не заданы** (первый запуск) или равны нулю: пересчёт не делит на ноль; ввод траты в не-USD валюте без курсов ведёт в настройки курсов. → тест в Task 2, поведение в Task 9.
3. **Ответ LLM не чистый JSON**: обёрнут в ```` ```json ````, с текстом до и после, категория не из списка, срок службы строкой или отрицательный. → тесты в Task 6.
4. **Прогноз без темпа**: трат за окно нет, остаток уже отрицательный, срок службы 0 месяцев — никаких `Infinity`/`NaN`/падений. → тесты в Task 4.
5. **Импорт повреждённого или чужого файла**: обрезанный JSON, другая версия формата — база остаётся нетронутой. → тест в Task 7, порядок действий в Task 11.

## File Structure

```
settings.gradle.kts, build.gradle.kts, gradle/libs.versions.toml, .gitignore
.github/workflows/build.yml          # тесты + debug APK на push; release APK на тег v*
.github/workflows/keystore.yml       # разовая ручная генерация ключа подписи
core/build.gradle.kts
core/src/main/kotlin/app/topor/core/
  domain/Money.kt        # Currency, Rates, convert, parseAmount
  domain/Category.kt     # enum + русские названия
  domain/Normalize.kt    # normalize, levenshtein
  domain/Dictionary.kt   # DictEntry, Dictionary.resolve, SEED
  domain/Ledger.kt       # Expense, SubItem, TopUp, dailyShare, dailySeries, byCategory, balance, forecast
  domain/Suggest.kt      # suggestForAmount, recent, frequent
  domain/Receipt.kt      # Receipt, totalMismatch
  domain/Backup.kt       # Backup, encodeBackup, decodeBackup
  llm/LlmParse.kt        # extractJson, parseClassification, parseReceipt
  llm/LlmClient.kt       # LlmConfig, LlmResult, LlmClient
core/src/test/kotlin/app/topor/core/...   # по файлу тестов на каждый файл выше
app/build.gradle.kts, app/src/main/AndroidManifest.xml
app/src/main/kotlin/app/topor/
  App.kt, MainActivity.kt
  data/Db.kt             # Room: сущности, DAO, конвертеры
  data/Settings.kt       # DataStore + шифрование ключа API через Android Keystore
  data/Repository.kt     # единственная точка доступа UI к данным
  data/Resolver.kt       # фоновый разбор «не разобранных» трат и очереди чеков
  ui/Theme.kt, ui/Nav.kt
  ui/AmountScreen.kt, ui/WhatScreen.kt, ui/EntryViewModel.kt
  ui/RepeatSheet.kt
  ui/HistoryScreen.kt, ui/EditExpenseScreen.kt
  ui/ChartScreen.kt
  ui/SettingsScreen.kt
  ui/ReceiptScreen.kt, ui/ReceiptViewModel.kt
```

---

### Task 1: Скелет проекта и CI

**Files:** Create: все Gradle-файлы, `.gitignore`, `.github/workflows/build.yml`, `core/build.gradle.kts`, `app/build.gradle.kts`, `AndroidManifest.xml`, `App.kt`, `MainActivity.kt`, `ui/Theme.kt`, `core/src/test/kotlin/app/topor/core/SmokeTest.kt`.

**Interfaces:**
- Produces: модули `:core` (плагины `kotlin("jvm")`, `kotlin("plugin.serialization")`) и `:app` (зависит от `:core`); `@Composable fun ToporTheme(content: @Composable () -> Unit)`; объект `ToporColors` с полями `bg, surface, surfaceHigh, text, textDim, accent` (значения из Global Constraints).

- [ ] **Step 1:** Написать Gradle-конфигурацию с версиями из Tech Stack в `gradle/libs.versions.toml`. Gradle wrapper в репозиторий не кладём.
- [ ] **Step 2:** `SmokeTest` с `assertEquals(4, 2 + 2)` — чтобы `:core:test` был непустым.
- [ ] **Step 3:** `MainActivity` показывает `ToporTheme { }` с фоном `bg` и текстом «Топор». `android:windowSoftInputMode="adjustResize"`, только портретная ориентация.
- [ ] **Step 4:** `build.yml`: триггеры `push` и `pull_request`; шаги `actions/checkout@v4`, `actions/setup-java@v4` (temurin 17), `gradle/actions/setup-gradle@v4` с `gradle-version: 8.10.2`, `gradle :core:test :app:assembleDebug`, `actions/upload-artifact@v4` для `app/build/outputs/apk/debug/*.apk`.
- [ ] **Step 5:** Коммит, push. Ожидается: прогон зелёный, в артефактах `app-debug.apk`, он ставится на телефон и показывает чёрный экран с надписью.

### Task 2: Деньги и категории

**Files:** Create `domain/Money.kt`, `domain/Category.kt`; Test `domain/MoneyTest.kt`.

**Interfaces — Produces:**
```kotlin
enum class Currency(val sign: String) { RUB("₽"), USD("$"), THB("฿") }
data class Rates(val usdRub: Double, val usdThb: Double) { val valid: Boolean } // оба > 0 и конечны
fun convert(amount: Double, from: Currency, to: Currency, rates: Rates?): Double?
fun parseAmount(text: String): Double?
enum class Category(val title: String) { FOOD_OUT, GROCERIES, TRANSPORT, HOUSING, TELECOM, HEALTH, FUN, CLOTHES, TECH, OTHER, NONE }
fun categoryOf(name: String?): Category   // по имени enum или русскому названию, иначе NONE
```

- [ ] **Step 1: Тесты**
```kotlin
val r = Rates(usdRub = 100.0, usdThb = 35.0)
assertEquals(35.0, convert(1.0, USD, THB, r)!!, 1e-9)
assertEquals(2.857142857, convert(100.0, THB, USD, r)!!, 1e-6)
assertEquals(1000.0, convert(350.0, THB, RUB, r)!!, 1e-9)
assertEquals(15.0, convert(15.0, THB, THB, null)!!, 1e-9)        // та же валюта — курсы не нужны
assertNull(convert(15.0, THB, RUB, null))
assertNull(convert(15.0, THB, RUB, Rates(0.0, 35.0)))
assertEquals(12.5, parseAmount("12,50")!!, 1e-9)
assertEquals(12.0, parseAmount("012")!!, 1e-9)
assertEquals(1500.0, parseAmount("1 500")!!, 1e-9)
for (bad in listOf("", "0", ".", ",", "-5", "1.2.3", "abc", "1e400")) assertNull(parseAmount(bad))
assertEquals(Category.TRANSPORT, categoryOf("транспорт")); assertEquals(Category.TRANSPORT, categoryOf("TRANSPORT"))
assertEquals(Category.NONE, categoryOf("крипта")); assertEquals(Category.NONE, categoryOf(null))
```
- [ ] **Step 2:** Реализовать. `convert` идёт через USD. `parseAmount`: убрать пробелы, запятую заменить точкой, результат должен быть конечным, `> 0` и `< 1e12`.
- [ ] **Step 3:** Запустить тесты — зелёные. Коммит.

### Task 3: Нормализация и словарь

**Files:** Create `domain/Normalize.kt`, `domain/Dictionary.kt`; Test `domain/DictionaryTest.kt`.

**Interfaces — Produces:**
```kotlin
fun normalize(text: String): String
fun levenshtein(a: String, b: String): Int
@Serializable data class DictEntry(val key: String, val item: String, val category: Category, val lifeMonths: Int? = null)
class Dictionary(entries: List<DictEntry>) {
    fun resolve(text: String): DictEntry?
    val items: List<String>                  // уникальные имена вещей
}
val SEED: List<DictEntry>
```

- [ ] **Step 1: Тесты**
```kotlin
assertEquals("туктук", normalize("Тук-Тук")); assertEquals("туктук", normalize(" тук тук! "))
assertEquals("еж", normalize("Ёж"))
val d = Dictionary(SEED)
for (s in listOf("тук-тук", "туктук", "сонгтео", "Сонгтео")) {
    assertEquals("туктук", d.resolve(s)!!.item); assertEquals(Category.TRANSPORT, d.resolve(s)!!.category)
}
assertEquals("туктук", d.resolve("сонгтэо")!!.item)        // опечатка, расстояние 1 при длине 7
assertNull(d.resolve("чат"))                                // «чай» в SEED есть, но ключ короче 4 букв
assertNull(d.resolve("абракадабра")); assertNull(d.resolve(""))
val amb = Dictionary(listOf(DictEntry("кофта", "кофта", Category.CLOTHES), DictEntry("кофча", "кофе", Category.FOOD_OUT)))
assertNull(amb.resolve("кофна"))                            // две разные вещи на расстоянии 1
```
- [ ] **Step 2:** Реализовать. `normalize`: lowercase, ё→е, оставить только буквы и цифры. `resolve`: точный ключ; иначе минимальное расстояние с порогом по длине ключа запроса (<4 — нет, 4–5 — ≤1, ≥6 — ≤2); разные `item` на минимальном расстоянии → `null`.
- [ ] **Step 3:** `SEED` — около 60 записей бытовых трат в Таиланде и России, обязательно: туктук/тук-тук/сонгтео → «туктук»; такси/грэб/болт → «такси»; байк/аренда байка → «байк»; бензин; кофе; чай; обед; ужин; завтрак; 7-eleven/севен/711 → «севен» (продукты); продукты/магазин/макро/лотус/биг си; аренда/квартира/кондо → «аренда» (жильё); свет/электричество; вода; интернет; симка/связь; аптека; врач; массаж; кино; пиво; стирка; стрижка; ноутбук (техника, 60 мес.); телефон (техника, 36 мес.).
- [ ] **Step 4:** Тесты зелёные. Коммит.

### Task 4: Журнал, амортизация, остаток, прогноз

**Files:** Create `domain/Ledger.kt`; Test `domain/LedgerTest.kt`.

**Interfaces — Produces:**
```kotlin
@Serializable data class SubItem(val name: String, val qty: Double, val price: Double)   // price — сумма строки
@Serializable data class Expense(val id: Long = 0, val date: LocalDate, val amount: Double, val currency: Currency,
    val rates: Rates?, val title: String, val item: String, val category: Category,
    val lifeMonths: Int? = null, val resolved: Boolean = true, val subItems: List<SubItem> = emptyList())
@Serializable data class TopUp(val id: Long = 0, val date: LocalDate, val amount: Double, val currency: Currency, val rates: Rates?)
fun Expense.amountIn(c: Currency): Double                 // по снимку курса; если пересчёт невозможен — 0.0
fun lifeDays(lifeMonths: Int?): Int                        // null или ≤0 → 1; иначе round(months * 30.44)
fun dailyShare(e: Expense, day: LocalDate, c: Currency): Double
fun dailySeries(expenses: List<Expense>, from: LocalDate, to: LocalDate, c: Currency): List<Pair<LocalDate, Double>>
fun byCategory(expenses: List<Expense>, from: LocalDate, to: LocalDate, c: Currency): Map<Category, Double>
fun balance(topUps: List<TopUp>, expenses: List<Expense>, c: Currency): Double?
sealed interface Forecast { object NoBudget : Forecast; object NotEnoughData : Forecast
    data class Lasts(val days: Int, val until: LocalDate, val balance: Double, val perDay: Double) : Forecast }
fun forecast(topUps: List<TopUp>, expenses: List<Expense>, today: LocalDate, c: Currency): Forecast
```
`LocalDate` — `java.time`, сериализатор-строка ISO в этом же файле.

- [ ] **Step 1: Тесты** (курсы `Rates(100.0, 35.0)`, `d(n)` = 2026-01-01 + n дней)
```kotlin
val laptop = Expense(date = d(0), amount = 1826.0, currency = USD, rates = r, title = "ноутбук", item = "ноутбук", category = TECH, lifeMonths = 60)
assertEquals(1826, lifeDays(60)); assertEquals(1, lifeDays(null)); assertEquals(1, lifeDays(0)); assertEquals(1, lifeDays(-3))
assertEquals(1.0, dailyShare(laptop, d(0), USD), 1e-6); assertEquals(1.0, dailyShare(laptop, d(1825), USD), 1e-6)
assertEquals(0.0, dailyShare(laptop, d(1826), USD), 1e-9); assertEquals(0.0, dailyShare(laptop, d(-1), USD), 1e-9)
val ride = Expense(date = d(3), amount = 15.0, currency = THB, rates = r, title = "сонгтео", item = "туктук", category = TRANSPORT)
assertEquals(15.0, dailyShare(ride, d(3), THB), 1e-9); assertEquals(0.0, dailyShare(ride, d(4), THB), 1e-9)
// снимок курса: смена текущего курса не влияет
assertEquals(15.0 / 35.0 * 100.0, ride.amountIn(RUB), 1e-9)
// серия включает дни без трат нулями
assertEquals(7, dailySeries(listOf(ride), d(0), d(6), THB).size)
// остаток: полная цена сразу; траты до первого пополнения не считаются
val top = TopUp(date = d(0), amount = 3000.0, currency = USD, rates = r)
assertEquals(3000.0 - 1826.0 - 15.0 / 35.0, balance(listOf(top), listOf(laptop, ride), USD)!!, 1e-6)
assertEquals(3000.0, balance(listOf(top), listOf(ride.copy(date = d(-5))), USD)!!, 1e-9)
assertNull(balance(emptyList(), listOf(ride), USD))
// прогноз
assertEquals(Forecast.NoBudget, forecast(emptyList(), listOf(ride), d(10), THB))
assertEquals(Forecast.NotEnoughData, forecast(listOf(top), listOf(ride), d(5), THB))        // 3 дня данных
assertEquals(Forecast.NotEnoughData, forecast(listOf(top), emptyList(), d(40), THB))        // темп 0
val daily = (0..9).map { ride.copy(date = d(it), amount = 350.0) }                            // 10 USD в день
val f = forecast(listOf(top), daily, d(9), USD) as Forecast.Lasts
assertEquals(10.0, f.perDay, 1e-6); assertEquals(2900.0, f.balance, 1e-6); assertEquals(290, f.days); assertEquals(d(9 + 290), f.until)
val broke = forecast(listOf(top.copy(amount = 50.0)), daily, d(9), USD) as Forecast.Lasts
assertEquals(0, broke.days); assertEquals(d(9), broke.until)
```
- [ ] **Step 2:** Реализовать. Окно темпа: `min(30, дней от первой траты до today включительно)`; меньше 7 дней или темп ≤ 0 → `NotEnoughData`. `days = floor(balance / perDay)`, не меньше 0.
- [ ] **Step 3:** Тесты зелёные. Коммит.

### Task 5: Подсказки и чек

**Files:** Create `domain/Suggest.kt`, `domain/Receipt.kt`; Test `domain/SuggestTest.kt`.

**Interfaces — Produces:**
```kotlin
fun suggestForAmount(expenses: List<Expense>, amount: Double, currency: Currency): String?
fun recent(expenses: List<Expense>, limit: Int = 20): List<Expense>
fun frequent(expenses: List<Expense>, limit: Int = 20): List<Expense>
@Serializable data class Receipt(val store: String, val category: Category, val date: LocalDate?, val currency: Currency?, val total: Double, val items: List<SubItem>)
fun Receipt.totalMismatch(): Boolean
```

- [ ] **Step 1: Тесты**
```kotlin
// два «сонгтео» за 15 THB и один «вода» за 15 THB → "сонгтео"; один раз — null; 15 RUB — null
// равенство частот → title более свежей траты
// recent: уникальность по (item, amount, currency), свежие первыми, трата из чека (subItems непусты) не попадает
// frequent: по убыванию количества, при равенстве — свежие первыми
assertFalse(Receipt("7-Eleven", GROCERIES, null, THB, 100.0, listOf(SubItem("a", 1.0, 60.0), SubItem("b", 2.0, 40.5))).totalMismatch()) // 0.5%
assertTrue(Receipt("7-Eleven", GROCERIES, null, THB, 100.0, listOf(SubItem("a", 1.0, 60.0))).totalMismatch())
assertFalse(Receipt("x", NONE, null, null, 100.0, emptyList()).totalMismatch())   // без позиций сверять нечего
```
Первые четыре строки записать как отдельные тесты с конкретными списками трат.
- [ ] **Step 2:** Реализовать. Подсказка возвращает `title` самой частой вещи (`item`) при количестве ≥ 2. Расхождение: `|Σ price − total| > 0.01 × total`.
- [ ] **Step 3:** Тесты зелёные. Коммит.

### Task 6: Клиент LLM

**Files:** Create `llm/LlmParse.kt`, `llm/LlmClient.kt`; Test `llm/LlmParseTest.kt`, `llm/LlmClientTest.kt`.

**Interfaces — Produces:**
```kotlin
data class LlmConfig(val baseUrl: String, val apiKey: String, val model: String)   // baseUrl вида https://host/v1
data class Classification(val item: String, val category: Category, val lifeMonths: Int?)
sealed interface LlmResult<out T> { data class Ok<T>(val value: T) : LlmResult<T>; data class Fail(val reason: String) : LlmResult<Nothing> }
fun extractJson(content: String): String?
fun parseClassification(content: String): Classification?
fun parseReceipt(content: String): Receipt?
class LlmClient(config: LlmConfig, http: OkHttpClient = defaultHttp()) {      // блокирующие вызовы, звать с Dispatchers.IO
    fun classify(text: String, knownItems: List<String>): LlmResult<Classification>
    fun readReceipt(jpeg: ByteArray): LlmResult<Receipt>
}
```

- [ ] **Step 1: Тесты разбора**
```kotlin
assertEquals(Classification("сапборд", Category.FUN, 48), parseClassification("""{"item":"Сапборд","category":"развлечения","life_months":48}"""))
assertEquals(48, parseClassification("Вот ответ:\n```json\n{\"item\":\"сапборд\",\"category\":\"FUN\",\"life_months\":\"48\"}\n```\nГотово")!!.lifeMonths)
assertNull(parseClassification("""{"item":"кофе","category":"еда вне дома","life_months":null}""")!!.lifeMonths)
assertNull(parseClassification("""{"item":"кофе","category":"еда вне дома","life_months":-2}""")!!.lifeMonths)
assertEquals(Category.NONE, parseClassification("""{"item":"x","category":"крипта"}""")!!.category)
assertNull(parseClassification("не знаю")); assertNull(parseClassification("""{"category":"еда"}""")); assertNull(parseClassification("""{"item":""}"""))
val rc = parseReceipt("""{"store":"Big C","category":"продукты","date":"2026-11-09","currency":"THB","total":187.5,
  "items":[{"name":"свёкла","qty":1,"price":40},{"name":"ручка шариковая","qty":"1","price":"12.50"}]}""")!!
assertEquals(2, rc.items.size); assertEquals(12.5, rc.items[1].price, 1e-9); assertEquals(Currency.THB, rc.currency)
assertNull(parseReceipt("""{"store":"x","total":0,"items":[]}""")); assertNull(parseReceipt("""{"store":"x","total":"abc"}"""))
assertNull(parseReceipt("""{"store":"x","total":10,"date":"вчера","items":[]}""")!!.date)   // плохая дата — null, чек валиден
```
- [ ] **Step 2: Тесты клиента** на `MockWebServer`: запрос идёт `POST {baseUrl}/chat/completions` с заголовком `Authorization: Bearer <key>`, телом с `model` и `temperature: 0`; `readReceipt` кладёт картинку как `image_url` с `data:image/jpeg;base64,…`; ответ 200 с `choices[0].message.content` → `Ok`; ответ 401, 500, обрыв соединения, пустые `choices`, неразбираемый `content` → `Fail` без исключений; `baseUrl` с завершающим `/` и без него дают один и тот же путь.
- [ ] **Step 3:** Реализовать. `item` нормализуется в нижний регистр с обрезкой пробелов (не `normalize`). Таймауты: connect 15 с, read 60 с. Промпт `classify` — на русском, перечисляет названия категорий и `knownItems`, требует: «если это синоним одной из известных вещей — верни её имя; life_months только для вещей, которыми пользуются дольше полугода, оценивай реальный срок использования, а не гарантию; ответ — только JSON». Промпт `readReceipt` требует JSON формы из Step 1 и названия позиций на языке чека.
- [ ] **Step 4:** Тесты зелёные. Коммит.

### Task 7: Резервная копия

**Files:** Create `domain/Backup.kt`; Test `domain/BackupTest.kt`.

**Interfaces — Produces:**
```kotlin
@Serializable data class Backup(val version: Int = 1, val expenses: List<Expense>, val topUps: List<TopUp>,
    val dictionary: List<DictEntry>, val rates: Rates?, val ratesDate: LocalDate?)
fun encodeBackup(b: Backup): String
fun decodeBackup(json: String): Backup?
```

- [ ] **Step 1: Тесты:** круговой прогон `decodeBackup(encodeBackup(b)) == b` для копии с тратой с подтратами, пополнением и записью словаря; `decodeBackup` возвращает `null` для обрезанной на середине строки, для `"{}"`, для `""` и для копии с `version = 2`; неизвестные поля игнорируются.
- [ ] **Step 2:** Реализовать, тесты зелёные, коммит.

### Task 8: Хранение

**Files:** Create `data/Db.kt`, `data/Settings.kt`, `data/Repository.kt`; Modify `App.kt`.

**Interfaces:**
- Consumes: типы из Task 2–7.
- Produces:
```kotlin
class Settings(context: Context) {
    val currency: Flow<Currency>            // по умолчанию THB
    val rates: Flow<Rates?>; val ratesDate: Flow<LocalDate?>; val bannerDismissed: Flow<LocalDate?>
    val llm: Flow<LlmConfig?>               // null, пока не заполнены все три поля
    suspend fun setCurrency(c: Currency); suspend fun setRates(r: Rates, on: LocalDate)
    suspend fun dismissBanner(on: LocalDate); suspend fun setLlm(c: LlmConfig?)
}
data class PendingReceipt(val id: Long, val path: String, val failed: Boolean)
class Repository(context: Context) {
    val settings: Settings
    val expenses: Flow<List<Expense>>; val topUps: Flow<List<TopUp>>; val dictionary: Flow<Dictionary>
    val pendingReceipts: Flow<List<PendingReceipt>>
    suspend fun addExpense(e: Expense): Long; suspend fun updateExpense(e: Expense); suspend fun deleteExpense(id: Long)
    suspend fun addTopUp(t: TopUp); suspend fun learn(entry: DictEntry)
    suspend fun enqueueReceipt(jpeg: ByteArray): Long; suspend fun markReceiptFailed(id: Long); suspend fun removeReceipt(id: Long)
    suspend fun snapshot(): Backup; suspend fun restore(b: Backup)
}
val Context.repo: Repository   // один экземпляр в App
```

- [ ] **Step 1:** Room: таблицы `expense` (подтраты — JSON-строкой в колонке, отдельная таблица не нужна), `alias` (первичный ключ `key`), `topup`, `pending_receipt`. `exportSchema = false`.
- [ ] **Step 2:** `dictionary` = `SEED` + строки `alias`, записи пользователя перекрывают `SEED` по ключу. `learn` делает upsert.
- [ ] **Step 3:** Ключ API шифруется AES-GCM ключом из Android Keystore (алиас `topor_llm`), в DataStore лежит base64 от IV+шифртекста. `android:allowBackup="false"` в манифесте.
- [ ] **Step 4:** `restore` выполняется одной транзакцией Room: очистка всех таблиц и вставка; фото чеков хранятся в `filesDir/receipts/`, `removeReceipt` удаляет файл.
- [ ] **Step 5:** Сборка в CI зелёная. Коммит.

### Task 9: Ввод траты (экраны «Сумма» и «На что»)

**Files:** Create `ui/Nav.kt`, `ui/AmountScreen.kt`, `ui/WhatScreen.kt`, `ui/EntryViewModel.kt`; Modify `MainActivity.kt`, `strings.xml`.

**Interfaces:**
- Consumes: `Repository`, `parseAmount`, `suggestForAmount`, `Dictionary.resolve`, `LlmClient.classify`.
- Produces: маршруты `amount`, `what`, `history`, `edit/{id}`, `chart`, `settings`, `receipt/{id}`; `EntryViewModel` с `amountText`, `currency`, `suggestion: String?`, `guess: DictEntry?`, `fun next()`, `fun save()`, `fun undoLast()`.

- [ ] **Step 1: «Сумма».** Вёрстка по эскизу: «⋯» сверху справа (выпадающее меню: История, График, Настройки); поле суммы на `surface` с крупным числом (56sp) и кнопкой валюты справа, тап по ней переключает ₽ → $ → ฿ и сохраняет выбор; внизу три круглые кнопки 72dp — повтор и камера на `surfaceHigh`, «далее» на `accent`. Поле: `KeyboardType.Decimal`, без автофокуса, «далее» на клавиатуре равна кнопке «далее». «Далее» неактивна, пока `parseAmount` даёт `null`.
- [ ] **Step 2: Курсы.** Если валюта не USD и курсы не заданы — «далее» открывает настройки курсов с пояснением «Сначала задайте курс». Плашка «Курс от ДД.ММ — обновить?» показывается, когда `ratesDate` старше 7 дней и `bannerDismissed` старше 7 дней; тап ведёт в настройки, смахивание вызывает `dismissBanner(today)`.
- [ ] **Step 3: «На что».** Сверху мелко сумма и валюта; текстовое поле, `placeholder` = `suggestion` цветом `textDim`; под полем строка «категория · срок» по `guess`, обе части открывают выбор (список категорий; срок: нет, 6 мес., 1, 2, 3, 5, 7, 10 лет). `guess` считается по вводу с задержкой 300 мс: словарь; если пусто и есть `llm` — `classify` в фоне, пока идёт запрос — «…» на месте категории.
- [ ] **Step 4: Сохранение.** Заголовок = ввод, а при пустом вводе — `suggestion`; оба пусты — «далее» неактивна. Трата пишется с текущими курсами как снимком и `date = today`. Если `guess` есть — `resolved = true`, и при отсутствии ключа в словаре вызывается `learn`. Если нет — `item = normalize(title)`, `category = NONE`, `resolved = false`. Сохранение не ждёт незавершённый запрос LLM. После сохранения — возврат на «Сумму» с пустым полем и плашкой «Добавлено · Отменить» (`undoLast` удаляет трату).
- [ ] **Step 5:** Ручная проверка на телефоне: ввести 15 ฿ «сонгтео» дважды; на третий раз при 15 ฿ серым стоит «сонгтео» и сохраняется одним тапом; «12,50» принимается; при пустом поле «далее» не нажимается; валюта сохраняется после перезапуска. Коммит.

### Task 10: Повтор, история, правка

**Files:** Create `ui/RepeatSheet.kt`, `ui/HistoryScreen.kt`, `ui/EditExpenseScreen.kt`; Modify `ui/AmountScreen.kt`.

**Interfaces — Consumes:** `recent`, `frequent`, `Repository`.

- [ ] **Step 1: Повтор.** Нижний лист с вкладками «Последние | Частые»; строка: название, категория, сумма со знаком валюты. Тап: `addExpense(копия с id = 0, date = today, rates = текущие)`, лист закрывается, плашка «Добавлено · Отменить». Пустое состояние: «Пока нечего повторять».
- [ ] **Step 2: История.** Список, сгруппированный по дням, с дневной суммой в выбранной валюте; у несобранных трат метка «не разобрано», у долговечных — «N лет». Трата из чека раскрывается в подтраты. Тап открывает правку; долгий тап — меню «Повторить / Удалить» (удаление с подтверждением).
- [ ] **Step 3: Правка.** Поля: сумма, валюта, название, категория, срок службы, дата. Снимок курса при правке не меняется. Смена категории или срока вызывает `learn` для ключа названия.
- [ ] **Step 4:** Ручная проверка: повтор создаёт трату сегодняшним днём; правка суммы видна в истории; удаление убирает трату. Коммит.

### Task 11: Настройки

**Files:** Create `ui/SettingsScreen.kt`.

**Interfaces — Consumes:** `Settings`, `Repository.snapshot/restore/addTopUp`, `encodeBackup`, `decodeBackup`, `balance`.

- [ ] **Step 1: Курсы.** Два поля «1 $ = … ₽» и «1 $ = … ฿», дата последнего обновления, «Сохранить» вызывает `setRates(…, today)`; значения проходят через `parseAmount`.
- [ ] **Step 2: Запас.** Текущий остаток в выбранной валюте (или «Запас не задан»), кнопка «Пополнить» (сумма + валюта) → `addTopUp` с текущими курсами.
- [ ] **Step 3: LLM.** Поля «Адрес API», «Ключ» (скрытый ввод), «Модель»; кнопка «Проверить» вызывает `classify("кофе", emptyList())` и показывает «Работает» или причину ошибки.
- [ ] **Step 4: Копия.** «Экспорт» — системный диалог создания файла `topor-ГГГГ-ММ-ДД.json`. «Импорт» — системный выбор файла → `decodeBackup`; при `null` — «Файл повреждён или не от этого приложения», база не трогается; иначе подтверждение «Заменить все данные? Трат в файле: N» → `restore`.
- [ ] **Step 5:** Ручная проверка: экспорт, удаление траты, импорт возвращает её; импорт произвольного файла ничего не ломает. Коммит.

### Task 12: График и прогноз

**Files:** Create `ui/ChartScreen.kt`.

**Interfaces — Consumes:** `dailySeries`, `byCategory`, `forecast`.

- [ ] **Step 1:** Переключатель периода 7 / 30 / 90 дней. Столбчатый график на `Canvas`: столбцы `surfaceHigh`, сегодняшний — `accent`, подписи дат только по краям, сверху максимум и среднее за период.
- [ ] **Step 2:** Блок прогноза над графиком: `Lasts` → «Хватит на N дней, до ДД.ММ.ГГГГ» крупно и «остаток X · в день Y» мелко; `NotEnoughData` → «Мало данных для прогноза»; `NoBudget` → «Задайте запас в настройках» со ссылкой.
- [ ] **Step 3:** Разбивка по категориям за период: строки «категория — сумма — доля», горизонтальная полоса доли цветом `surfaceHigh`, по убыванию.
- [ ] **Step 4:** Ручная проверка: трата с сроком службы даёт ровные маленькие столбцы, а не один пик; прогноз меняется после пополнения. Коммит.

### Task 13: Чеки и фоновый разбор

**Files:** Create `ui/ReceiptScreen.kt`, `ui/ReceiptViewModel.kt`, `data/Resolver.kt`; Modify `ui/AmountScreen.kt`, `App.kt`, манифест (FileProvider для снимка).

**Interfaces:**
- Consumes: `LlmClient.readReceipt`, `LlmClient.classify`, `Receipt.totalMismatch`, `Repository`.
- Produces: `class Resolver(repo: Repository) { suspend fun run() }` — вызывается при старте приложения и при возврате на «Сумму».

- [ ] **Step 1:** Кнопка камеры: выбор «Снять» (`ActivityResultContracts.TakePicture`) или «Из галереи» (`PickVisualMedia`). Картинка уменьшается до 1600 px по длинной стороне, JPEG качество 85, `enqueueReceipt`, переход на `receipt/{id}`.
- [ ] **Step 2: Экран чека.** Состояния: «Распознаю…»; форма проверки (магазин, категория, дата, валюта, итог, список позиций с правкой и удалением; при `totalMismatch` — предупреждение «Сумма позиций не сходится с итогом» цветом `accent`); ошибка — «Не удалось распознать» с кнопками «Повторить» и «Позже». «Сохранить» создаёт одну трату (`title = item = магазин`, подтраты, дата из чека или сегодня, валюта из чека или выбранная) и вызывает `removeReceipt`.
- [ ] **Step 3:** Нет сети или настроек LLM → сразу «Чек сохранён, распознаю, когда появится сеть», возврат на «Сумму».
- [ ] **Step 4: Resolver.** При наличии `llm`: для каждой траты с `resolved = false` — `classify`; при `Ok` обновить `item`, `category`, `resolved = true` и `learn`, срок службы к трате не применять (спека: показывается в истории как предложение «срок N лет? применить»). При `Fail` — оставить как есть и прекратить проход. Очередь чеков сам не распознаёт, а показывает на «Сумме» плашку «Чеков в очереди: N» с переходом на экран чека.
- [ ] **Step 5:** Ручная проверка: чек из магазина распознаётся в позиции; в авиарежиме чек встаёт в очередь и распознаётся после включения сети; трата, внесённая офлайн с незнакомым словом, получает категорию после запуска с сетью. Коммит.

### Task 14: Релизная сборка

**Files:** Create `.github/workflows/keystore.yml`, `README.md`; Modify `.github/workflows/build.yml`, `app/build.gradle.kts`.

- [ ] **Step 1:** `keystore.yml` (только `workflow_dispatch`): `keytool -genkeypair` с алиасом `topor`, срок 10000 дней, случайный пароль; печатает в сводку прогона base64 хранилища и пароль с инструкцией сохранить их в секреты `KEYSTORE_BASE64` и `KEYSTORE_PASSWORD`.
- [ ] **Step 2:** `signingConfigs.release` читает путь и пароль из переменных окружения; при их отсутствии release не подписывается, debug-сборка не затронута.
- [ ] **Step 3:** В `build.yml` задача для тегов `v*`: восстановить хранилище из секрета, `gradle :core:test :app:assembleRelease`, `versionName` из тега, `versionCode` из `github.run_number`, приложить APK к релизу через `softprops/action-gh-release@v2`.
- [ ] **Step 4:** `README.md`: как поставить APK, как выпустить версию (`git tag v0.1.0 && git push --tags`), как настроить LLM, предупреждение, что потеря ключа подписи означает переустановку с экспортом и импортом данных.
- [ ] **Step 5:** Тег `v0.1.0` даёт релиз с APK; APK следующего тега ставится поверх без потери данных. Коммит.
