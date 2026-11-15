package app.topor.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.topor.core.bank.merchantKey
import app.topor.core.domain.Category
import app.topor.core.domain.Currency
import app.topor.core.domain.Expense
import app.topor.core.domain.normalize
import app.topor.core.domain.parseAmount
import app.topor.data.InboxItem
import app.topor.data.repo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.format.DateTimeFormatter

private val clock = DateTimeFormatter.ofPattern("HH:mm")

/** Spends caught from bank messages, waiting for a tap before they count. */
@Composable
fun InboxScreen(onBack: () -> Unit, onEdit: (Long) -> Unit) {
    val repo = LocalContext.current.repo
    val scope = rememberCoroutineScope()
    val cards by repo.inbox.collectAsStateWithLifecycle(emptyList())
    val auto by repo.autoMerchants.collectAsStateWithLifecycle(emptySet())
    // Cards that look typed in already are left out: each needs its own "Добавить всё равно".
    val readable = cards.count { it.amount != null && !it.maybeDup }

    Screen("Из банка", onBack) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (cards.isEmpty()) {
                Text(
                    "Здесь появляются траты из пушей и SMS банков. Подтвердите их одним нажатием.",
                    color = ToporColors.textDim,
                    fontSize = 15.sp,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp),
                )
            }
            for (card in cards) {
                val key = merchantKey(card.merchant)
                InboxCard(
                    card,
                    auto = key in auto,
                    onOpen = { onEdit(card.id) },
                    onAccept = { scope.launch { repo.acceptInbox(card.id) } },
                    onDismiss = { scope.launch { repo.dismissInbox(card.id) } },
                    onAuto = { on -> scope.launch { repo.setAutoMerchant(key, on) } },
                )
            }
        }
        if (readable > 0) {
            PrimaryButton("Добавить все ($readable)", onClick = { scope.launch { repo.acceptAllInbox() } }, modifier = Modifier.padding(vertical = 12.dp))
        }
    }
}

@Composable
private fun InboxCard(card: InboxItem, auto: Boolean, onOpen: () -> Unit, onAccept: () -> Unit, onDismiss: () -> Unit, onAuto: (Boolean) -> Unit) {
    val unread = card.amount == null
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(ToporColors.surface)
            .clickable(onClick = onOpen)
            .padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CategoryIcon(card.category, size = 36.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    if (unread) card.text else card.merchant.ifEmpty { card.bank.title },
                    color = ToporColors.text,
                    fontSize = 17.sp,
                    maxLines = if (unread) 3 else 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val notes = buildList {
                    add(if (unread) "не разобрано" else card.category.title)
                    add(card.bank.title + (card.card?.let { " *$it" } ?: ""))
                    add(card.time.format(clock))
                    if (card.transfer) add("перевод")
                    if (card.maybeDup) add("похоже, уже внесено")
                }
                Text(notes.joinToString(" · "), color = ToporColors.textDim, fontSize = 13.sp, modifier = Modifier.padding(top = 2.dp))
            }
            if (!unread) {
                Text(money(card.amount ?: 0.0, card.currency), color = ToporColors.text, fontSize = 17.sp, modifier = Modifier.padding(start = 12.dp))
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (!unread && !card.transfer) {
                // Takes what room is left and wraps on narrow phones.
                Text("Добавлять без подтверждения", color = ToporColors.textDim, fontSize = 13.sp, modifier = Modifier.weight(1f))
                Spacer(Modifier.width(8.dp))
                Switch(
                    checked = auto,
                    onCheckedChange = onAuto,
                    modifier = Modifier.semantics { contentDescription = "Добавлять без подтверждения" },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = ToporColors.bg,
                        checkedTrackColor = ToporColors.accent,
                        uncheckedThumbColor = ToporColors.textDim,
                        uncheckedTrackColor = ToporColors.surfaceHigh,
                        uncheckedBorderColor = ToporColors.surfaceHigh,
                    ),
                )
                Spacer(Modifier.width(8.dp))
            } else {
                Spacer(Modifier.weight(1f))
            }
            CircleButton(Icons.Close, onClick = onDismiss, size = 44.dp, description = "Отклонить")
            if (!unread && card.maybeDup) {
                Spacer(Modifier.width(6.dp))
                Text(
                    "Добавить всё равно",
                    color = ToporColors.accent,
                    fontSize = 15.sp,
                    modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onAccept).padding(10.dp),
                )
            } else if (!unread) {
                Spacer(Modifier.width(10.dp))
                CircleButton(Icons.Check, onClick = onAccept, size = 44.dp, description = "Принять")
            }
        }
    }
}

/** A bank card opened to fix it before it counts; for an unread message, the user fills in the amount. */
@Composable
fun InboxEditScreen(id: Long, onBack: () -> Unit) {
    val repo = LocalContext.current.repo
    val scope = rememberCoroutineScope()

    var card by remember { mutableStateOf<InboxItem?>(null) }
    var amount by remember { mutableStateOf("") }
    var currency by remember { mutableStateOf(Currency.RUB) }
    var title by remember { mutableStateOf("") }
    var category by remember { mutableStateOf(Category.NONE) }
    var date by remember { mutableStateOf(LocalDate.now()) }
    var pickCategory by remember { mutableStateOf(false) }
    var pickDate by remember { mutableStateOf(false) }

    LaunchedEffect(id) {
        val c = repo.inbox.first().firstOrNull { it.id == id }
        if (c == null) {
            onBack()
        } else {
            card = c
            amount = c.amount?.let(::plain).orEmpty()
            currency = c.currency
            title = c.merchant
            category = c.category
            date = c.time.toLocalDate()
        }
    }

    val c = card
    val parsed = parseAmount(amount)
    Screen("Трата из банка", onBack) {
        if (c == null) return@Screen
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(c.text, color = ToporColors.textDim, fontSize = 14.sp, modifier = Modifier.padding(horizontal = 4.dp))
            Field(
                value = amount,
                onValueChange = { amount = amountInput(it) },
                label = "Сумма",
                keyboardType = KeyboardType.Decimal,
                trailing = { CurrencyToggle(currency, onClick = { currency = currency.next() }) },
            )
            Field(value = title, onValueChange = { title = it.take(80) }, label = "На что")
            CategoryChoice(category) { pickCategory = true }
            Choice("Дата", date.numeric()) { pickDate = true }
            Spacer(Modifier.height(8.dp))
        }
        PrimaryButton(
            "Добавить",
            enabled = parsed != null && title.isNotBlank(),
            modifier = Modifier.padding(vertical = 12.dp),
            onClick = {
                val value = parsed ?: return@PrimaryButton
                val name = title.trim()
                scope.launch {
                    val expense = Expense(
                        date = date,
                        amount = value,
                        currency = currency,
                        rates = repo.settings.rates.first(),
                        title = name,
                        item = if (name == c.merchant && c.item.isNotEmpty()) c.item else normalize(name),
                        category = category,
                        resolved = category != Category.NONE,
                    )
                    repo.acceptInbox(c.id, expense)
                    withContext(Dispatchers.Main) { onBack() }
                }
            },
        )
    }

    if (pickCategory) {
        CategoryPickerDialog(category, { category = it; pickCategory = false }, { pickCategory = false })
    }
    if (pickDate) {
        DatePickDialog(date, onPick = { date = it; pickDate = false }, onDismiss = { pickDate = false })
    }
}
