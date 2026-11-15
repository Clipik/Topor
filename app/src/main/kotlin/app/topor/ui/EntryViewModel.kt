package app.topor.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.topor.App
import app.topor.core.domain.Category
import app.topor.core.domain.Currency
import app.topor.core.domain.DictEntry
import app.topor.core.domain.Dictionary
import app.topor.core.domain.Expense
import app.topor.core.domain.Period
import app.topor.core.domain.Recurring
import app.topor.core.domain.SEED
import app.topor.core.domain.normalize
import app.topor.core.domain.parseAmount
import app.topor.core.domain.suggestForAmount
import app.topor.core.llm.LlmClient
import app.topor.core.llm.LlmResult
import app.topor.data.repo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

/** What the app thinks the typed expense is. */
sealed interface Guess {
    data object None : Guess
    data object Loading : Guess
    data class Found(val entry: DictEntry) : Guess
}

/** State of the two-step entry: amount, then what it was for. Shared by both screens. */
class EntryViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = app.repo
    private val resolver = (app as App).resolver

    val amountText = MutableStateFlow("")
    val whatText = MutableStateFlow("")
    val categoryOverride = MutableStateFlow<Category?>(null)
    val guess = MutableStateFlow<Guess>(Guess.None)

    /** "Постоянная трата": the expense also becomes a payment that repeats every [period]. */
    val recurring = MutableStateFlow(false)
    val period = MutableStateFlow(Period.MONTH)

    /** Id of the expense just added, while the "Добавлено · Отменить" strip is showing. */
    val added = MutableStateFlow<Long?>(null)

    /** The repeating payment started together with [added], undone with it. */
    private var addedRecurring: Long? = null

    val currency: StateFlow<Currency> = repo.settings.currency.stateIn(viewModelScope, SharingStarted.Eagerly, Currency.THB)
    val rates = repo.settings.rates.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val ratesLoaded = MutableStateFlow(false)
    val expenses: StateFlow<List<Expense>> = repo.expenses.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    private val dictionary = repo.dictionary.stateIn(viewModelScope, SharingStarted.Eagerly, Dictionary(SEED))

    /** The habitual expense for the typed amount, shown in grey. */
    val suggestion: StateFlow<String?> = combine(amountText, currency, expenses) { text, cur, list ->
        parseAmount(text)?.let { suggestForAmount(list, it, cur) }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    init {
        viewModelScope.launch {
            repo.settings.rates.first()
            ratesLoaded.value = true
        }
        viewModelScope.launch {
            combine(whatText, suggestion) { text, hint -> text.trim().ifEmpty { hint.orEmpty() } }
                .distinctUntilChanged()
                .collectLatest { query -> guess.value = guessFor(query) }
        }
    }

    private suspend fun guessFor(query: String): Guess {
        if (query.isBlank()) return Guess.None
        dictionary.value.resolve(query)?.let { return Guess.Found(it) }
        val key = normalize(query)
        expenses.value.firstOrNull { it.resolved && normalize(it.title) == key }?.let {
            return Guess.Found(DictEntry(key, it.item, it.category))
        }
        // Unknown word: wait for the typing to settle, then ask the model if one is configured.
        guess.value = Guess.None
        delay(600)
        val config = repo.settings.llm.first() ?: return Guess.None
        guess.value = Guess.Loading
        val result = withContext(Dispatchers.IO) { LlmClient(config).classify(query, dictionary.value.items) }
        return when (result) {
            is LlmResult.Ok -> Guess.Found(DictEntry(key, result.value.item, result.value.category))
            is LlmResult.Fail -> Guess.None
        }
    }

    val canGoNext: Boolean get() = parseAmount(amountText.value) != null

    fun cycleCurrency() {
        viewModelScope.launch { repo.settings.setCurrency(currency.value.next()) }
    }

    /** Title that would be saved right now: typed text, or the grey suggestion. */
    fun effectiveTitle(): String = whatText.value.trim().ifEmpty { suggestion.value.orEmpty() }

    /** Saves the expense. Never waits for the network: an unknown word is saved uncategorized and resolved later. */
    fun save(onSaved: () -> Unit) {
        val amount = parseAmount(amountText.value) ?: return
        val title = effectiveTitle()
        if (title.isBlank()) return
        val found = (guess.value as? Guess.Found)?.entry
        val category = categoryOverride.value ?: found?.category ?: Category.NONE
        val repeatEvery = if (recurring.value) period.value else null
        val resolved = found != null || categoryOverride.value != null
        val item = found?.item ?: normalize(title)
        val expense = Expense(
            date = LocalDate.now(),
            amount = amount,
            currency = currency.value,
            rates = rates.value,
            title = title,
            item = item,
            category = category,
            resolved = resolved,
        )
        val known = dictionary.value.exact(title)
        viewModelScope.launch {
            val id = repo.addExpense(expense)
            // Today's payment is the expense just written, so the repeating one starts counted.
            addedRecurring = repeatEvery?.let {
                repo.startRecurring(
                    Recurring(title = title, amount = amount, currency = expense.currency, category = category, period = it, start = expense.date, posted = 1),
                )
            }
            if (resolved && (known == null || known.category != category)) {
                repo.learn(DictEntry(normalize(title), item, category))
            }
            reset()
            added.value = id
            withContext(Dispatchers.Main) { onSaved() }
            if (!resolved) resolver.run()
        }
    }

    /** Adds the same expense again, dated today. */
    fun repeat(e: Expense) {
        addedRecurring = null
        viewModelScope.launch {
            added.value = repo.addExpense(
                e.copy(id = 0, date = LocalDate.now(), rates = rates.value ?: e.rates, suggestedLife = null),
            )
        }
    }

    fun undoAdded() {
        val id = added.value ?: return
        added.value = null
        val r = addedRecurring
        addedRecurring = null
        viewModelScope.launch {
            repo.deleteExpense(id)
            r?.let { repo.deleteRecurring(it) }
        }
    }

    fun reset() {
        amountText.value = ""
        whatText.value = ""
        categoryOverride.value = null
        recurring.value = false
        period.value = Period.MONTH
    }
}
