package app.topor.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.topor.data.ReceiptNotices

/** A photographed receipt: recognize, let the user check it, save as one expense with lines. */
@Composable
fun ReceiptScreen(id: Long, onBack: () -> Unit, onSettings: () -> Unit) {
    val vm: ReceiptViewModel = viewModel()
    val state by vm.state.collectAsStateWithLifecycle()
    var confirmDiscard by remember { mutableStateOf(false) }
    var pickCategory by remember { mutableStateOf(false) }

    LaunchedEffect(id) { vm.open(id) }

    // Asked while a receipt is being read, when it is clear what for. After two refusals Android stops showing the question.
    val context = LocalContext.current
    val askNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    var asked by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(state) {
        if (state is ReceiptState.Loading && !asked && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !ReceiptNotices.allowed(context)) {
            asked = true
            askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
    LaunchedEffect(state) { if (state is ReceiptState.Gone) onBack() }

    Screen("Чек", onBack) {
        when (val s = state) {
            ReceiptState.Loading -> Message("Распознаю…", "Обычно это занимает до минуты. Приложение можно свернуть или закрыть — чек распознается сам.")

            ReceiptState.Waiting -> Message("Жду интернета", "Чек распознается сам, когда появится связь. Приложение можно свернуть или закрыть.") {
                PrimaryButton("Хорошо", accent = false, onClick = onBack)
            }

            ReceiptState.NotConfigured -> Message("Чек сохранён в очереди", "Чтобы распознать его, подключите в настройках ключ Декаданса или другого сервиса") {
                PrimaryButton("Открыть настройки", onClick = onSettings)
                PrimaryButton("Позже", accent = false, onClick = onBack)
                PrimaryButton("Удалить чек", accent = false, onClick = { confirmDiscard = true })
            }

            is ReceiptState.Failed -> Message("Не удалось распознать", "${s.reason}. Фото осталось в очереди.") {
                PrimaryButton("Повторить", onClick = { vm.recognize() })
                PrimaryButton("Позже", accent = false, onClick = onBack)
                PrimaryButton("Удалить чек", accent = false, onClick = { confirmDiscard = true })
            }

            is ReceiptState.Ready -> {
                val d = s.draft
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Field(d.store, { v -> vm.edit { it.copy(store = v.take(80)) } }, label = "Магазин")
                    Field(
                        d.total,
                        { v -> vm.edit { it.copy(total = amountInput(v)) } },
                        label = "Итог",
                        keyboardType = KeyboardType.Decimal,
                        trailing = { CurrencyToggle(d.currency, onClick = { vm.edit { it.copy(currency = it.currency.next()) } }) },
                    )
                    CategoryChoice(d.category) { pickCategory = true }
                    Text("Дата: ${d.date.numeric()}", color = ToporColors.textDim, fontSize = 14.sp, modifier = Modifier.padding(horizontal = 4.dp))

                    if (d.mismatch) {
                        Text(
                            "Сумма позиций не сходится с итогом — проверьте цифры",
                            color = ToporColors.accent,
                            fontSize = 14.sp,
                            modifier = Modifier.padding(horizontal = 4.dp),
                        )
                    }

                    if (d.lines.isNotEmpty()) SectionTitle("Позиции")
                    d.lines.forEachIndexed { i, line ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Field(
                                line.name,
                                { v -> vm.edit { it.copy(lines = it.lines.replaceAt(i, line.copy(name = v.take(80)))) } },
                                modifier = Modifier.weight(1f),
                                fontSize = 15,
                            )
                            Spacer(Modifier.width(8.dp))
                            Field(
                                line.price,
                                { v -> vm.edit { it.copy(lines = it.lines.replaceAt(i, line.copy(price = amountInput(v)))) } },
                                modifier = Modifier.width(96.dp),
                                keyboardType = KeyboardType.Decimal,
                                fontSize = 15,
                            )
                            Box(
                                Modifier.size(44.dp).clip(CircleShape).clickable { vm.edit { it.copy(lines = it.lines.filterIndexed { j, _ -> j != i }) } },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(Icons.Close, "Убрать позицию", tint = ToporColors.textDim, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                }
                Row(Modifier.padding(vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    CircleButton(Icons.Delete, onClick = { confirmDiscard = true }, size = 52.dp, description = "Удалить чек")
                    PrimaryButton("Сохранить", enabled = d.valid, onClick = { vm.save(onBack) })
                }
            }

            ReceiptState.Gone -> Unit
        }
    }

    if (pickCategory) {
        val current = (state as? ReceiptState.Ready)?.draft?.category
        CategoryPickerDialog(current, { c -> vm.edit { it.copy(category = c) }; pickCategory = false }, { pickCategory = false })
    }
    if (confirmDiscard) {
        ConfirmDialog(
            title = "Удалить чек?",
            text = "Фото будет удалено, трата не появится.",
            confirm = "Удалить",
            onConfirm = { confirmDiscard = false; vm.discard(onBack) },
            onDismiss = { confirmDiscard = false },
        )
    }
}

@Composable
private fun Message(title: String, text: String, actions: @Composable (() -> Unit)? = null) {
    Column(Modifier.fillMaxSize().padding(bottom = 24.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(title, color = ToporColors.text, fontSize = 22.sp, textAlign = TextAlign.Center)
        Text(text, color = ToporColors.textDim, fontSize = 15.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 8.dp, bottom = 24.dp).fillMaxWidth())
        if (actions != null) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) { actions() }
        }
    }
}

private fun <T> List<T>.replaceAt(index: Int, value: T): List<T> = mapIndexed { i, old -> if (i == index) value else old }
