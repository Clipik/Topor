package app.topor.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDatePickerState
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.topor.core.domain.Category
import app.topor.core.domain.Currency
import app.topor.core.domain.DictEntry
import app.topor.core.domain.Expense
import app.topor.core.domain.normalize
import app.topor.core.domain.parseAmount
import app.topor.data.repo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/** Change, or delete, one expense. The rate snapshot taken at entry is kept as it was. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditExpenseScreen(id: Long, onBack: () -> Unit) {
    val repo = LocalContext.current.repo
    val scope = rememberCoroutineScope()

    var original by remember { mutableStateOf<Expense?>(null) }
    var amount by remember { mutableStateOf("") }
    var currency by remember { mutableStateOf(Currency.THB) }
    var title by remember { mutableStateOf("") }
    var category by remember { mutableStateOf(Category.NONE) }
    var life by remember { mutableStateOf<Int?>(null) }
    var date by remember { mutableStateOf(LocalDate.now()) }

    var pickCategory by remember { mutableStateOf(false) }
    var pickLife by remember { mutableStateOf(false) }
    var pickDate by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

    LaunchedEffect(id) {
        val e = repo.expense(id)
        if (e == null) {
            onBack()
        } else {
            original = e
            amount = plain(e.amount)
            currency = e.currency
            title = e.title
            category = e.category
            life = e.lifeMonths
            date = e.date
        }
    }

    val e = original
    val parsed = parseAmount(amount)
    val valid = e != null && parsed != null && title.isNotBlank()

    Screen("Трата", onBack) {
        if (e == null) return@Screen
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Field(
                value = amount,
                onValueChange = { amount = amountInput(it) },
                label = "Сумма",
                keyboardType = KeyboardType.Decimal,
                trailing = {
                    Text(
                        currency.sign,
                        color = ToporColors.accent,
                        fontSize = 20.sp,
                        modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable { currency = currency.next() }.padding(horizontal = 14.dp, vertical = 10.dp),
                    )
                },
            )
            Field(value = title, onValueChange = { title = it.take(80) }, label = "На что")
            Choice("Категория", category.title) { pickCategory = true }
            Choice("Срок службы", lifeChoiceLabel(life)) { pickLife = true }
            Choice("Дата", date.numeric()) { pickDate = true }

            if (e.subItems.isNotEmpty()) {
                SectionTitle("Позиции чека")
                for (s in e.subItems) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
                        Text(s.name, color = ToporColors.textDim, fontSize = 15.sp, modifier = Modifier.weight(1f))
                        Text(money(s.price), color = ToporColors.textDim, fontSize = 15.sp)
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
        }

        Row(Modifier.padding(vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            CircleButton(Icons.Delete, onClick = { confirmDelete = true }, size = 52.dp, description = "Удалить")
            PrimaryButton(
                "Сохранить",
                enabled = valid,
                onClick = {
                    val amountValue = parsed ?: return@PrimaryButton
                    val name = title.trim()
                    val renamed = normalize(name) != normalize(e.title)
                    val reclassified = category != e.category || life != e.lifeMonths
                    val updated = e.copy(
                        amount = amountValue,
                        currency = currency,
                        title = name,
                        item = if (renamed) normalize(name) else e.item,
                        category = category,
                        lifeMonths = life,
                        date = date,
                        resolved = e.resolved || reclassified,
                        suggestedLife = if (life != e.lifeMonths) null else e.suggestedLife,
                    )
                    scope.launch {
                        repo.updateExpense(updated)
                        // A hand-made correction teaches the dictionary; receipts are shops, not words.
                        if (reclassified && e.subItems.isEmpty()) {
                            repo.learn(DictEntry(normalize(name), updated.item, category, life))
                        }
                        withContext(Dispatchers.Main) { onBack() }
                    }
                },
            )
        }
    }

    if (pickCategory) {
        PickerDialog("Категория", CATEGORY_CHOICES, { it.title }, category, { category = it; pickCategory = false }, { pickCategory = false })
    }
    if (pickLife) {
        PickerDialog("Срок службы", (LIFE_CHOICES + life).distinct(), ::lifeChoiceLabel, life, { life = it; pickLife = false }, { pickLife = false })
    }
    if (pickDate) {
        val state = rememberDatePickerState(initialSelectedDateMillis = date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
        DatePickerDialog(
            onDismissRequest = { pickDate = false },
            confirmButton = {
                Text(
                    "Готово",
                    color = ToporColors.accent,
                    fontSize = 16.sp,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable {
                            state.selectedDateMillis?.let { date = Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate() }
                            pickDate = false
                        }
                        .padding(16.dp),
                )
            },
        ) {
            DatePicker(state = state)
        }
    }
    if (confirmDelete && e != null) {
        ConfirmDialog(
            title = "Удалить трату?",
            text = "${e.title} · ${money(e.amount, e.currency)}",
            confirm = "Удалить",
            onConfirm = { confirmDelete = false; scope.launch { repo.deleteExpense(e.id); withContext(Dispatchers.Main) { onBack() } } },
            onDismiss = { confirmDelete = false },
        )
    }
}

/** A labelled row that opens a picker. */
@Composable
fun Choice(label: String, value: String, onClick: () -> Unit) {
    Column {
        Text(label, color = ToporColors.textDim, fontSize = 13.sp, modifier = Modifier.padding(start = 4.dp, bottom = 6.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(ToporColors.surface)
                .clickable(onClick = onClick)
                .heightIn(min = 52.dp)
                .padding(horizontal = 16.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            Text(value, color = ToporColors.text, fontSize = 17.sp)
        }
    }
}
