package app.topor.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.topor.core.domain.Category
import app.topor.core.domain.Currency
import app.topor.core.domain.Period
import app.topor.core.domain.Recurring
import app.topor.core.domain.parseAmount
import app.topor.data.repo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

/** Rent, subscriptions and other payments that the app writes down by itself on their day. */
@Composable
fun RecurringScreen(onBack: () -> Unit, onEdit: (Long) -> Unit) {
    val repo = LocalContext.current.repo
    val list by repo.recurring.collectAsStateWithLifecycle(emptyList())
    val currency by repo.settings.currency.collectAsStateWithLifecycle(Currency.THB)
    val rates by repo.settings.rates.collectAsStateWithLifecycle(null)

    Screen("Постоянные траты", onBack) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (list.isEmpty()) {
                Text(
                    "Аренда, подписки, связь. Добавьте платёж один раз — в его день приложение само запишет трату, " +
                        "и она попадёт в остаток, историю и график.",
                    color = ToporColors.textDim,
                    fontSize = 15.sp,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp),
                )
            } else {
                val perMonth = list.map { it.perMonth(currency, rates) }
                if (perMonth.all { it != null }) {
                    Text(
                        "≈ ${money(perMonth.sumOf { it ?: 0.0 }, currency)} в месяц",
                        color = ToporColors.text,
                        fontSize = 22.sp,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp),
                    )
                }
                for (r in list) RecurringRow(r, onClick = { onEdit(r.id) })
            }
        }
        PrimaryButton("Добавить", onClick = { onEdit(0L) }, modifier = Modifier.padding(vertical = 12.dp))
    }
}

@Composable
private fun RecurringRow(r: Recurring, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(ToporColors.surface)
            .clickable(onClick = onClick)
            .heightIn(min = 64.dp)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CategoryIcon(r.category, size = 36.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(r.title, color = ToporColors.text, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                "${r.period.title} · следующий ${if (r.next.year == LocalDate.now().year) r.next.shortNumeric() else r.next.numeric()}",
                color = ToporColors.textDim,
                fontSize = 13.sp,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        Text(money(r.amount, r.currency), color = ToporColors.text, fontSize = 17.sp, modifier = Modifier.padding(start = 12.dp))
    }
}

/** Add ([id] 0) or change one recurring payment. Expenses already written down are left as they are. */
@Composable
fun RecurringEditScreen(id: Long, onBack: () -> Unit) {
    val repo = LocalContext.current.repo
    val scope = rememberCoroutineScope()

    var original by remember { mutableStateOf<Recurring?>(null) }
    var loaded by remember { mutableStateOf(id == 0L) }
    var amount by remember { mutableStateOf("") }
    var currency by remember { mutableStateOf(Currency.THB) }
    var title by remember { mutableStateOf("") }
    var category by remember { mutableStateOf(Category.HOUSING) }
    var period by remember { mutableStateOf(Period.MONTH) }
    var date by remember { mutableStateOf(LocalDate.now()) }

    var pickCategory by remember { mutableStateOf(false) }
    var pickDate by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

    LaunchedEffect(id) {
        if (id == 0L) {
            currency = repo.settings.currency.first()
            return@LaunchedEffect
        }
        val r = repo.recurring(id)
        if (r == null) {
            onBack()
        } else {
            original = r
            amount = plain(r.amount)
            currency = r.currency
            title = r.title
            category = r.category
            period = r.period
            date = r.next
            loaded = true
        }
    }

    val parsed = parseAmount(amount)
    val valid = loaded && parsed != null && title.isNotBlank()
    val existing = original

    Screen(if (existing == null) "Новый платёж" else "Платёж", onBack) {
        if (!loaded) return@Screen
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Field(value = title, onValueChange = { title = it.take(80) }, label = "Что это", placeholder = "Аренда")
            Field(
                value = amount,
                onValueChange = { amount = amountInput(it) },
                label = "Сумма",
                placeholder = "0",
                keyboardType = KeyboardType.Decimal,
                trailing = { CurrencyToggle(currency, onClick = { currency = currency.next() }) },
            )
            Column {
                Text("Как часто", color = ToporColors.textDim, fontSize = 13.sp, modifier = Modifier.padding(start = 4.dp, bottom = 6.dp))
                PeriodSlider(period, onChange = { period = it })
            }
            Choice(if (existing == null) "Первый платёж" else "Следующий платёж", date.numeric()) { pickDate = true }
            CategoryChoice(category) { pickCategory = true }
            Text(
                if (date <= LocalDate.now()) {
                    "Платёж на эту дату запишется сразу, дальше — сам в свой день."
                } else {
                    "Трата запишется сама ${date.numeric()}, дальше — ${period.title}."
                },
                color = ToporColors.textDim,
                fontSize = 13.sp,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
            Spacer(Modifier.height(8.dp))
        }

        Row(Modifier.padding(vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            if (existing != null) {
                CircleButton(Icons.Delete, onClick = { confirmDelete = true }, size = 52.dp, description = "Удалить")
            }
            PrimaryButton(
                "Сохранить",
                enabled = valid,
                onClick = {
                    val value = parsed ?: return@PrimaryButton
                    // A new date or rhythm starts the count again from that date; otherwise the count goes on.
                    val restart = existing == null || date != existing.next || period != existing.period
                    val saved = Recurring(
                        id = existing?.id ?: 0L,
                        title = title.trim(),
                        amount = value,
                        currency = currency,
                        category = category,
                        period = period,
                        start = if (restart || existing == null) date else existing.start,
                        posted = if (restart || existing == null) 0 else existing.posted,
                    )
                    scope.launch {
                        repo.saveRecurring(saved)
                        withContext(Dispatchers.Main) { onBack() }
                    }
                },
            )
        }
    }

    if (pickCategory) {
        CategoryPickerDialog(category, { category = it; pickCategory = false }, { pickCategory = false })
    }
    if (pickDate) {
        DatePickDialog(date, onPick = { date = it; pickDate = false }, onDismiss = { pickDate = false })
    }
    if (confirmDelete && existing != null) {
        ConfirmDialog(
            title = "Удалить платёж?",
            text = "${existing.title} больше не будет записываться. Уже записанные траты останутся в истории.",
            confirm = "Удалить",
            onConfirm = {
                confirmDelete = false
                scope.launch { repo.deleteRecurring(existing.id); withContext(Dispatchers.Main) { onBack() } }
            },
            onDismiss = { confirmDelete = false },
        )
    }
}
