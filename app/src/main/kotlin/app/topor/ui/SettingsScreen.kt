package app.topor.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.topor.core.domain.Backup
import app.topor.core.domain.Currency
import app.topor.core.domain.Rates
import app.topor.core.domain.TopUp
import app.topor.core.domain.balance
import app.topor.core.domain.decodeBackup
import app.topor.core.domain.encodeBackup
import app.topor.core.domain.parseAmount
import app.topor.core.llm.LlmClient
import app.topor.core.llm.LlmResult
import app.topor.data.LlmFields
import app.topor.data.repo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

/** Pause after the last keystroke before typed rates are saved. */
private const val RATES_AUTOSAVE_MS = 1000L

/** Largest backup file the app will try to read. */
private const val MAX_IMPORT_BYTES = 20 * 1024 * 1024

private const val PRIVACY_PAGE = "https://github.com/Clipik/Topor/blob/main/PRIVACY.md"

/** Rates, budget, LLM access, backup. */
@Composable
fun SettingsScreen(needRates: Boolean, onBack: () -> Unit) {
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val repo = context.repo
    val scope = rememberCoroutineScope()

    val rates by repo.settings.rates.collectAsStateWithLifecycle(null)
    val ratesDate by repo.settings.ratesDate.collectAsStateWithLifecycle(null)
    val currency by repo.settings.currency.collectAsStateWithLifecycle(Currency.THB)
    val expenses by repo.expenses.collectAsStateWithLifecycle(emptyList())
    val topUps by repo.topUps.collectAsStateWithLifecycle(emptyList())

    // ----- rates -----
    var rub by remember { mutableStateOf("") }
    var thb by remember { mutableStateOf("") }
    // Only what the user typed is saved, never the values just loaded from disk.
    var ratesEdited by remember { mutableStateOf(false) }
    var ratesSaved by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        repo.settings.rates.first()?.let { rub = plain(it.usdRub); thb = plain(it.usdThb) }
    }
    // Saved by itself a second after the last keystroke; typing again restarts the wait.
    LaunchedEffect(rub, thb, ratesEdited) {
        if (!ratesEdited) return@LaunchedEffect
        ratesSaved = false
        val r = parseAmount(rub)?.let { a -> parseAmount(thb)?.let { b -> Rates(a, b) } }?.takeIf { it.valid } ?: return@LaunchedEffect
        delay(RATES_AUTOSAVE_MS)
        repo.settings.setRates(r, LocalDate.now())
        ratesSaved = true
    }
    // Leaving the screen inside that second must not lose what was typed.
    val unsavedRates by rememberUpdatedState(
        if (ratesEdited && !ratesSaved) parseAmount(rub)?.let { a -> parseAmount(thb)?.let { b -> Rates(a, b) } }?.takeIf { it.valid } else null,
    )
    DisposableEffect(Unit) {
        onDispose { unsavedRates?.let { r -> repo.background.launch { repo.settings.setRates(r, LocalDate.now()) } } }
    }
    val savedMark: @Composable () -> Unit = {
        AnimatedVisibility(ratesSaved, enter = fadeIn() + expandHorizontally(), exit = fadeOut() + shrinkHorizontally()) {
            Icon(Icons.Check, "Сохранено", tint = ToporColors.ok, modifier = Modifier.padding(start = 10.dp).size(20.dp))
        }
    }

    // ----- budget -----
    var topUpText by remember { mutableStateOf("") }
    var topUpCurrency by remember(currency) { mutableStateOf(currency) }
    // The money left can be read in any currency; it starts in the main one.
    var leftCurrency by remember(currency) { mutableStateOf(currency) }
    val left = balance(topUps, expenses, leftCurrency)
    val topUpAmount = parseAmount(topUpText)
    var editBalance by remember { mutableStateOf(false) }

    // ----- llm -----
    var llm by remember { mutableStateOf(LlmFields()) }
    var llmStatus by remember { mutableStateOf<String?>(null) }
    // Like the rates, only what the user changed is saved, a moment after the last change.
    var llmEdited by remember { mutableStateOf(false) }
    var llmSaved by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) { llm = repo.settings.llmFields.first() }
    LaunchedEffect(llm, llmEdited) {
        if (!llmEdited) return@LaunchedEffect
        llmSaved = false
        delay(RATES_AUTOSAVE_MS)
        repo.settings.setLlm(llm)
        llmSaved = true
        llmStatus = "Сохранено"
    }
    val unsavedLlm by rememberUpdatedState(if (llmEdited && !llmSaved) llm else null)
    DisposableEffect(Unit) {
        onDispose { unsavedLlm?.let { f -> repo.background.launch { repo.settings.setLlm(f) } } }
    }

    // ----- backup -----
    var backupStatus by remember { mutableStateOf<String?>(null) }
    var toRestore by remember { mutableStateOf<Backup?>(null) }

    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) scope.launch {
            backupStatus = try {
                val text = encodeBackup(repo.snapshot())
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray()) } ?: error("no stream")
                }
                "Копия сохранена"
            } catch (e: Exception) {
                "Не удалось сохранить файл"
            }
        }
    }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val backup = withContext(Dispatchers.IO) {
                try {
                    context.contentResolver.openInputStream(uri)?.use { stream ->
                        val bytes = stream.readNBytesCompat(MAX_IMPORT_BYTES + 1)
                        if (bytes.size > MAX_IMPORT_BYTES) null else decodeBackup(String(bytes))
                    }
                } catch (e: Exception) {
                    null
                }
            }
            if (backup == null) backupStatus = "Файл повреждён или не от этого приложения" else toRestore = backup
        }
    }

    Screen("Настройки", onBack) {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            if (needRates && rates == null) {
                Notice("Сначала задайте курс: по нему траты пересчитываются между валютами")
            }

            SectionTitle("Курс валют")
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Field(
                    rub,
                    { rub = amountInput(it); ratesEdited = true },
                    label = "1 $ в рублях",
                    placeholder = "0",
                    keyboardType = KeyboardType.Decimal,
                    trailing = savedMark,
                )
                Field(
                    thb,
                    { thb = amountInput(it); ratesEdited = true },
                    label = "1 $ в батах",
                    placeholder = "0",
                    keyboardType = KeyboardType.Decimal,
                    trailing = savedMark,
                )
                Text(
                    when {
                        ratesDate != null -> "Обновлён ${ratesDate?.numeric()} · сохраняется сам"
                        else -> "Курс вводится вручную и сохраняется сам; приложение напомнит обновить его через неделю"
                    },
                    color = ToporColors.textDim,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
                // Sent here to set rates before the first expense: one tap back once they are in.
                if (needRates && ratesSaved) {
                    PrimaryButton("Продолжить", onClick = onBack)
                }
            }

            SectionTitle("Запас денег")
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    left?.let { "Осталось ${money(it, leftCurrency)}" } ?: "Запас не задан",
                    color = ToporColors.text,
                    fontSize = 22.sp,
                    modifier = Modifier.weight(1f).padding(horizontal = 4.dp, vertical = 4.dp),
                )
                if (left != null) {
                    CurrencyToggle(leftCurrency, onClick = { leftCurrency = leftCurrency.next() })
                    CircleButton(Icons.Edit, onClick = { editBalance = true }, size = 44.dp, description = "Исправить запас")
                }
            }
            Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Field(
                    topUpText,
                    { topUpText = amountInput(it) },
                    label = if (topUps.isEmpty()) "Сколько денег есть сейчас" else "Пополнить на",
                    placeholder = "0",
                    keyboardType = KeyboardType.Decimal,
                    trailing = { CurrencyToggle(topUpCurrency, onClick = { topUpCurrency = topUpCurrency.next() }) },
                )
                if (rates == null) {
                    Text("Чтобы задать запас, сначала сохраните курс", color = ToporColors.textDim, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 4.dp))
                }
                PrimaryButton(
                    if (topUps.isEmpty()) "Задать запас" else "Пополнить",
                    accent = false,
                    enabled = topUpAmount != null && rates != null,
                    onClick = {
                        val amount = topUpAmount ?: return@PrimaryButton
                        scope.launch {
                            repo.addTopUp(TopUp(date = LocalDate.now(), amount = amount, currency = topUpCurrency, rates = rates))
                            topUpText = ""
                        }
                    },
                )
            }

            SectionTitle("Распознавание трат и чеков")
            Text(
                "Нужно, чтобы понимать незнакомые слова и читать фото чеков. Без этого работает встроенный словарь, а чеки ждут в очереди.",
                color = ToporColors.textDim,
                fontSize = 13.sp,
                modifier = Modifier.padding(start = 4.dp, end = 4.dp, bottom = 12.dp),
            )
            LlmSection(llm) { llm = it; llmEdited = true; llmStatus = null }
            Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    llmStatus ?: "Сохраняется само. Ключ хранится на телефоне в зашифрованном виде и в резервную копию не попадает.",
                    color = ToporColors.textDim,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
                PrimaryButton(
                    "Проверить",
                    accent = false,
                    enabled = llm.config != null,
                    onClick = {
                        val config = llm.config ?: return@PrimaryButton
                        llmStatus = "Проверяю…"
                        scope.launch {
                            repo.settings.setLlm(llm)
                            llmSaved = true
                            val result = withContext(Dispatchers.IO) { LlmClient(config).classify("кофе", emptyList()) }
                            llmStatus = when (result) {
                                is LlmResult.Ok -> "Работает: «кофе» → ${result.value.category.title}"
                                is LlmResult.Fail -> result.reason
                            }
                        }
                    },
                )
            }

            SectionTitle("Траты из банков")
            BankSettingsSection()

            SectionTitle("Резервная копия")
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PrimaryButton("Экспорт", accent = false, modifier = Modifier.weight(1f), onClick = {
                        backupStatus = null
                        runCatching { exporter.launch("topor-${LocalDate.now()}.json") }.onFailure { backupStatus = "Не удалось открыть выбор файла" }
                    })
                    PrimaryButton("Импорт", accent = false, modifier = Modifier.weight(1f), onClick = {
                        backupStatus = null
                        runCatching { importer.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) }.onFailure { backupStatus = "Не удалось открыть выбор файла" }
                    })
                }
                Text(
                    backupStatus ?: "Все траты, запас, категории, словарь и курс одним файлом. Ключ API в копию не попадает.",
                    color = ToporColors.textDim,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
            Text(
                "Политика конфиденциальности →",
                color = ToporColors.accent,
                fontSize = 14.sp,
                modifier = Modifier
                    .padding(top = 20.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { runCatching { uriHandler.openUri(PRIVACY_PAGE) } }
                    .padding(horizontal = 4.dp, vertical = 10.dp),
            )
            Spacer(Modifier.height(32.dp))
        }
    }

    if (editBalance && left != null) {
        BalanceDialog(
            current = left,
            currency = leftCurrency,
            onSave = { target ->
                editBalance = false
                scope.launch { repo.correctBalance(target, leftCurrency) }
            },
            onDismiss = { editBalance = false },
        )
    }

    toRestore?.let { backup ->
        ConfirmDialog(
            title = "Заменить все данные?",
            text = "В файле: трат — ${backup.expenses.size}, пополнений — ${backup.topUps.size}. Текущие данные будут удалены.",
            confirm = "Заменить",
            onConfirm = {
                toRestore = null
                scope.launch {
                    backupStatus = try {
                        repo.restore(backup)
                        "Данные восстановлены"
                    } catch (e: Exception) {
                        "Не удалось восстановить, данные не изменены"
                    }
                }
            },
            onDismiss = { toRestore = null },
        )
    }
}

/** Type how much money there really is; the difference is kept as a correction. */
@Composable
private fun BalanceDialog(current: Double, currency: Currency, onSave: (Double) -> Unit, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf(if (current > 0) plain(Math.round(current * 100) / 100.0) else "0") }
    // Zero is a real answer here ("nothing left"), unlike in the amount fields.
    val target = parseAmount(text) ?: text.replace(',', '.').toDoubleOrNull()?.takeIf { it == 0.0 }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ToporColors.surface,
        title = { Text("Сколько денег сейчас", color = ToporColors.text, fontSize = 18.sp) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Field(
                    text,
                    { text = amountInput(it) },
                    placeholder = "0",
                    keyboardType = KeyboardType.Decimal,
                    trailing = { Icon(Icons.currency(currency), currency.sign, tint = ToporColors.accent, modifier = Modifier.size(22.dp)) },
                )
                Text("Траты не меняются: разница запишется как поправка запаса.", color = ToporColors.textDim, fontSize = 13.sp)
            }
        },
        confirmButton = {
            Text(
                "Сохранить",
                color = if (target != null) ToporColors.accent else ToporColors.textDim,
                fontSize = 16.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(enabled = target != null) { target?.let(onSave) }.padding(12.dp),
            )
        },
        dismissButton = {
            Text("Отмена", color = ToporColors.textDim, fontSize = 16.sp, modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onDismiss).padding(12.dp))
        },
    )
}

/** Reads at most [limit] bytes (InputStream.readNBytes needs API 33). */
private fun java.io.InputStream.readNBytesCompat(limit: Int): ByteArray {
    val out = java.io.ByteArrayOutputStream()
    val buffer = ByteArray(64 * 1024)
    while (out.size() < limit) {
        val n = read(buffer, 0, minOf(buffer.size, limit - out.size()))
        if (n < 0) break
        out.write(buffer, 0, n)
    }
    return out.toByteArray()
}
