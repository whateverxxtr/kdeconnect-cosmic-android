package com.cosmic.kdeconnect.ui.dashboard

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cosmic.kdeconnect.core.crypto.CertificateUtils
import com.cosmic.kdeconnect.core.network.PairingRequest
import com.cosmic.kdeconnect.core.protocol.NetworkPacket
import com.cosmic.kdeconnect.core.qr.CosmicQrParser
import com.cosmic.kdeconnect.core.qr.CosmicQrResult
import com.cosmic.kdeconnect.ui.components.CosmicAccentButton
import com.cosmic.kdeconnect.ui.components.CosmicDangerButton
import com.cosmic.kdeconnect.ui.components.CosmicSecondaryButton
import com.cosmic.kdeconnect.ui.theme.CosmicTheme

@Composable
fun ManualHostDialog(
    initialValue: String = "",
    onDismiss: () -> Unit,
    onConnect: (address: String, autoPair: Boolean) -> Unit,
) {
    val p = CosmicTheme.palette
    var input by remember(initialValue) { mutableStateOf(initialValue) }
    var autoPair by remember { mutableStateOf(true) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    fun submit() {
        when (val parsed = CosmicQrParser.parse(input)) {
            is CosmicQrResult.ConnectTarget -> {
                onConnect(parsed.formattedAddress, autoPair)
            }
            is CosmicQrResult.WebShareUrl -> {
                onConnect(parsed.host, autoPair)
            }
            is CosmicQrResult.Unsupported -> {
                errorMsg = "Geçerli bir LAN IP (192.168.x.x), Tailscale IP (100.x.x.x) veya host:port gir."
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = p.primaryBase,
        titleContentColor = p.primaryOn,
        textContentColor = p.primaryOn,
        shape = RoundedCornerShape(p.radiusM),
        title = {
            Text(
                text = "Manuel IP / Tailscale Ekle",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "CachyOS / COSMIC PC yerel IP veya Tailscale adresini gir (port varsayılan 1716).",
                    style = MaterialTheme.typography.bodySmall,
                    color = p.mutedText,
                )
                OutlinedTextField(
                    value = input,
                    onValueChange = {
                        input = it
                        errorMsg = null
                    },
                    placeholder = { Text("192.168.1.42 veya 100.x.x.x") },
                    singleLine = true,
                    isError = errorMsg != null,
                    supportingText = errorMsg?.let { err -> { Text(err, color = p.destructive) } },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { submit() }),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = p.accentBase,
                        unfocusedBorderColor = p.primaryDivider,
                        focusedTextColor = p.primaryOn,
                        unfocusedTextColor = p.primaryOn,
                        cursorColor = p.accentBase,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Checkbox(
                        checked = autoPair,
                        onCheckedChange = { autoPair = it },
                        colors = CheckboxDefaults.colors(
                            checkedColor = p.accentBase,
                            checkmarkColor = p.accentOn,
                        ),
                    )
                    Text(
                        text = "Bağlanınca otomatik eşleştirme iste",
                        style = MaterialTheme.typography.bodySmall,
                        color = p.primaryOn,
                    )
                }
            }
        },
        confirmButton = {
            CosmicAccentButton(
                text = "Bağlan",
                icon = Icons.Rounded.Link,
                onClick = ::submit,
            )
        },
        dismissButton = {
            CosmicSecondaryButton(
                text = "İptal",
                onClick = onDismiss,
            )
        },
    )
}

@Composable
fun PairingVerificationDialog(
    request: PairingRequest,
    onAccept: () -> Unit,
    onReject: () -> Unit,
    onDismiss: () -> Unit,
) {
    val p = CosmicTheme.palette
    val formattedCode = request.verificationKey?.let { key ->
        if (key.length == 8) "${key.substring(0, 4)} · ${key.substring(4)}" else key
    } ?: "Protokol v7"

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = p.primaryBase,
        titleContentColor = p.primaryOn,
        textContentColor = p.primaryOn,
        shape = RoundedCornerShape(p.radiusM),
        icon = {
            Icon(
                imageVector = Icons.Rounded.Security,
                contentDescription = null,
                tint = p.accentBase,
                modifier = Modifier.size(30.dp),
            )
        },
        title = {
            Text(
                text = "${request.deviceName} Eşleşmek İstiyor",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                textAlign = TextAlign.Center,
            )
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "Aşağıdaki KDE Connect v8 doğrulama kodunun PC ekranındaki kodla aynı olduğundan emin ol:",
                    style = MaterialTheme.typography.bodySmall,
                    color = p.mutedText,
                    textAlign = TextAlign.Center,
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(p.radiusS))
                        .background(p.secondaryBase)
                        .border(1.5.dp, p.accentBase, RoundedCornerShape(p.radiusS))
                        .padding(vertical = 14.dp, horizontal = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = formattedCode,
                        style = MaterialTheme.typography.headlineSmall.copy(
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = 2.sp,
                        ),
                        color = p.accentBase,
                    )
                }
                Text(
                    text = "IP: ${request.host}\nSHA-256: ${CertificateUtils.shortFingerprint(request.fingerprint)}",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                    color = p.mutedText,
                    textAlign = TextAlign.Center,
                )
            }
        },
        confirmButton = {
            CosmicAccentButton(
                text = "Onayla ve Eşleştir",
                icon = Icons.Rounded.Check,
                onClick = onAccept,
            )
        },
        dismissButton = {
            CosmicDangerButton(
                text = "Reddet",
                icon = Icons.Rounded.Close,
                onClick = onReject,
            )
        },
    )
}

@Composable
fun QrWebUrlDialog(
    result: CosmicQrResult.WebShareUrl,
    onOpenInBrowser: () -> Unit,
    onConnectKde: () -> Unit,
    onDismiss: () -> Unit,
) {
    val p = CosmicTheme.palette
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = p.primaryBase,
        titleContentColor = p.primaryOn,
        textContentColor = p.primaryOn,
        shape = RoundedCornerShape(p.radiusM),
        title = {
            Text(
                text = "Paylaşım / Web Bağlantısı Algılandı",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Bu QR kod bir HTTP bağlantısı içeriyor (ör. COSMIC Misafir Paylaşımı):",
                    style = MaterialTheme.typography.bodySmall,
                    color = p.mutedText,
                )
                Text(
                    text = result.url,
                    style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace),
                    color = p.accentBase,
                )
                Spacer(Modifier.height(4.dp))
                CosmicAccentButton(
                    text = "Tarayıcıda Aç",
                    icon = Icons.AutoMirrored.Rounded.OpenInNew,
                    onClick = onOpenInBrowser,
                    modifier = Modifier.fillMaxWidth(),
                )
                CosmicSecondaryButton(
                    text = "${result.host} ile KDE Connect Bağlan",
                    icon = Icons.Rounded.Link,
                    onClick = onConnectKde,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {},
        dismissButton = {
            CosmicSecondaryButton(text = "Kapat", onClick = onDismiss)
        },
    )
}

@Composable
fun DeviceNameDialog(
    currentName: String,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
) {
    val p = CosmicTheme.palette
    var text by remember(currentName) { mutableStateOf(currentName) }
    val sanitizedPreview = NetworkPacket.sanitizeDeviceName(text)

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = p.primaryBase,
        titleContentColor = p.primaryOn,
        textContentColor = p.primaryOn,
        shape = RoundedCornerShape(p.radiusM),
        title = {
            Text(
                text = "Telefon Adını Düzenle",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Bu ad CachyOS / COSMIC masaüstünde cihaz listesinde görünür.",
                    style = MaterialTheme.typography.bodySmall,
                    color = p.mutedText,
                )
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it.take(32) },
                    singleLine = true,
                    placeholder = { Text("Galaxy S22 Ultra") },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = p.accentBase,
                        unfocusedBorderColor = p.primaryDivider,
                        focusedTextColor = p.primaryOn,
                        unfocusedTextColor = p.primaryOn,
                        cursorColor = p.accentBase,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    text = "Ağda görünecek ad: $sanitizedPreview",
                    style = MaterialTheme.typography.labelSmall,
                    color = p.accentBase,
                )
            }
        },
        confirmButton = {
            CosmicAccentButton(
                text = "Kaydet",
                icon = Icons.Rounded.Check,
                onClick = { onSave(sanitizedPreview) },
            )
        },
        dismissButton = {
            CosmicSecondaryButton(text = "İptal", onClick = onDismiss)
        },
    )
}
