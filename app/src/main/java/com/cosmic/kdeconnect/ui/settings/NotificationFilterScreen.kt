package com.cosmic.kdeconnect.ui.settings

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.cosmic.kdeconnect.core.permissions.DevicePermissionsChecker
import com.cosmic.kdeconnect.core.plugins.NotificationFilterState
import com.cosmic.kdeconnect.ui.components.CosmicAccentButton
import com.cosmic.kdeconnect.ui.components.CosmicCard
import com.cosmic.kdeconnect.ui.components.CosmicStatusChip
import com.cosmic.kdeconnect.ui.theme.CosmicTheme

private data class FilterableApp(
    val packageName: String,
    val label: String,
)

@Composable
fun NotificationFilterScreen(
    filterState: NotificationFilterState,
    onSetMasterEnabled: (Boolean) -> Unit,
    onSetPackageBlocked: (packageName: String, blocked: Boolean) -> Unit,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val p = CosmicTheme.palette

    var listenerGranted by remember {
        mutableStateOf(DevicePermissionsChecker.isNotificationListenerEnabled(context))
    }
    var searchQuery by remember { mutableStateOf("") }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                listenerGranted = DevicePermissionsChecker.isNotificationListenerEnabled(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val allApps = remember(filterState.recentApps, filterState.blockedPackages) {
        val pm = context.packageManager
        val map = LinkedHashMap<String, String>()
        filterState.recentApps.forEach { (pkg, lbl) -> map[pkg] = lbl }
        val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        runCatching {
            pm.queryIntentActivities(launcherIntent, 0)
        }.getOrDefault(emptyList()).forEach { ri ->
            val pkg = ri.activityInfo?.packageName.orEmpty()
            if (pkg.isNotEmpty() && pkg != context.packageName && !map.containsKey(pkg)) {
                val label = runCatching { ri.loadLabel(pm).toString().trim() }.getOrDefault(pkg)
                map[pkg] = label.ifEmpty { pkg }
            }
        }
        filterState.blockedPackages.forEach { pkg ->
            if (!map.containsKey(pkg)) map[pkg] = pkg
        }
        map.entries
            .map { FilterableApp(it.key, it.value) }
            .sortedBy { it.label.lowercase() }
    }

    val filteredApps = remember(allApps, searchQuery) {
        val q = searchQuery.trim().lowercase()
        if (q.isEmpty()) allApps
        else allApps.filter {
            it.label.lowercase().contains(q) || it.packageName.lowercase().contains(q)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(p.bgBase)
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            IconButton(onClick = onClose) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "Geri",
                    tint = p.bgOn,
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Bildirim Filtresi",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = p.bgOn,
                )
                Text(
                    text = "PC'ye yansıtılacak uygulamaları seç",
                    style = MaterialTheme.typography.bodySmall,
                    color = p.mutedText,
                )
            }
            CosmicStatusChip(
                text = if (listenerGranted) "Bağlı" else "İzin Yok",
                dotColor = if (listenerGranted) p.success else p.warning,
            )
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (!listenerGranted) {
                item(key = "listener_warn") {
                    CosmicCard(accentHighlight = true) {
                        Text(
                            text = "Bildirim Erişimi Henüz Açık Değil",
                            style = MaterialTheme.typography.titleSmall,
                            color = p.primaryOn,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "WhatsApp, Telegram ve diğer bildirimleri COSMIC PC'ye iletip yanıtlayabilmek için Bildirim Erişimi'ni aç.",
                            style = MaterialTheme.typography.bodySmall,
                            color = p.mutedText,
                        )
                        Spacer(Modifier.height(10.dp))
                        CosmicAccentButton(
                            text = "Bildirim Erişimini Aç",
                            icon = Icons.Rounded.NotificationsActive,
                            onClick = { DevicePermissionsChecker.openNotificationListenerSettings(context) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }

            item(key = "master_toggle") {
                CosmicCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Bildirim Yansıtma",
                                style = MaterialTheme.typography.titleSmall,
                                color = p.primaryOn,
                            )
                            Text(
                                text = "Kapalıyken hiçbir uygulama bildirimi PC'ye gönderilmez",
                                style = MaterialTheme.typography.bodySmall,
                                color = p.mutedText,
                            )
                        }
                        Switch(
                            checked = filterState.enabled,
                            onCheckedChange = onSetMasterEnabled,
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = p.accentOn,
                                checkedTrackColor = p.accentBase,
                            ),
                        )
                    }
                }
            }

            item(key = "search_box") {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("Uygulama ara (ör. WhatsApp, Telegram)") },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = null,
                            tint = p.mutedText,
                        )
                    },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = p.accentBase,
                        unfocusedBorderColor = p.primaryDivider,
                        focusedTextColor = p.primaryOn,
                        unfocusedTextColor = p.primaryOn,
                        cursorColor = p.accentBase,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            items(filteredApps, key = { it.packageName }) { app ->
                val allowed = app.packageName !in filterState.blockedPackages
                CosmicCard(contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 10.dp),
                        ) {
                            Text(
                                text = app.label,
                                style = MaterialTheme.typography.titleSmall,
                                color = p.primaryOn,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = app.packageName,
                                style = MaterialTheme.typography.labelSmall,
                                color = p.mutedText,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Switch(
                            checked = allowed && filterState.enabled,
                            enabled = filterState.enabled,
                            onCheckedChange = { isChecked ->
                                onSetPackageBlocked(app.packageName, !isChecked)
                            },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = p.accentOn,
                                checkedTrackColor = p.accentBase,
                            ),
                        )
                    }
                }
            }
        }
    }
}
