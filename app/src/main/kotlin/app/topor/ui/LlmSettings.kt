package app.topor.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.topor.core.llm.LlmClient
import app.topor.core.llm.LlmResult
import app.topor.core.llm.ModelOption
import app.topor.core.llm.Provider
import app.topor.core.llm.modelOptions
import app.topor.data.LlmFields
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

/** Service, key and model: two pickers and one text field. */
@Composable
fun LlmSection(fields: LlmFields, onChange: (LlmFields) -> Unit) {
    val uriHandler = LocalUriHandler.current
    var pickProvider by remember { mutableStateOf(false) }
    var pickModel by remember { mutableStateOf(false) }
    // Names of models seen in the last loaded list, so the chosen one shows by name.
    var known by remember { mutableStateOf<Map<String, ModelOption>>(emptyMap()) }

    val provider = fields.provider
    val chosen = known[fields.model] ?: modelOptions(provider, null).firstOrNull { it.id == fields.model }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Choice("Сервис", provider.title) { pickProvider = true }

        if (provider == Provider.CUSTOM) {
            Field(
                fields.customUrl,
                { onChange(fields.copy(customUrl = it.trim())) },
                label = "Адрес сервера",
                placeholder = "http://мой-сервер:8080/v1",
                keyboardType = KeyboardType.Uri,
            )
        }

        if (provider == Provider.DECADANS && fields.apiKey.isBlank()) {
            Text(
                "Подключите ключ Декаданса: один ключ для GPT, Claude и Gemini, оплата в рублях, без подписки. " +
                    "После входа на сайт ключ создаётся в «Настройки» → «API». Это сервис автора Топора; можно выбрать и любой другой.",
                color = ToporColors.textDim,
                fontSize = 13.sp,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }

        Column {
            Field(
                fields.apiKey,
                { onChange(fields.copy(apiKey = it.trim())) },
                label = if (provider == Provider.CUSTOM) "Ключ API (если сервер его требует)" else "Ключ API",
                placeholder = "вставьте ключ",
                secret = true,
            )
            provider.keyPage?.let { page ->
                Text(
                    "Где взять ключ: открыть сайт ${provider.title.substringBefore(" (")} →",
                    color = ToporColors.accent,
                    fontSize = 14.sp,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { runCatching { uriHandler.openUri(page) } }
                        .padding(horizontal = 4.dp, vertical = 10.dp),
                )
            }
        }

        Column {
            Choice("Модель", chosen?.label ?: fields.model.ifBlank { "выберите модель" }) { pickModel = true }
            chosen?.let { modelDetails(it) }?.takeIf { it.isNotEmpty() }?.let {
                Text(it, color = ToporColors.textDim, fontSize = 13.sp, modifier = Modifier.padding(start = 4.dp, top = 6.dp))
            }
        }
    }

    if (pickProvider) {
        PickerDialog(
            title = "Сервис",
            options = Provider.entries.toList(),
            label = { "${it.title} — ${it.note}" },
            selected = provider,
            onPick = { p -> pickProvider = false; onChange(fields.withProvider(p)) },
            onDismiss = { pickProvider = false },
        )
    }
    if (pickModel) {
        ModelPicker(
            fields = fields,
            onLoaded = { list -> known = known + list.associateBy { it.id } },
            onPick = { id -> pickModel = false; onChange(fields.copy(model = id)) },
            onDismiss = { pickModel = false },
        )
    }
}

/** "самая умная · читает чеки · $4.00 за 1М токенов" */
private fun modelDetails(m: ModelOption): String = buildList {
    m.note?.let(::add)
    if (m.vision == true) add("читает чеки")
    m.pricePerMTok?.let { add(price(it)) }
    if (m.label != m.id) add(m.id)
}.joinToString(" · ")

private fun price(perMTok: Double): String = when {
    perMTok == 0.0 -> "бесплатно"
    perMTok < 0.01 -> "меньше $0.01 за 1М токенов"
    else -> String.format(Locale.US, "$%.2f за 1М токенов", perMTok)
}

private sealed interface ListState {
    data object Loading : ListState
    data object NeedKey : ListState
    data class Loaded(val models: List<ModelOption>) : ListState
    data class Failed(val reason: String) : ListState
}

/** Every chat model the service offers, recommended ones first, with search. */
@Composable
private fun ModelPicker(fields: LlmFields, onLoaded: (List<ModelOption>) -> Unit, onPick: (String) -> Unit, onDismiss: () -> Unit) {
    var query by remember { mutableStateOf("") }
    var state by remember { mutableStateOf<ListState>(ListState.Loading) }
    val listConfig = fields.listConfig

    LaunchedEffect(listConfig) {
        if (listConfig == null) {
            state = ListState.NeedKey
            return@LaunchedEffect
        }
        state = ListState.Loading
        state = when (val r = withContext(Dispatchers.IO) { LlmClient(listConfig).listModels() }) {
            is LlmResult.Ok -> ListState.Loaded(r.value).also { onLoaded(r.value) }
            is LlmResult.Fail -> ListState.Failed(r.reason)
        }
    }

    val all = modelOptions(fields.provider, (state as? ListState.Loaded)?.models)
    val q = query.trim()
    val shown = if (q.isEmpty()) all else all.filter { it.id.contains(q, ignoreCase = true) || it.label.contains(q, ignoreCase = true) }
    val offerTyped = q.isNotEmpty() && all.none { it.id == q }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier
                .padding(16.dp)
                .fillMaxWidth()
                .fillMaxHeight(0.85f)
                .clip(RoundedCornerShape(20.dp))
                // Darker than the grey search field, so the field reads as a field.
                .background(ToporColors.bg)
                .padding(16.dp),
        ) {
            Text("Модель", color = ToporColors.text, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(bottom = 12.dp))
            Field(query, { query = it }, placeholder = "поиск по названию", keyboardType = KeyboardType.Uri)
            val status = when (val s = state) {
                ListState.Loading -> "Загружаю список моделей сервиса…"
                ListState.NeedKey -> "Введите ключ — тогда покажу все модели сервиса. Пока — рекомендованные."
                is ListState.Failed -> "Не удалось загрузить список (${s.reason}). Показаны рекомендованные."
                is ListState.Loaded -> "Моделей: ${all.size}"
            }
            Text(status, color = ToporColors.textDim, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 4.dp, vertical = 10.dp))

            LazyColumn(Modifier.fillMaxWidth().weight(1f)) {
                if (offerTyped) {
                    item(key = "typed") {
                        ModelRow(title = "Использовать «$q»", details = "если модели нет в списке", selected = false) { onPick(q) }
                    }
                }
                val recommended = shown.filter { it.recommended }
                val rest = shown.filterNot { it.recommended }
                if (recommended.isNotEmpty()) {
                    item(key = "h-rec") { ListHeader("Рекомендуем") }
                    items(recommended, key = { "r-" + it.id }) { m ->
                        ModelRow(m.label, modelDetails(m), selected = m.id == fields.model) { onPick(m.id) }
                    }
                }
                if (rest.isNotEmpty()) {
                    item(key = "h-all") { ListHeader("Все модели") }
                    items(rest, key = { "a-" + it.id }) { m ->
                        ModelRow(m.label, modelDetails(m), selected = m.id == fields.model) { onPick(m.id) }
                    }
                }
                if (shown.isEmpty() && !offerTyped) {
                    item(key = "empty") { ListHeader("Ничего не нашлось") }
                }
            }
            Text(
                "Закрыть",
                color = ToporColors.textDim,
                fontSize = 16.sp,
                modifier = Modifier
                    .padding(top = 8.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onDismiss)
                    .padding(12.dp),
            )
        }
    }
}

@Composable
private fun ListHeader(text: String) {
    Text(text, color = ToporColors.textDim, fontSize = 13.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(start = 4.dp, top = 12.dp, bottom = 4.dp))
}

@Composable
private fun ModelRow(title: String, details: String, selected: Boolean, onClick: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) ToporColors.surfaceHigh else ToporColors.bg)
            .clickable(onClick = onClick)
            .heightIn(min = 52.dp)
            .padding(horizontal = 8.dp, vertical = 10.dp),
    ) {
        Text(title, color = if (selected) ToporColors.accent else ToporColors.text, fontSize = 16.sp)
        if (details.isNotEmpty()) {
            Row { Text(details, color = ToporColors.textDim, fontSize = 13.sp) }
        }
    }
}
