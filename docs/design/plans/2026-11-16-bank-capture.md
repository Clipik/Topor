# Траты из банков — план реализации


**Goal:** Пуши (и по желанию SMS) российских банков превращаются в траты во «Входящих»; подтверждение одним нажатием, «добавлять сами» для выбранных продавцов.

**Architecture:** Чистый разбор текстов и логика дублей — в `core` (`app.topor.core.bank`), без Android. В `app` — таблицы `inbox` и `auto_merchant`, единая точка входа `BankIntake` (её вызывают и `NotificationListenerService`, и SMS-приёмник), фоновая классификация продавцов через существующий `Resolver`, экран «Входящие» и раздел настроек.

**Tech Stack:** Kotlin, Compose, Room 2.8, DataStore, OkHttp/MockWebServer, Robolectric (sdk 35). Новых зависимостей нет.

**Spec:** `docs/design/specs/2026-11-16-bank-capture-and-import-design.md` — часть 1. Часть 2 (перенос) — отдельный план.

## Global Constraints

- minSdk 26, targetSdk 35; всё хранится только на телефоне.
- Валюты ₽, $, ฿ (`Currency.RUB/USD/THB`). Списание в другой валюте — карточка «не разобрано» с исходным текстом.
- Ничего не попадает в учёт без подтверждения, кроме продавцов из `auto_merchant`; переводы людям никогда не добавляются сами.
- Читаются только уведомления пакетов из списка банков; остальные не трогаются и не сохраняются.
- Тексты хранятся только до подтверждения/отклонения карточки.
- `LlmClient` не бросает исключений; LLM для пушей — только запасной путь для `Unknown`.
- SMS по умолчанию выключены (приёмник `android:enabled="false"`, включается переключателем).
- Отпечаток дубля: сумма (±0.005) + карта (если у обоих есть, иначе банк) + время в пределах ±3 минут.
- «Похоже, уже внесено»: в учёте есть трата той же даты, той же валюты и суммы (±0.005).
- Миграция БД 2 → 3 добавляет `inbox`, `auto_merchant` и `expense.source` (TEXT NOT NULL DEFAULT 'MANUAL'). Отклонение от спеки: таблицы переноса добавит план переноса миграцией 3 → 4.
- Тексты интерфейса — по-русски, в стиле существующих экранов (`ToporColors`, `PrimaryButton`, `SectionTitle`).
- Тесты: `gradle :core:test` и `gradle :app:testDebugUnitTest` (как в CI).

## Review Focus

1. Банк присылает одно и то же уведомление дважды (обновление уведомления, пуш + SMS) → одна карточка. Тест в Task 4 (`sameSpendTwiceMakesOneCard`).
2. Суммы с неразрывными пробелами (U+00A0, U+202F), запятой, «р»/«руб»/«RUB»/«₽» → верная сумма. Тест в Task 1 (`amountFormats`).
3. Поступление, возврат, отмена, код подтверждения с суммой → не трата. Тест в Task 1 (`notSpends`).
4. Нет сети / LLM падает на `Unknown` → карточка «не разобрано» всё равно сохраняется. Тест в Task 5 (`unknownWithFailingLlmKeepsUnparsedCard`).
5. Восстановление старой резервной копии без поля `source` → `MANUAL`. Тест в Task 3 (`oldBackupReadsAsManual`).

---

### Task 1: Разбор текстов банков

**Files:**
- Create: `core/src/main/kotlin/app/topor/core/bank/BankParse.kt`
- Create: `core/src/main/kotlin/app/topor/core/bank/Banks.kt`
- Test: `core/src/test/kotlin/app/topor/core/bank/BankParseTest.kt`

**Interfaces:**
- Produces:
  ```kotlin
  enum class Bank(val title: String) { SBER("Сбер"), TBANK("Т-Банк"), ALFA("Альфа"), VTB("ВТБ"), GAZPROM("Газпромбанк"), RAIFFEISEN("Райффайзен"), OZON("Озон Банк"), YANDEX("Яндекс Банк"), SOVCOM("Совкомбанк") }
  enum class SpendSource { PUSH, SMS }
  data class BankSpend(val amount: Double, val currency: Currency, val merchant: String, val card: String?, val time: LocalDateTime, val bank: Bank, val transfer: Boolean)
  sealed interface BankParse { data class Spend(val spend: BankSpend) : BankParse; data object NotSpend : BankParse; data object Unknown : BankParse }
  fun parseBankMessage(bank: Bank, text: String, time: LocalDateTime): BankParse
  fun bankByPackage(pkg: String): Bank?
  fun bankBySmsSender(sender: String): Bank?
  fun parseRubAmount(s: String): Double?   // "1 250,50" → 1250.5
  ```

- [ ] **Step 1: Write the failing tests** — образцы ниже временные; когда владелец пришлёт реальные пуши, каждый добавляется отдельным тестом и шаблоны подгоняются под них.

```kotlin
class BankParseTest {
    private val t = LocalDateTime.of(2026, 11, 16, 14, 2)
    private fun spend(bank: Bank, text: String) = (parseBankMessage(bank, text, t) as BankParse.Spend).spend

    @Test fun sberSms() {
        val s = spend(Bank.SBER, "VISA1234 14:02 Покупка 1 250р PYATEROCHKA 6123 Баланс: 10 000р")
        assertEquals(1250.0, s.amount, 0.001); assertEquals("PYATEROCHKA 6123", s.merchant); assertEquals("1234", s.card); assertFalse(s.transfer)
    }
    @Test fun tbankPush() {
        val s = spend(Bank.TBANK, "Покупка, карта *1234. 1 250,50 RUB. PYATEROCHKA. Доступно 10 000 RUB")
        assertEquals(1250.5, s.amount, 0.001); assertEquals("PYATEROCHKA", s.merchant); assertEquals("1234", s.card)
    }
    @Test fun transferIsMarked() {
        assertTrue(spend(Bank.SBER, "Перевод 500р Иван И. Баланс: 9 500р").transfer)
    }
    @Test fun amountFormats() {
        assertEquals(1250.5, parseRubAmount("1 250,50")!!, 0.001)
        assertEquals(1250.5, parseRubAmount("1 250.50")!!, 0.001)
        assertEquals(1250.0, parseRubAmount("1250")!!, 0.001)
        assertEquals(1250.0, spend(Bank.ALFA, "Оплата 1 250 ₽ в KOFEMANIA, карта *5678").amount, 0.001)
    }
    @Test fun usdPurchaseKeepsCurrency() {
        assertEquals(Currency.USD, spend(Bank.TBANK, "Покупка, карта *1234. 12,99 USD. NETFLIX.COM").currency)
    }
    @Test fun notSpends() {
        listOf(
            "Поступление 5 000р от Иван И. Баланс: 15 000р",
            "Зачисление зарплаты 50 000 ₽",
            "Возврат 1 250р PYATEROCHKA",
            "Отмена покупки 1 250 RUB",
            "Отказ: недостаточно средств. Покупка 1 250р",
            "Код для подтверждения покупки 1 250р: 123456. Никому не сообщайте",
            "Кешбэк до 30% на кафе — подключите сегодня",
        ).forEach { assertEquals(it, BankParse.NotSpend, parseBankMessage(Bank.SBER, it, t)) }
    }
    @Test fun spendWordWithoutTemplateIsUnknown() {
        assertEquals(BankParse.Unknown, parseBankMessage(Bank.VTB, "Списание по счёту ****1234 на сумму сто рублей", t))
    }
    @Test fun eurIsUnknown() {
        assertEquals(BankParse.Unknown, parseBankMessage(Bank.TBANK, "Покупка, карта *1234. 10 EUR. LOUVRE", t))
    }
    @Test fun packagesAndSenders() {
        assertEquals(Bank.SBER, bankByPackage("ru.sberbankmobile")); assertNull(bankByPackage("com.whatsapp"))
        assertEquals(Bank.SBER, bankBySmsSender("900")); assertEquals(Bank.TBANK, bankBySmsSender("T-Bank")); assertNull(bankBySmsSender("+79001234567"))
    }
}
```

- [ ] **Step 2: Run** `gradle :core:test --tests app.topor.core.bank.BankParseTest` — Expected: FAIL (не компилируется).

- [ ] **Step 3: Implement.** `Banks.kt`: списки пакетов и SMS-отправителей (сравнение отправителя без учёта регистра). Пакеты, в которых строитель уверен: `ru.sberbankmobile`, `com.idamob.tinkoff.android`, `ru.alfabank.mobile.android`, `ru.vtb24.mobilebanking.android`; остальные — проверить по актуальным страницам RuStore/сайтов банков, не угадывать. `BankParse.kt`: порядок —
  1. текст приводится к одной строке, неразрывные пробелы → пробел;
  2. `NotSpend`, если есть слово из стоп-списка (`поступлени`, `зачислени`, `возврат`, `отмен`, `отказ`, `код`, `пароль`, `кешбэк`/`кэшбэк` без суммы-списания, `пополнени`) — сравнение по началу слова, без учёта регистра;
  3. шаблоны банка (регулярки; первый совпавший побеждает), затем общий шаблон «(Покупка|Оплата|Списание|Перевод) … <сумма> (₽|р|руб|RUB|USD|$|THB|฿) … <продавец>»;
  4. если есть слово-признак списания (`покупк`, `оплат`, `списан`, `перевод`) — `Unknown`, иначе `NotSpend`.
  Продавец обрезается перед «Баланс»/«Доступно»/«карта», без завершающей точки. `transfer = true`, если сработал признак «Перевод».

- [ ] **Step 4: Run** тот же тест — Expected: PASS.

- [ ] **Step 5: Commit** `feat(core): parse Russian bank pushes and SMS into spends`.

### Task 2: Дубли

**Files:**
- Create: `core/src/main/kotlin/app/topor/core/bank/Dedupe.kt`
- Test: `core/src/test/kotlin/app/topor/core/bank/DedupeTest.kt`

**Interfaces:**
- Consumes: `BankSpend` (Task 1), `Expense` (`core.domain`).
- Produces: `fun sameSpend(a: BankSpend, b: BankSpend): Boolean`, `fun looksEntered(s: BankSpend, expenses: List<Expense>): Boolean`, `fun merchantKey(merchant: String): String` (= `normalize(merchant)` без завершающих цифр-номеров точки, «PYATEROCHKA 6123» → «pyaterochka»).

- [ ] **Step 1: Write failing tests:** `sameSpend` true для той же суммы/карты через 2 мин 59 с; false через 3 мин 1 с; false при разных картах; при `card == null` у одного — сравнивается банк. `looksEntered` true для расхода той же даты/валюты/суммы, false при другой дате или валюте. `merchantKey("PYATEROCHKA 6123") == merchantKey("Pyaterochka 0412")`.
- [ ] **Step 2: Run** `gradle :core:test --tests app.topor.core.bank.DedupeTest` — FAIL.
- [ ] **Step 3: Implement** по константам из Global Constraints.
- [ ] **Step 4: Run** — PASS.
- [ ] **Step 5: Commit** `feat(core): recognise the same bank spend twice`.

### Task 3: Источник траты и миграция 2 → 3

**Files:**
- Modify: `core/src/main/kotlin/app/topor/core/domain/Ledger.kt` (`Expense`)
- Modify: `app/src/main/kotlin/app/topor/data/Db.kt`, `app/src/main/kotlin/app/topor/data/Repository.kt` (маппинги, `addMigrations`)
- Test: `core/src/test/kotlin/app/topor/core/domain/BackupTest.kt`, `app/src/test/kotlin/app/topor/MigrationTest.kt` (новый)

**Interfaces:**
- Produces:
  ```kotlin
  enum class ExpenseSource { MANUAL, BANK, IMPORT }          // core.domain
  // Expense: + val source: ExpenseSource = ExpenseSource.MANUAL
  @Entity("inbox") data class InboxRow(@PrimaryKey(autoGenerate = true) val id: Long = 0, val source: String, val bank: String, val text: String,
      val time: String /* ISO LocalDateTime */, val amount: Double?, val currency: String, val merchant: String, val card: String?,
      val transfer: Boolean, val item: String, val category: String, val resolved: Boolean, val maybeDup: Boolean)
  @Entity("auto_merchant") data class AutoMerchantRow(@PrimaryKey val key: String)
  interface InboxDao { fun all(): Flow<List<InboxRow>> /* ORDER BY time DESC */; suspend fun byId(id: Long): InboxRow?; suspend fun insert(row: InboxRow): Long; suspend fun update(row: InboxRow); suspend fun delete(id: Long) }
  interface AutoMerchantDao { fun all(): Flow<List<AutoMerchantRow>>; suspend fun add(row: AutoMerchantRow) /* REPLACE */; suspend fun remove(key: String) }
  val MIGRATION_2_3: Migration
  ```
  `ExpenseRow` получает `val source: String = "MANUAL"`.

- [ ] **Step 1: Write failing tests:** `BackupTest.oldBackupReadsAsManual` — JSON копии версии 1 без `source` у трат декодируется, `source == MANUAL`; `MigrationTest` (Robolectric, `MigrationTestHelper` не нужен — создать БД версии 2 через `SupportSQLiteOpenHelper` с текущей схемой v2, вставить трату, открыть Room с `MIGRATION_2_3`) — трата читается с `source == MANUAL`, таблицы `inbox` и `auto_merchant` существуют.
- [ ] **Step 2: Run** `gradle :core:test --tests app.topor.core.domain.BackupTest` и `gradle :app:testDebugUnitTest --tests app.topor.MigrationTest` — FAIL.
- [ ] **Step 3: Implement.** Миграция: `ALTER TABLE expense ADD COLUMN source TEXT NOT NULL DEFAULT 'MANUAL'` + `CREATE TABLE` для двух таблиц (SQL — точно как генерирует Room для entity выше; сверить со схемой, иначе Room упадёт на валидации). `version = 3`. `BACKUP_VERSION` не меняется (поле с default).
- [ ] **Step 4: Run** — PASS; плюс весь `gradle :core:test :app:testDebugUnitTest` зелёный.
- [ ] **Step 5: Commit** `feat: remember where an expense came from; inbox tables`.

### Task 4: «Входящие» в репозитории

**Files:**
- Create: `app/src/main/kotlin/app/topor/data/Inbox.kt` (доменная модель + маппинги)
- Modify: `app/src/main/kotlin/app/topor/data/Repository.kt`
- Test: `app/src/test/kotlin/app/topor/InboxRepoTest.kt`

**Interfaces:**
- Consumes: Task 1–3.
- Produces:
  ```kotlin
  data class InboxItem(val id: Long, val source: SpendSource, val bank: Bank, val text: String, val time: LocalDateTime,
      val amount: Double?, val currency: Currency, val merchant: String, val card: String?, val transfer: Boolean,
      val item: String, val category: Category, val resolved: Boolean, val maybeDup: Boolean)
  enum class Intake { INBOX, AUTO_ADDED, DUPLICATE }
  // Repository:
  val inbox: Flow<List<InboxItem>>
  val autoMerchants: Flow<Set<String>>
  suspend fun intake(spend: BankSpend, source: SpendSource, text: String): Intake
  suspend fun intakeUnparsed(bank: Bank, source: SpendSource, text: String, time: LocalDateTime)
  suspend fun acceptInbox(id: Long, edited: Expense? = null)   // edited == null → трата из карточки как есть
  suspend fun acceptAllInbox()                                  // только карточки с amount != null
  suspend fun dismissInbox(id: Long)
  suspend fun updateInboxGuess(id: Long, item: String, category: Category)
  suspend fun setAutoMerchant(key: String, on: Boolean)
  ```

- [ ] **Step 1: Write failing tests** (Robolectric, `@Config(sdk = [35])`, по образцу `EntryFlow`):
  - `sameSpendTwiceMakesOneCard` — два `intake` одной траты (PUSH, затем SMS через минуту) → `DUPLICATE`, в `inbox` одна карточка.
  - `knownMerchantGetsCategory` — продавец есть в словаре → `resolved = true`, категория из словаря; нет → `Category.NONE`, `resolved = false`.
  - `autoMerchantSkipsInbox` — после `setAutoMerchant(merchantKey(m), true)` и с известной категорией → `AUTO_ADDED`, трата в учёте с `source = BANK`, датой покупки; для `transfer = true` → `INBOX`.
  - `alreadyEnteredIsFlagged` — в учёте трата той же даты/суммы → карточка с `maybeDup = true`, авто-добавления нет.
  - `acceptMovesToLedgerAndLearns` — `acceptInbox` создаёт `Expense(source = BANK)`, удаляет карточку и учит словарь (`merchant` → `item`/`category`); второй вызов с тем же id ничего не делает.
  - `acceptAllSkipsUnparsed` — карточка `intakeUnparsed` остаётся.
- [ ] **Step 2: Run** `gradle :app:testDebugUnitTest --tests app.topor.InboxRepoTest` — FAIL.
- [ ] **Step 3: Implement.** `intake` под тем же `Mutex`, что не даст двум вызовам записать дубль: сравнить с карточками `inbox` и с тратами `source = BANK` за последние 10 минут (`sameSpend`) → `DUPLICATE`; затем словарь (`dictionary.resolve(merchant)`), `looksEntered`, авто-правило. `acceptInbox` — в `db.withTransaction`. Дата траты — `time.toLocalDate()`, `rates` — текущие из `settings.rates`.
- [ ] **Step 4: Run** — PASS.
- [ ] **Step 5: Commit** `feat: bank spends wait in an inbox`.

### Task 5: LLM-запасной путь и единая точка входа

**Files:**
- Modify: `core/src/main/kotlin/app/topor/core/llm/LlmClient.kt`, `core/src/main/kotlin/app/topor/core/llm/LlmParse.kt`
- Create: `app/src/main/kotlin/app/topor/data/BankIntake.kt`
- Modify: `app/src/main/kotlin/app/topor/data/Resolver.kt`, `app/src/main/kotlin/app/topor/App.kt`
- Test: `core/src/test/kotlin/app/topor/core/llm/BankLlmTest.kt`, `app/src/test/kotlin/app/topor/BankIntakeTest.kt`

**Interfaces:**
- Produces:
  ```kotlin
  // LlmClient:
  fun readBankMessage(bank: Bank, text: String, time: LocalDateTime): LlmResult<BankSpend?>  // Ok(null) — не списание
  // app:
  class BankIntake(private val repo: Repository, private val resolver: Resolver, private val llm: suspend () -> LlmClient?) {
      suspend fun handle(bank: Bank, source: SpendSource, text: String, time: LocalDateTime)
  }
  // App: val bankIntake: BankIntake by lazy { ... llm = { repository.settings.llm.first()?.let(::LlmClient) } }
  // Resolver.run(): после трат — карточки inbox с resolved = false (classify(merchant), updateInboxGuess, learn)
  ```
- [ ] **Step 1: Write failing tests:**
  - `BankLlmTest` (MockWebServer, как `LlmClientTest`): ответ `{"spend": true, "amount": 100.0, "currency": "RUB", "merchant": "Магнит", "transfer": false}` → `Ok(BankSpend(100.0, RUB, "Магнит", …))`; `{"spend": false}` → `Ok(null)`; мусор → `Fail`; валюта `EUR` → `Fail`.
  - `BankIntakeTest`: `NotSpend` → ничего не записано и LLM не вызвана; `Spend` → карточка; `unknownWithFailingLlmKeepsUnparsedCard` — LLM возвращает `Fail` → карточка с `amount == null` и исходным текстом; без настроенной LLM — то же; LLM вернула `Ok(null)` → ничего.
- [ ] **Step 2: Run** `gradle :core:test --tests app.topor.core.llm.BankLlmTest` и `gradle :app:testDebugUnitTest --tests app.topor.BankIntakeTest` — FAIL.
- [ ] **Step 3: Implement.** Промпт: исходный текст + «это списание с карты/счёта? верни только JSON {spend, amount, currency (RUB|USD|THB), merchant, transfer}». `handle` после записи вызывает `resolver.run()` в `repo.background`. Сетевые вызовы — `Dispatchers.IO`.
- [ ] **Step 4: Run** — PASS.
- [ ] **Step 5: Commit** `feat: one door for bank messages, with a model as the fallback`.

### Task 6: Чтение пушей и SMS

**Files:**
- Create: `app/src/main/kotlin/app/topor/bank/BankNotificationListener.kt`, `app/src/main/kotlin/app/topor/bank/SmsReceiver.kt`, `app/src/main/kotlin/app/topor/bank/BankAccess.kt`
- Modify: `app/src/main/AndroidManifest.xml`
- Test: `app/src/test/kotlin/app/topor/BankSourcesTest.kt`

**Interfaces:**
- Produces:
  ```kotlin
  fun notificationText(title: CharSequence?, text: CharSequence?, bigText: CharSequence?): String   // bigText приоритетнее, title добавляется, если не повторяет текст
  fun joinSmsParts(parts: List<Pair<String, String>>): Map<String, String>                        // отправитель → склеенный текст многочастной SMS
  object BankAccess {
      fun pushEnabled(context: Context): Boolean          // NotificationManagerCompat.getEnabledListenerPackages
      fun openPushSettings(context: Context)              // Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS
      fun setSmsEnabled(context: Context, on: Boolean)    // PackageManager.setComponentEnabledSetting(SmsReceiver)
      fun smsEnabled(context: Context): Boolean
      fun openAppDetails(context: Context)                // ACTION_APPLICATION_DETAILS_SETTINGS — для «ограниченных настроек»
  }
  ```
  `BankNotificationListener.onNotificationPosted`: `bankByPackage(sbn.packageName) ?: return`; пропуск групповых сводок (`FLAG_GROUP_SUMMARY`); `App.bankIntake.handle(bank, PUSH, text, время sbn.postTime)` в `repo.background`.
  `SmsReceiver.onReceive`: `Telephony.Sms.Intents.getMessagesFromIntent`, `joinSmsParts`, `bankBySmsSender`, `handle(…, SMS, …)` через `goAsync()`.
  Манифест: сервис с `android:permission="android.permission.BIND_NOTIFICATION_LISTENER_SERVICE"` и intent-filter `android.service.notification.NotificationListenerService`; приёмник `android:enabled="false"`, `android:permission="android.permission.BROADCAST_SMS"`, intent-filter `android.provider.Telephony.SMS_RECEIVED`; `<uses-permission android:name="android.permission.RECEIVE_SMS" />`.
- [ ] **Step 1: Write failing tests:** `notificationText` (bigText вместо text; title не дублируется); `joinSmsParts` склеивает две части от «900» по порядку и не смешивает отправителей; `setSmsEnabled(true)` → `smsEnabled() == true` (Robolectric `PackageManager`).
- [ ] **Step 2: Run** `gradle :app:testDebugUnitTest --tests app.topor.BankSourcesTest` — FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** — PASS; `gradle :app:assembleDebug` собирается.
- [ ] **Step 5: Commit** `feat: listen to bank pushes and, if allowed, SMS`.

### Task 7: Экран «Входящие» и плашка на главном

**Files:**
- Create: `app/src/main/kotlin/app/topor/ui/InboxScreen.kt`
- Modify: `app/src/main/kotlin/app/topor/ui/Nav.kt` (`Routes.INBOX = "inbox"`), `app/src/main/kotlin/app/topor/ui/AmountScreen.kt`, `app/src/main/kotlin/app/topor/ui/HistoryScreen.kt`
- Test: `app/src/test/kotlin/app/topor/InboxScreenTest.kt`

**Interfaces:**
- Consumes: `Repository.inbox`, `acceptInbox`, `acceptAllInbox`, `dismissInbox`, `setAutoMerchant`, `autoMerchants`; `CategoryPickerDialog` (`ui/Categories.kt:105`).
- Produces: `@Composable fun InboxScreen(onBack: () -> Unit)`.

Карточка по эскизу спеки: сумма + продавец + время; строка «категория · Банк *1234»; пометки «перевод», «похоже, уже внесено», «не разобрано»; кнопки ✕ (отклонить) и ✓ (принять); переключатель «добавлять сами» (скрыт для переводов и неразобранных). Тап по карточке — диалог правки (сумма, название, категория, дата) с «Сохранить» = `acceptInbox(id, edited)`; у неразобранной показан исходный текст. Внизу «Добавить все (N)». На главном экране плашка «N из банка ›» при непустых «Входящих», ведёт на `Routes.INBOX`. В истории у трат `source = BANK` — значок банка (иконка `landmark` из набора Lucide в `Icons.kt`; если её нет — добавить).

- [ ] **Step 1: Write failing tests** (по образцу `EntryFlowTest`): плашка «2 из банка» видна, когда в `inbox` две карточки, и пропадает при пустом; ✓ на карточке → трата в `repo.expenses` с `source = BANK`, карточка исчезла; ✕ → трата не создана; «Добавить все (1)» при одной разобранной и одной неразобранной → одна трата, неразобранная осталась; переключатель «добавлять сами» → ключ продавца в `autoMerchants`.
- [ ] **Step 2: Run** `gradle :app:testDebugUnitTest --tests app.topor.InboxScreenTest` — FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** — PASS.
- [ ] **Step 5: Commit** `feat: inbox screen for bank spends`.

### Task 8: Настройки «Траты из банков» и README

**Files:**
- Create: `app/src/main/kotlin/app/topor/ui/BankSettings.kt`
- Modify: `app/src/main/kotlin/app/topor/ui/SettingsScreen.kt` (новый раздел между «Распознавание трат и чеков» и «Резервная копия»), `README.md`
- Test: `app/src/test/kotlin/app/topor/BankSettingsTest.kt`

**Interfaces:**
- Consumes: `BankAccess` (Task 6), `Repository.autoMerchants`, `setAutoMerchant`.

Раздел: «Пуши банков» — состояние вкл/выкл, тап открывает системный экран доступа к уведомлениям; «SMS банков» — переключатель (на Android 6+ сначала запрос `RECEIVE_SMS`, при отказе переключатель остаётся выключенным); текст-инструкция «Если Android не даёт включить: Настройки → Приложения → Топор → ⋮ → Разрешить ограниченные настройки» с кнопкой «Открыть сведения о приложении»; список продавцов с «добавлять сами» и крестиком удаления. Состояние доступа перечитывается при возврате на экран (`LifecycleResumeEffect`).
README: пункт про траты из банков, что читаются только уведомления банков, тексты не уходят никуда, кроме выбранной LLM и только если шаблон не разобрал; инструкция про ограниченные настройки.

- [ ] **Step 1: Write failing tests:** раздел «Траты из банков» отображается; включение SMS при выданном разрешении (`ShadowApplication.grantPermissions`) включает приёмник; продавец из `autoMerchants` показан и удаляется крестиком.
- [ ] **Step 2: Run** `gradle :app:testDebugUnitTest --tests app.topor.BankSettingsTest` — FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** весь набор `gradle :core:test :app:testDebugUnitTest :app:assembleDebug` — PASS.
- [ ] **Step 5: Commit** `feat: bank capture settings; README`.

### Task 9: Шаблоны по реальным пушам владельца

Делается, когда владелец пришлёт образцы (2–3 на банк: покупка, перевод, поступление). Каждый образец — тест в `BankParseTest` (`<банк><вид>Real`), шаблоны в `BankParse.kt` подгоняются, пока все тесты не зелёные. Commit `feat(core): bank templates from real messages`.
