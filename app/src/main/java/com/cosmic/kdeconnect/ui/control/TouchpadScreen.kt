package com.cosmic.kdeconnect.ui.control

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.automirrored.rounded.KeyboardReturn
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import com.cosmic.kdeconnect.core.plugins.RemoteInputCodec
import com.cosmic.kdeconnect.core.plugins.SpecialKey
import com.cosmic.kdeconnect.core.protocol.NetworkPacket
import com.cosmic.kdeconnect.ui.components.CosmicCard
import com.cosmic.kdeconnect.ui.components.CosmicStatusChip
import com.cosmic.kdeconnect.ui.theme.CosmicTheme
import kotlin.math.hypot

/**
 * 120Hz çoklu dokunmalı COSMIC Touchpad + canlı Sanal Klavye ekranı.
 * - 1 parmak sürükle: ivmeli fare imleci
 * - 1 parmak tık: sol tık · 2 parmak tık: sağ tık · 3 parmak tık: orta tık
 * - 2 parmak sürükle: dikey/yatay kaydırma
 * - Sürükle-bırak (Hold) kilidi + Ctrl/Alt/Shift/Super yapışkan değiştiriciler
 */
@Composable
fun TouchpadScreen(
    peerName: String,
    onSendPacket: (NetworkPacket) -> Unit,
    onClose: () -> Unit,
) {
    val p = CosmicTheme.palette
    val haptic = LocalHapticFeedback.current

    var sensitivity by remember { mutableFloatStateOf(1.25f) }
    var naturalScroll by remember { mutableStateOf(true) }
    var showSettings by remember { mutableStateOf(false) }
    var showKeyboardBar by remember { mutableStateOf(false) }
    var isHoldingLeft by remember { mutableStateOf(false) }

    // Yapışkan değiştiriciler (bir sonraki tuş basımında otomatik sıfırlanır)
    var modCtrl by remember { mutableStateOf(false) }
    var modAlt by remember { mutableStateOf(false) }
    var modShift by remember { mutableStateOf(false) }
    var modSuper by remember { mutableStateOf(false) }

    // Canlı IME klavye alanı (sentetik boşluk sentinel'i sayesinde Backspace yakalanır)
    val sentinel = "\u200B"
    var imeField by remember { mutableStateOf(TextFieldValue(sentinel, TextRange(1))) }
    val keyboardFocusRequester = remember { FocusRequester() }

    androidx.compose.runtime.LaunchedEffect(showKeyboardBar) {
        if (showKeyboardBar) {
            runCatching { keyboardFocusRequester.requestFocus() }
        }
    }

    // Touchpad görsel geri bildirimi
    var lastTouchPos by remember { mutableStateOf<Offset?>(null) }
    var gestureHint by remember { mutableStateOf("1 parmak imleç · 2 parmak kaydır & sağ tık · 3 parmak orta tık") }

    fun consumeModifiers(): QuadBool {
        val q = QuadBool(modCtrl, modAlt, modShift, modSuper)
        modCtrl = false
        modAlt = false
        modShift = false
        modSuper = false
        return q
    }

    fun sendSpecial(key: Int, forceAlt: Boolean = false, forceCtrl: Boolean = false) {
        val m = consumeModifiers()
        onSendPacket(
            RemoteInputCodec.specialKey(
                specialKey = key,
                ctrl = m.ctrl || forceCtrl,
                alt = m.alt || forceAlt,
                shift = m.shift,
                superKey = m.superKey,
            ),
        )
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
    }

    fun sendKeyText(text: String, forceCtrl: Boolean = false) {
        if (text.isEmpty()) return
        val m = consumeModifiers()
        onSendPacket(
            RemoteInputCodec.keyText(
                key = text,
                ctrl = m.ctrl || forceCtrl,
                alt = m.alt,
                shift = m.shift,
                superKey = m.superKey,
            ),
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(p.bgBase)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding(),
    ) {
        // Üst başlık
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            IconButton(onClick = {
                if (isHoldingLeft) {
                    onSendPacket(RemoteInputCodec.singleRelease())
                    isHoldingLeft = false
                }
                onClose()
            }) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "Geri",
                    tint = p.bgOn,
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Touchpad & Klavye",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = p.bgOn,
                )
                Text(
                    text = peerName,
                    style = MaterialTheme.typography.bodySmall,
                    color = p.accentBase,
                )
            }
            IconButton(onClick = {
                showKeyboardBar = !showKeyboardBar
            }) {
                Icon(
                    imageVector = Icons.Rounded.Keyboard,
                    contentDescription = "Klavye",
                    tint = if (showKeyboardBar) p.accentBase else p.mutedText,
                )
            }
            IconButton(onClick = { showSettings = !showSettings }) {
                Icon(
                    imageVector = Icons.Rounded.Tune,
                    contentDescription = "Hassasiyet",
                    tint = if (showSettings) p.accentBase else p.mutedText,
                )
            }
        }

        // Ayarlar çekmecesi (Hassasiyet + Doğal Kaydırma)
        if (showSettings) {
            Box(modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp)) {
                CosmicCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "İmleç Hassasiyeti: ${"%.2f".format(sensitivity)}x",
                            style = MaterialTheme.typography.labelLarge,
                            color = p.primaryOn,
                        )
                        CosmicStatusChip(text = "120Hz", dotColor = p.accentBase)
                    }
                    Slider(
                        value = sensitivity,
                        onValueChange = { sensitivity = it },
                        valueRange = 0.5f..2.5f,
                        colors = SliderDefaults.colors(
                            thumbColor = p.accentBase,
                            activeTrackColor = p.accentBase,
                        ),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Doğal 2 Parmak Kaydırma",
                            style = MaterialTheme.typography.bodySmall,
                            color = p.primaryOn,
                        )
                        Switch(
                            checked = naturalScroll,
                            onCheckedChange = { naturalScroll = it },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = p.accentOn,
                                checkedTrackColor = p.accentBase,
                            ),
                        )
                    }
                }
            }
        }

        // Yapışkan Değiştiriciler + Özel Tuş Şeridi
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 14.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            KeyChip("Ctrl", active = modCtrl) { modCtrl = !modCtrl }
            KeyChip("Alt", active = modAlt) { modAlt = !modAlt }
            KeyChip("Shift", active = modShift) { modShift = !modShift }
            KeyChip("Super", active = modSuper) { modSuper = !modSuper }
            KeyChip("Esc") { sendSpecial(SpecialKey.ESCAPE) }
            KeyChip("Tab") { sendSpecial(SpecialKey.TAB) }
            KeyChip("Alt+Tab") { sendSpecial(SpecialKey.TAB, forceAlt = true) }
            KeyChip("COSMIC") { sendSpecial(SpecialKey.SUPER) }
            KeyChip("←") { sendSpecial(SpecialKey.LEFT) }
            KeyChip("↑") { sendSpecial(SpecialKey.UP) }
            KeyChip("↓") { sendSpecial(SpecialKey.DOWN) }
            KeyChip("→") { sendSpecial(SpecialKey.RIGHT) }
            KeyChip("Ctrl+C") { sendKeyText("c", forceCtrl = true) }
            KeyChip("Ctrl+V") { sendKeyText("v", forceCtrl = true) }
            KeyChip("Del") { sendSpecial(SpecialKey.DELETE) }
            KeyChip("PgUp") { sendSpecial(SpecialKey.PAGE_UP) }
            KeyChip("PgDn") { sendSpecial(SpecialKey.PAGE_DOWN) }
            KeyChip("F5") { sendSpecial(SpecialKey.F5) }
            KeyChip("F11") { sendSpecial(SpecialKey.F11) }
        }

        // Canlı Klavye Giriş Çubuğu
        if (showKeyboardBar) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 6.dp)
                    .clip(RoundedCornerShape(p.radiusM))
                    .background(p.primaryBase)
                    .border(1.5.dp, p.accentBase, RoundedCornerShape(p.radiusM))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(modifier = Modifier.weight(1f)) {
                    BasicTextField(
                        value = imeField,
                        onValueChange = { next ->
                            val raw = next.text
                            when {
                                raw.isEmpty() -> {
                                    // Kullanıcı Backspace'e bastı
                                    sendSpecial(SpecialKey.BACKSPACE)
                                    imeField = TextFieldValue(sentinel, TextRange(1))
                                }
                                raw.length > sentinel.length -> {
                                    val typed = raw.replace(sentinel, "")
                                    if (typed.isNotEmpty()) {
                                        if (typed == "\n") {
                                            sendSpecial(SpecialKey.ENTER)
                                        } else {
                                            sendKeyText(typed)
                                        }
                                    }
                                    imeField = TextFieldValue(sentinel, TextRange(1))
                                }
                                else -> {
                                    imeField = TextFieldValue(sentinel, TextRange(1))
                                }
                            }
                        },
                        textStyle = MaterialTheme.typography.bodyMedium.copy(color = p.primaryOn),
                        cursorBrush = SolidColor(p.accentBase),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(
                            onSend = { sendSpecial(SpecialKey.ENTER) },
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(keyboardFocusRequester),
                    )
                    Text(
                        text = "PC'ye canlı yaz (Türkçe/Unicode destekli)...",
                        style = MaterialTheme.typography.bodySmall,
                        color = p.mutedText,
                    )
                }
                IconButton(
                    onClick = { sendSpecial(SpecialKey.BACKSPACE) },
                    modifier = Modifier.size(34.dp),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.Backspace,
                        contentDescription = "Sil",
                        tint = p.primaryOn,
                        modifier = Modifier.size(18.dp),
                    )
                }
                IconButton(
                    onClick = { sendSpecial(SpecialKey.ENTER) },
                    modifier = Modifier.size(34.dp),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.KeyboardReturn,
                        contentDescription = "Enter",
                        tint = p.accentBase,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }

        // 120Hz Çoklu Dokunmalı Touchpad Yüzeyi
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(horizontal = 14.dp, vertical = 6.dp)
                .clip(RoundedCornerShape(p.radiusL))
                .background(p.primaryBase)
                .border(
                    width = if (isHoldingLeft) 2.dp else 1.dp,
                    color = if (isHoldingLeft) p.accentBase else p.primaryDivider,
                    shape = RoundedCornerShape(p.radiusL),
                )
                .pointerInput(sensitivity, naturalScroll) {
                    awaitPointerEventScope {
                        while (true) {
                            val downEvent = awaitPointerEvent()
                            val firstDown = downEvent.changes.firstOrNull { it.pressed } ?: continue
                            val downTimeMs = System.currentTimeMillis()
                            var maxPointers = downEvent.changes.count { it.pressed }
                            var totalMovePx = 0f
                            var scrollAccumY = 0f
                            var scrollAccumX = 0f
                            lastTouchPos = firstDown.position

                            while (true) {
                                val event = awaitPointerEvent()
                                val active = event.changes.filter { it.pressed }
                                if (active.size > maxPointers) maxPointers = active.size

                                if (active.isEmpty()) {
                                    // Tüm parmaklar kalktı -> dokunuş mu kontrol et
                                    lastTouchPos = null
                                    val elapsed = System.currentTimeMillis() - downTimeMs
                                    if (elapsed < 240L && totalMovePx < 22f) {
                                        when (maxPointers) {
                                            1 -> {
                                                onSendPacket(RemoteInputCodec.singleClick())
                                                gestureHint = "Sol tık"
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            }
                                            2 -> {
                                                onSendPacket(RemoteInputCodec.rightClick())
                                                gestureHint = "Sağ tık (2 parmak)"
                                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                            }
                                            else -> {
                                                onSendPacket(RemoteInputCodec.middleClick())
                                                gestureHint = "Orta tık (3 parmak)"
                                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                            }
                                        }
                                    }
                                    break
                                }

                                if (active.size == 1 && maxPointers == 1) {
                                    val ch = active.first()
                                    val delta = ch.position - ch.previousPosition
                                    lastTouchPos = ch.position
                                    if (delta != Offset.Zero) {
                                        totalMovePx += hypot(delta.x, delta.y)
                                        val (dx, dy) = RemoteInputCodec.applyPointerAcceleration(
                                            delta.x,
                                            delta.y,
                                            sensitivity,
                                        )
                                        if (dx != 0.0 || dy != 0.0) {
                                            onSendPacket(RemoteInputCodec.pointerMove(dx, dy))
                                        }
                                        ch.consume()
                                    }
                                } else if (active.size >= 2) {
                                    val avgDeltaX = active.map { it.position.x - it.previousPosition.x }.average().toFloat()
                                    val avgDeltaY = active.map { it.position.y - it.previousPosition.y }.average().toFloat()
                                    lastTouchPos = active.first().position
                                    val stepDist = hypot(avgDeltaX, avgDeltaY)
                                    if (stepDist > 0.2f) {
                                        totalMovePx += stepDist
                                        val dir = if (naturalScroll) 1f else -1f
                                        scrollAccumX += avgDeltaX * dir
                                        scrollAccumY += avgDeltaY * dir
                                        if (kotlin.math.abs(scrollAccumY) >= 8f || kotlin.math.abs(scrollAccumX) >= 12f) {
                                            onSendPacket(
                                                RemoteInputCodec.scroll(
                                                    dx = (scrollAccumX * 0.45).toDouble(),
                                                    dy = (scrollAccumY * 0.65).toDouble(),
                                                ),
                                            )
                                            gestureHint = "2 parmak kaydırma"
                                            scrollAccumX = 0f
                                            scrollAccumY = 0f
                                        }
                                        active.forEach { it.consume() }
                                    }
                                }
                            }
                        }
                    }
                },
        ) {
            // İnce nokta ızgara + canlı dokunma halesi
            Canvas(modifier = Modifier.fillMaxSize()) {
                val step = 36.dp.toPx()
                val dotColor = p.primaryDivider.copy(alpha = 0.5f)
                var y = step
                while (y < size.height) {
                    var x = step
                    while (x < size.width) {
                        drawCircle(color = dotColor, radius = 1.6f, center = Offset(x, y))
                        x += step
                    }
                    y += step
                }
                lastTouchPos?.let { pos ->
                    drawCircle(
                        color = p.accentBase.copy(alpha = 0.22f),
                        radius = 42.dp.toPx(),
                        center = pos,
                    )
                    drawCircle(
                        color = p.accentBase.copy(alpha = 0.75f),
                        radius = 10.dp.toPx(),
                        center = pos,
                    )
                }
            }

            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(14.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(
                    imageVector = Icons.Rounded.TouchApp,
                    contentDescription = null,
                    tint = p.mutedText.copy(alpha = 0.55f),
                    modifier = Modifier.size(22.dp),
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = if (isHoldingLeft) "Sürükle-Bırak Kilidi AKTİF (sol tuş basılı)" else gestureHint,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (isHoldingLeft) p.accentBase else p.mutedText,
                )
            }
        }

        // Fiziksel Sol / Orta / Sürükle / Sağ Tık Çubuğu
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            MouseButtonPad(
                label = "Sol Tık",
                highlighted = false,
                onClick = {
                    onSendPacket(RemoteInputCodec.singleClick())
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                },
                modifier = Modifier.weight(1.25f),
            )
            MouseButtonPad(
                label = "Orta",
                highlighted = false,
                onClick = {
                    onSendPacket(RemoteInputCodec.middleClick())
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                },
                modifier = Modifier.weight(0.75f),
            )
            MouseButtonPad(
                label = if (isHoldingLeft) "Bırak" else "Sürükle",
                highlighted = isHoldingLeft,
                onClick = {
                    isHoldingLeft = !isHoldingLeft
                    onSendPacket(
                        if (isHoldingLeft) RemoteInputCodec.singleHold()
                        else RemoteInputCodec.singleRelease(),
                    )
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                },
                modifier = Modifier.weight(0.95f),
            )
            MouseButtonPad(
                label = "Sağ Tık",
                highlighted = false,
                onClick = {
                    onSendPacket(RemoteInputCodec.rightClick())
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                },
                modifier = Modifier.weight(1.25f),
            )
        }
    }
}

@Composable
private fun KeyChip(
    label: String,
    active: Boolean = false,
    onClick: () -> Unit,
) {
    val p = CosmicTheme.palette
    val shape = RoundedCornerShape(p.radiusS)
    Text(
        text = label,
        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
        color = if (active) p.accentOn else p.primaryOn,
        modifier = Modifier
            .clip(shape)
            .background(if (active) p.accentBase else p.secondaryBase)
            .border(1.dp, if (active) p.accentBase else p.primaryDivider, shape)
            .clickable { onClick() }
            .padding(horizontal = 11.dp, vertical = 7.dp),
    )
}

@Composable
private fun MouseButtonPad(
    label: String,
    highlighted: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = CosmicTheme.palette
    val shape = RoundedCornerShape(p.radiusM)
    Box(
        modifier = modifier
            .height(52.dp)
            .clip(shape)
            .background(if (highlighted) p.accentBase else p.secondaryBase)
            .border(1.dp, if (highlighted) p.accentBase else p.primaryDivider, shape)
            .clickable { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
            color = if (highlighted) p.accentOn else p.primaryOn,
            maxLines = 1,
        )
    }
}

private data class QuadBool(
    val ctrl: Boolean,
    val alt: Boolean,
    val shift: Boolean,
    val superKey: Boolean,
)
