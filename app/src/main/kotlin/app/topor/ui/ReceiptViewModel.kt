package app.topor.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.topor.core.domain.Category
import app.topor.core.domain.Currency
import app.topor.core.domain.Expense
import app.topor.core.domain.Receipt
import app.topor.core.domain.SubItem
import app.topor.core.domain.normalize
import app.topor.core.domain.parseAmount
import app.topor.core.domain.totalMismatch
import app.topor.core.llm.LlmClient
import app.topor.core.llm.LlmResult
import app.topor.data.repo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate

data class LineDraft(val name: String, val price: String)

/** The recognized receipt as the user is correcting it. */
data class ReceiptDraft(
    val store: String,
    val category: Category,
    val date: LocalDate,
    val currency: Currency,
    val total: String,
    val lines: List<LineDraft>,
) {
    val totalValue: Double? get() = parseAmount(total)

    private val items: List<SubItem>
        get() = lines.mapNotNull { l -> parseAmount(l.price)?.takeIf { l.name.isNotBlank() }?.let { SubItem(l.name.trim(), 1.0, it) } }

    val mismatch: Boolean
        get() = totalValue?.let { Receipt(store, category, date, currency, it, items).totalMismatch() } ?: false

    val valid: Boolean get() = totalValue != null && store.isNotBlank()

    fun toExpense(rates: app.topor.core.domain.Rates?): Expense? {
        val amount = totalValue ?: return null
        return Expense(
            date = date,
            amount = amount,
            currency = currency,
            rates = rates,
            title = store.trim(),
            item = normalize(store),
            category = category,
            subItems = items,
        )
    }
}

sealed interface ReceiptState {
    data object Loading : ReceiptState
    /** No LLM settings yet: the photo stays queued. */
    data object NotConfigured : ReceiptState
    data class Failed(val reason: String) : ReceiptState
    data class Ready(val draft: ReceiptDraft) : ReceiptState
    /** The receipt no longer exists (saved or deleted elsewhere). */
    data object Gone : ReceiptState
}

class ReceiptViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = app.repo
    private var receiptId: Long? = null

    val state = MutableStateFlow<ReceiptState>(ReceiptState.Loading)

    fun open(id: Long) {
        if (receiptId == id) return
        receiptId = id
        recognize()
    }

    fun recognize() {
        val id = receiptId ?: return
        state.value = ReceiptState.Loading
        viewModelScope.launch {
            val pending = repo.pendingReceipt(id)
            if (pending == null) {
                state.value = ReceiptState.Gone
                return@launch
            }
            val config = repo.settings.llm.first()
            if (config == null) {
                state.value = ReceiptState.NotConfigured
                return@launch
            }
            val result = withContext(Dispatchers.IO) {
                val bytes = runCatching { File(pending.path).readBytes() }.getOrNull()
                if (bytes == null) LlmResult.Fail("Фото чека не найдено") else LlmClient(config).readReceipt(bytes)
            }
            when (result) {
                is LlmResult.Ok -> {
                    repo.markReceiptFailed(id, false)
                    val r = result.value
                    state.value = ReceiptState.Ready(
                        ReceiptDraft(
                            store = r.store,
                            category = r.category,
                            date = r.date?.takeIf { it <= LocalDate.now() } ?: LocalDate.now(),
                            currency = r.currency ?: repo.settings.currency.first(),
                            total = plain(r.total),
                            lines = r.items.map { LineDraft(it.name, plain(it.price)) },
                        ),
                    )
                }
                is LlmResult.Fail -> {
                    repo.markReceiptFailed(id, true)
                    state.value = ReceiptState.Failed(result.reason)
                }
            }
        }
    }

    fun edit(change: (ReceiptDraft) -> ReceiptDraft) {
        val current = state.value as? ReceiptState.Ready ?: return
        state.value = ReceiptState.Ready(change(current.draft))
    }

    fun save(onDone: () -> Unit) {
        val id = receiptId ?: return
        val draft = (state.value as? ReceiptState.Ready)?.draft ?: return
        viewModelScope.launch {
            val expense = draft.toExpense(repo.settings.rates.first()) ?: return@launch
            repo.addExpense(expense)
            repo.removeReceipt(id)
            withContext(Dispatchers.Main) { onDone() }
        }
    }

    fun discard(onDone: () -> Unit) {
        val id = receiptId ?: return
        viewModelScope.launch {
            repo.removeReceipt(id)
            withContext(Dispatchers.Main) { onDone() }
        }
    }
}
