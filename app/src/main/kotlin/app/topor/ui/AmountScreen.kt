package app.topor.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.topor.data.repo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** How old manual rates may get before the app asks to refresh them. */
const val RATES_STALE_DAYS = 7L

/** After "Позже" the app stays quiet about old rates this long. */
const val RATES_SNOOZE_DAYS = 10L

/** The main screen: one number, three round buttons. */
@Composable
fun AmountScreen(
    vm: EntryViewModel,
    onNext: () -> Unit,
    onOpen: (String) -> Unit,
    onReceipt: (Long) -> Unit,
) {
    val context = LocalContext.current
    val repo = context.repo
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current

    val amount by vm.amountText.collectAsStateWithLifecycle()
    val currency by vm.currency.collectAsStateWithLifecycle()
    val rates by vm.rates.collectAsStateWithLifecycle()
    val ratesLoaded by vm.ratesLoaded.collectAsStateWithLifecycle()
    val added by vm.added.collectAsStateWithLifecycle()
    val ratesDate by repo.settings.ratesDate.collectAsStateWithLifecycle(null)
    val dismissed by repo.settings.bannerDismissed.collectAsStateWithLifecycle(null)
    val pending by repo.pendingReceipts.collectAsStateWithLifecycle(emptyList())
    val inbox by repo.inbox.collectAsStateWithLifecycle(emptyList())

    var menuOpen by remember { mutableStateOf(false) }
    var repeatOpen by remember { mutableStateOf(false) }
    var cameraChoice by remember { mutableStateOf(false) }
    var photoError by remember { mutableStateOf(false) }
    var shotUri by rememberSaveable { mutableStateOf<Uri?>(null) }

    fun usePhoto(uri: Uri) {
        scope.launch {
            val jpeg = withContext(Dispatchers.IO) { loadJpeg(context, uri) }
            if (jpeg == null) photoError = true else onReceipt(repo.enqueueReceipt(jpeg))
        }
    }

    val takePhoto = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val uri = shotUri
        if (ok && uri != null) usePhoto(uri)
    }
    val pickPhoto = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) usePhoto(uri)
    }

    // The "added" strip goes away by itself.
    LaunchedEffect(added) {
        if (added != null) {
            delay(6000)
            vm.added.value = null
        }
    }

    fun goNext() {
        // Settings are read from disk a moment after launch; do not guess before they are known.
        if (!vm.canGoNext || !ratesLoaded) return
        focus.clearFocus()
        if (rates == null) onOpen(Routes.SETTINGS_NEED_RATES) else onNext()
    }

    val today = LocalDate.now()
    val ratesStale = ratesDate?.let { ChronoUnit.DAYS.between(it, today) >= RATES_STALE_DAYS } ?: false
    val recentlyDismissed = dismissed?.let { ChronoUnit.DAYS.between(it, today) < RATES_SNOOZE_DAYS } ?: false

    // Rent, subscriptions and the like are written down on their day while the app is in use.
    LaunchedEffect(Unit) { repo.postDueRecurring(today) }

    Column(
        Modifier
            .fillMaxSize()
            .background(ToporColors.bg)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = 20.dp, vertical = 12.dp),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            Box {
                CircleButton(Icons.More, onClick = { menuOpen = true }, size = 52.dp, description = "Меню")
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }, containerColor = ToporColors.surfaceHigh) {
                    for ((label, route) in listOf("История" to Routes.HISTORY, "График" to Routes.CHART, "Постоянные траты" to Routes.RECURRING, "Настройки" to Routes.SETTINGS)) {
                        DropdownMenuItem(
                            text = { Text(label, color = ToporColors.text, fontSize = 16.sp) },
                            onClick = { menuOpen = false; onOpen(route) },
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(56.dp))

        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(22.dp))
                .background(ToporColors.surface)
                .padding(start = 20.dp, end = 10.dp)
                .height(92.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BasicTextField(
                value = amount,
                onValueChange = { vm.amountText.value = amountInput(it) },
                modifier = Modifier.weight(1f),
                singleLine = true,
                textStyle = TextStyle(color = ToporColors.text, fontSize = 48.sp, fontWeight = FontWeight.Light),
                cursorBrush = SolidColor(ToporColors.accent),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next),
                keyboardActions = KeyboardActions(onAny = { goNext() }),
                decorationBox = { inner ->
                    Box(contentAlignment = Alignment.CenterStart) {
                        if (amount.isEmpty()) Text("0", color = ToporColors.textDim, fontSize = 48.sp, fontWeight = FontWeight.Light)
                        inner()
                    }
                },
            )
            CurrencyToggle(
                currency,
                onClick = { vm.cycleCurrency() },
                modifier = Modifier.clip(RoundedCornerShape(16.dp)).background(ToporColors.surfaceHigh),
                boxSize = 72.dp,
                iconSize = 34.dp,
            )
        }

        Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (added != null) {
                Notice("Добавлено", action = "Отменить", onAction = { vm.undoAdded() })
            }
            if (photoError) {
                Notice("Не удалось прочитать фото", onDismiss = { photoError = false })
            }
            if (ratesLoaded && rates == null) {
                Notice("Задайте курс валют", action = "Настроить", onAction = { onOpen(Routes.SETTINGS) })
            } else if (ratesStale && !recentlyDismissed) {
                PrimaryButton("Обновить курс от ${ratesDate?.shortNumeric()}", onClick = { onOpen(Routes.SETTINGS) })
                PrimaryButton("Позже", accent = false, onClick = { scope.launch { repo.settings.dismissBanner(today) } })
            }
            if (inbox.isNotEmpty()) {
                Notice("${inbox.size} из банка", action = "Открыть", onAction = { onOpen(Routes.INBOX) })
            }
            val (read, queued) = pending.partition { it.result != null }
            if (read.isNotEmpty()) {
                Notice("Распознано чеков: ${read.size}", action = "Проверить", onAction = { onReceipt(read.first().id) })
            }
            if (queued.isNotEmpty()) {
                Notice("Чеков в очереди: ${queued.size}", action = "Открыть", onAction = { onReceipt(queued.first().id) })
            }
        }

        Spacer(Modifier.weight(1f))

        Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            CircleButton(Icons.Repeat, onClick = { focus.clearFocus(); repeatOpen = true }, description = "Повторить трату")
            CircleButton(Icons.Camera, onClick = { focus.clearFocus(); cameraChoice = true }, description = "Загрузить чек")
            CircleButton(
                Icons.Next,
                onClick = { goNext() },
                background = ToporColors.accent,
                tint = ToporColors.bg,
                enabled = parseOk(amount),
                description = "Далее",
            )
        }
    }

    if (repeatOpen) {
        RepeatSheet(vm, onDismiss = { repeatOpen = false })
    }

    if (cameraChoice) {
        ReceiptSourceDialog(
            onCamera = {
                cameraChoice = false
                val uri = newShotUri(context)
                shotUri = uri
                runCatching { takePhoto.launch(uri) }.onFailure { photoError = true }
            },
            onGallery = {
                cameraChoice = false
                runCatching {
                    pickPhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                }.onFailure { photoError = true }
            },
            onDismiss = { cameraChoice = false },
        )
    }
}

/** "Чек": two big tiles side by side, camera and gallery. */
@Composable
private fun ReceiptSourceDialog(onCamera: () -> Unit, onGallery: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ToporColors.surface,
        title = { Text("Чек", color = ToporColors.text, fontSize = 18.sp, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center) },
        text = {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                SourceTile(Icons.Camera, "Камера", onCamera, Modifier.weight(1f))
                SourceTile(Icons.Gallery, "Галерея", onGallery, Modifier.weight(1f))
            }
        },
        confirmButton = {},
    )
}

@Composable
private fun SourceTile(icon: ImageVector, label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier
            .clip(RoundedCornerShape(16.dp))
            .background(ToporColors.surfaceHigh)
            .clickable(onClick = onClick)
            .padding(vertical = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(icon, null, tint = ToporColors.text, modifier = Modifier.size(36.dp))
        Text(label, color = ToporColors.text, fontSize = 16.sp)
    }
}

private fun parseOk(text: String): Boolean = app.topor.core.domain.parseAmount(text) != null
