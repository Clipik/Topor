package app.topor.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.topor.core.domain.Currency
import app.topor.core.domain.Expense
import app.topor.core.domain.amountIn
import app.topor.data.repo
import kotlinx.coroutines.launch
import java.time.LocalDate

/** All expenses by day. Tap to edit, long-press to repeat or delete. */
@Composable
fun HistoryScreen(onBack: () -> Unit, onEdit: (Long) -> Unit) {
    val repo = LocalContext.current.repo
    val scope = rememberCoroutineScope()
    val expenses by repo.expenses.collectAsStateWithLifecycle(emptyList())
    val currency by repo.settings.currency.collectAsStateWithLifecycle(Currency.THB)
    val rates by repo.settings.rates.collectAsStateWithLifecycle(null)
    var toDelete by remember { mutableStateOf<Expense?>(null) }

    val days = remember(expenses) { expenses.groupBy { it.date }.toList() }

    Screen("История", onBack) {
        if (expenses.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("Трат пока нет", color = ToporColors.textDim, fontSize = 16.sp)
            }
        } else {
            LazyColumn(Modifier.fillMaxSize()) {
                for ((date, list) in days) {
                    item(key = "d$date") {
                        Row(Modifier.fillMaxWidth().padding(top = 20.dp, bottom = 6.dp, start = 4.dp, end = 4.dp)) {
                            Text(date.human(), color = ToporColors.textDim, fontSize = 14.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                            Text(money(list.sumOf { it.amountIn(currency) }, currency), color = ToporColors.textDim, fontSize = 14.sp)
                        }
                    }
                    items(list, key = { it.id }) { e ->
                        ExpenseRow(
                            e = e,
                            onEdit = { onEdit(e.id) },
                            onRepeat = {
                                scope.launch {
                                    repo.addExpense(e.copy(id = 0, date = LocalDate.now(), rates = rates ?: e.rates, suggestedLife = null))
                                }
                            },
                            onDelete = { toDelete = e },
                            onApplyLife = { scope.launch { repo.updateExpense(e.copy(lifeMonths = e.suggestedLife, suggestedLife = null)) } },
                            onDeclineLife = { scope.launch { repo.updateExpense(e.copy(suggestedLife = null)) } },
                        )
                    }
                }
            }
        }
    }

    toDelete?.let { e ->
        ConfirmDialog(
            title = "Удалить трату?",
            text = "${e.title} · ${money(e.amount, e.currency)}",
            confirm = "Удалить",
            onConfirm = { toDelete = null; scope.launch { repo.deleteExpense(e.id) } },
            onDismiss = { toDelete = null },
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ExpenseRow(
    e: Expense,
    onEdit: () -> Unit,
    onRepeat: () -> Unit,
    onDelete: () -> Unit,
    onApplyLife: () -> Unit,
    onDeclineLife: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    var expanded by remember { mutableStateOf(false) }
    val isReceipt = e.subItems.isNotEmpty()

    Column {
        Box {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .combinedClickable(onClick = onEdit, onLongClick = { menu = true })
                    .heightIn(min = 56.dp)
                    .padding(horizontal = 4.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(e.title, color = ToporColors.text, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val notes = buildList {
                        add(if (e.resolved) e.category.title else "не разобрано")
                        e.lifeMonths?.takeIf { it > 0 }?.let { add("служит ${lifeLabel(it)}") }
                    }
                    Text(notes.joinToString(" · "), color = ToporColors.textDim, fontSize = 13.sp)
                }
                Text(money(e.amount, e.currency), color = ToporColors.text, fontSize = 17.sp)
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }, containerColor = ToporColors.surfaceHigh) {
                if (!isReceipt) {
                    DropdownMenuItem(text = { Text("Повторить", color = ToporColors.text, fontSize = 16.sp) }, onClick = { menu = false; onRepeat() })
                }
                DropdownMenuItem(text = { Text("Изменить", color = ToporColors.text, fontSize = 16.sp) }, onClick = { menu = false; onEdit() })
                DropdownMenuItem(text = { Text("Удалить", color = ToporColors.text, fontSize = 16.sp) }, onClick = { menu = false; onDelete() })
            }
        }

        if (isReceipt) {
            Text(
                if (expanded) "Скрыть позиции" else "${e.subItems.size} ${plural(e.subItems.size, "позиция", "позиции", "позиций")}",
                color = ToporColors.textDim,
                fontSize = 13.sp,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { expanded = !expanded }
                    .padding(horizontal = 4.dp, vertical = 10.dp),
            )
            if (expanded) {
                for (s in e.subItems) {
                    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, bottom = 6.dp)) {
                        Text(s.name, color = ToporColors.textDim, fontSize = 14.sp, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(money(s.price), color = ToporColors.textDim, fontSize = 14.sp)
                    }
                }
            }
        }

        e.suggestedLife?.takeIf { it > 0 }?.let { months ->
            Notice(
                "Служит ${lifeLabel(months)}? Расход размажется на этот срок",
                action = "Да",
                onAction = onApplyLife,
                onDismiss = onDeclineLife,
                modifier = Modifier.padding(bottom = 6.dp),
            )
        }
    }
}
