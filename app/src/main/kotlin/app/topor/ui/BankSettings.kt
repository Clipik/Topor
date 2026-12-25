package app.topor.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.topor.bank.BankAccess
import app.topor.data.repo
import kotlinx.coroutines.launch

/** Bank pushes and SMS: what is on, how to turn it on, and which shops are added without asking. */
@Composable
fun BankSettingsSection() {
    val context = LocalContext.current
    val repo = context.repo
    val scope = rememberCoroutineScope()
    val auto by repo.autoMerchants.collectAsStateWithLifecycle(emptySet())

    var push by remember { mutableStateOf(BankAccess.pushEnabled(context)) }
    var sms by remember { mutableStateOf(BankAccess.smsEnabled(context)) }
    // The user turns access on in system settings and comes back; read it again then.
    LifecycleResumeEffect(Unit) {
        push = BankAccess.pushEnabled(context)
        sms = BankAccess.smsEnabled(context)
        onPauseOrDispose { }
    }

    val askSms = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) BankAccess.setSmsEnabled(context, true)
        sms = BankAccess.smsEnabled(context)
    }

    fun setSms(on: Boolean) {
        if (!on) {
            BankAccess.setSmsEnabled(context, false)
        } else if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECEIVE_SMS) == PackageManager.PERMISSION_GRANTED) {
            BankAccess.setSmsEnabled(context, true)
        } else {
            askSms.launch(Manifest.permission.RECEIVE_SMS)
            return
        }
        sms = BankAccess.smsEnabled(context)
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            "Траты из пушей и SMS банков попадают во «Входящие». Приложение читает уведомления только банков; " +
                "тексты остаются на телефоне. Если подключена модель, ей уходят названия незнакомых магазинов и имена получателей " +
                "переводов, а текст целиком — лишь когда встроенные правила его не поняли.",
            color = ToporColors.textDim,
            fontSize = 13.sp,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
        Choice("Пуши банков", if (push) "включено" else "выключено") { BankAccess.openPushSettings(context) }
        SwitchRow("SMS банков", sms, ::setSms)
        Text(
            "Если Android не даёт включить: Настройки → Приложения → Топор → ⋮ → Разрешить ограниченные настройки, " +
                "потом вернитесь сюда.",
            color = ToporColors.textDim,
            fontSize = 13.sp,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
        PrimaryButton("Сведения о приложении", accent = false, onClick = { BankAccess.openAppDetails(context) })
        if (auto.isNotEmpty()) {
            Text("Добавляются без подтверждения", color = ToporColors.textDim, fontSize = 13.sp, modifier = Modifier.padding(start = 4.dp, top = 6.dp))
            for (key in auto) {
                Notice(key, onDismiss = { scope.launch { repo.setAutoMerchant(key, false) } }, dismissDescription = "Убрать $key")
            }
        }
    }
}

@Composable
private fun SwitchRow(label: String, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(ToporColors.surface)
            .clickable { onChange(!on) }
            .heightIn(min = 56.dp)
            .padding(start = 16.dp, end = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = if (on) ToporColors.text else ToporColors.textDim, fontSize = 16.sp, modifier = Modifier.weight(1f))
        Switch(
            checked = on,
            onCheckedChange = onChange,
            modifier = Modifier.semantics { contentDescription = label },
            colors = SwitchDefaults.colors(
                checkedThumbColor = ToporColors.bg,
                checkedTrackColor = ToporColors.accent,
                uncheckedThumbColor = ToporColors.textDim,
                uncheckedTrackColor = ToporColors.surfaceHigh,
                uncheckedBorderColor = ToporColors.surfaceHigh,
            ),
        )
    }
}
