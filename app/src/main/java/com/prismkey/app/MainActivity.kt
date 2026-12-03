package com.prismkey.app

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.prismkey.app.data.KeyTheme
import com.prismkey.app.data.KeyboardSettings
import com.prismkey.app.data.PrefsManager
import com.prismkey.app.ui.PrismKeyUI
import kotlin.math.roundToInt

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = PrefsManager(this)

        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Color(0xFF7F5AF0),
                    background = Color(0xFF0F0F13),
                    surface = Color(0xFF1A1922)
                )
            ) {
                SettingsScreen(
                    prefs = prefs,
                    onEnableKeyboard = {
                        startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
                    },
                    onSelectKeyboard = {
                        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
                        imm.showInputMethodPicker()
                    }
                )
            }
        }
    }
}

private val CardColor = Color(0xFF1A1922)

@Composable
private fun SettingsScreen(
    prefs: PrefsManager,
    onEnableKeyboard: () -> Unit,
    onSelectKeyboard: () -> Unit
) {
    var apiKey by remember { mutableStateOf(prefs.geminiApiKey) }
    var autoZawgyi by remember { mutableStateOf(prefs.autoZawgyiFix) }
    var kb by remember { mutableStateOf(prefs.loadKeyboardSettings()) }
    var snippets by remember { mutableStateOf(prefs.getSnippets()) }
    var newTrigger by remember { mutableStateOf("") }
    var newContent by remember { mutableStateOf("") }
    var testText by remember { mutableStateOf("") }
    var savedBanner by remember { mutableStateOf(false) }

    // Every change is saved immediately and the real keyboard picks it up live.
    fun update(new: KeyboardSettings) {
        kb = new
        prefs.saveKeyboardSettings(new)
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF0F0F13))
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Image(
                    painter = painterResource(R.drawable.prismkey_logo),
                    contentDescription = "PrismKey",
                    modifier = Modifier.size(60.dp)
                )
                Column {
                    Text("PrismKey", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                    Text(
                        "Floating Glassmorphism • AI • EN/မြန်မာ",
                        color = Color(0xFFA1A1AA),
                        fontSize = 13.sp
                    )
                }
            }
        }

        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = onEnableKeyboard,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(14.dp)
                ) { Text("1. Enable Keyboard", fontSize = 13.sp) }
                OutlinedButton(
                    onClick = onSelectKeyboard,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(14.dp)
                ) { Text("2. Select Keyboard", fontSize = 13.sp, color = Color.White) }
            }
        }

        item {
            OutlinedTextField(
                value = testText,
                onValueChange = { testText = it },
                label = { Text("ဒီမှာ စမ်းရိုက်ကြည့်ပါ (ဥပမာ: 15000*3= သို့မဟုတ် /kpay )") },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp)
            )
        }

        // ---------------- LIVE PREVIEW ----------------
        item {
            SectionCard("Live Preview (ပြင်သမျှ ချက်ချင်းပြောင်းပါမည်)") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(
                            Brush.linearGradient(
                                listOf(Color(0xFF3B3A4A), Color(0xFF8A7566), Color(0xFF2D3A45))
                            )
                        )
                        .padding(vertical = 12.dp)
                ) {
                    PrismKeyUI(
                        settings = kb,
                        previewText = "",
                        translatedPreview = null,
                        isAiLoading = false,
                        enToMm = true,
                        suggestions = emptyList(),
                        clipboardHistory = prefs.getClipboardHistory(),
                        quickNotes = prefs.getQuickNotes(),
                        snippets = snippets,
                        onKeyPress = {},
                        onBackspace = {},
                        onDeleteWord = {},
                        onEnter = {},
                        onSpace = {},
                        onMoveCursor = {},
                        onToggleTranslateDir = {},
                        onTranslateTrigger = {},
                        onApplyTranslated = {},
                        onAiRewrite = {},
                        onPasteText = {},
                        onClearClipboard = {},
                        onAddQuickNote = {},
                        onDeleteQuickNote = {},
                        onFixZawgyi = {},
                        onVoice = {},
                        onPositionChange = { update(kb.copy(posX = it)) },
                        onOpenSettings = {}
                    )
                }
            }
        }

        // ---------------- SIZE ----------------
        item {
            SectionCard("Keyboard Size (အရွယ်အစား)") {
                ChipRow(
                    label = "Quick size",
                    options = listOf("Compact", "Default", "Large"),
                    selected = when {
                        kb.keyHeightPct <= 92 -> 0
                        kb.keyHeightPct >= 125 -> 2
                        else -> 1
                    },
                    onSelect = { i ->
                        update(
                            when (i) {
                                0 -> kb.copy(keyHeightPct = 90, keyGapDp = 4, fontScalePct = 95)
                                2 -> kb.copy(keyHeightPct = 135, keyGapDp = 6, fontScalePct = 115)
                                else -> kb.copy(keyHeightPct = 100, keyGapDp = 5, fontScalePct = 100)
                            }
                        )
                    }
                )
                SliderRow("Keyboard width (အကျယ်)", "${kb.widthPct}%", kb.widthPct, 70, 100) {
                    update(kb.copy(widthPct = it))
                }
                SliderRow("Key height (ခလုတ်အမြင့်)", "${kb.keyHeightPct}%", kb.keyHeightPct, 80, 170) {
                    update(kb.copy(keyHeightPct = it))
                }
                SliderRow("Key spacing (ခလုတ်ကြား)", "${kb.keyGapDp} dp", kb.keyGapDp, 2, 12) {
                    update(kb.copy(keyGapDp = it))
                }
                SliderRow("Key roundness (ဝိုင်းမှု)", "${kb.roundnessPct}%", kb.roundnessPct, 0, 100) {
                    update(kb.copy(roundnessPct = it))
                }
                SliderRow("Key text size (စာလုံးအရွယ်)", "${kb.fontScalePct}%", kb.fontScalePct, 80, 140) {
                    update(kb.copy(fontScalePct = it))
                }
            }
        }

        // ---------------- POSITION ----------------
        item {
            SectionCard("Position (နေရာ)") {
                ChipRow(
                    label = "One-handed mode",
                    options = listOf("Left", "Center", "Right"),
                    selected = when {
                        kb.posX <= -0.5f -> 0
                        kb.posX >= 0.5f -> 2
                        else -> 1
                    },
                    onSelect = { i ->
                        val narrow = if (i == 1) kb.widthPct else kb.widthPct.coerceAtMost(80)
                        update(kb.copy(posX = (i - 1).toFloat(), widthPct = narrow))
                    }
                )
                SliderRow(
                    "Horizontal position (ဘယ် ↔ ညာ)",
                    "${(kb.posX * 100).roundToInt()}",
                    (kb.posX * 100).roundToInt(), -100, 100
                ) { update(kb.copy(posX = it / 100f)) }
                SliderRow("Bottom margin (အောက်ခြေအကွာ)", "${kb.bottomMarginDp} dp", kb.bottomMarginDp, 0, 64) {
                    update(kb.copy(bottomMarginDp = it))
                }
                Text(
                    "Tip: keyboard အောက်က drag handle (— ) ကို ဘယ်ညာ ဆွဲ၍လည်း နေရာရွှေ့နိုင်ပါတယ် (width 100% အောက်ကျမှ ရွှေ့လို့ရပါမယ်)။",
                    color = Color(0xFFA1A1AA),
                    fontSize = 11.sp
                )
            }
        }

        // ---------------- APPEARANCE ----------------
        item {
            SectionCard("Appearance (ပုံစံ)") {
                ChipRow(
                    label = "Glass theme",
                    options = listOf("Smoke", "Light", "Night"),
                    selected = kb.theme.ordinal,
                    onSelect = { update(kb.copy(theme = KeyTheme.values()[it])) }
                )
                SliderRow("Glass opacity (ဖန်အလင်းပိတ်မှု)", "${kb.glassOpacityPct}%", kb.glassOpacityPct, 30, 100) {
                    update(kb.copy(glassOpacityPct = it))
                }
                SliderRow("Glass blur (နောက်ခံ blur)", if (kb.blurRadius == 0) "Off" else "${kb.blurRadius}%", kb.blurRadius, 0, 100) {
                    update(kb.copy(blurRadius = it))
                }
                Text(
                    "Blur က Android 12+ မှာပဲ အလုပ်လုပ်ပါတယ်။ ဖုန်းရဲ့ Battery saver ဖွင့်ထားရင်/ဖုန်းက မထောက်ပံ့ရင် မပေါ်ပါဘူး။ (ဒီ preview ထဲမှာ မမြင်ရပါ၊ တကယ့် keyboard မှာပဲ မြင်ရပါမယ်)",
                    color = Color(0xFFA1A1AA),
                    fontSize = 11.sp
                )
                ToggleRow("Floating Glass Style", kb.floatingMode) { update(kb.copy(floatingMode = it)) }
                ToggleRow("Show suggestion chips row", kb.showSuggestions) { update(kb.copy(showSuggestions = it)) }
                ToggleRow("Show shortcut row (Clipboard / Notes / AI / GIF)", kb.showShortcuts) {
                    update(kb.copy(showShortcuts = it))
                }
                ToggleRow("Show drag handle", kb.showHandle) { update(kb.copy(showHandle = it)) }
            }
        }

        // ---------------- FEEDBACK ----------------
        item {
            SectionCard("Feedback & Typing") {
                ToggleRow("Haptic key vibration", kb.hapticEnabled) { update(kb.copy(hapticEnabled = it)) }
                if (kb.hapticEnabled) {
                    SliderRow("Vibration strength (ကြာချိန်)", "${kb.hapticMs} ms", kb.hapticMs, 5, 40) {
                        update(kb.copy(hapticMs = it))
                    }
                }
                ToggleRow("Key click sound", kb.soundEnabled) { update(kb.copy(soundEnabled = it)) }
                ToggleRow("Auto Zawgyi → Unicode", autoZawgyi) {
                    autoZawgyi = it
                    prefs.autoZawgyiFix = it
                }
                OutlinedButton(
                    onClick = {
                        val d = KeyboardSettings()
                        update(
                            kb.copy(
                                widthPct = d.widthPct, keyHeightPct = d.keyHeightPct, keyGapDp = d.keyGapDp,
                                roundnessPct = d.roundnessPct, fontScalePct = d.fontScalePct,
                                bottomMarginDp = d.bottomMarginDp, posX = d.posX, theme = d.theme,
                                glassOpacityPct = d.glassOpacityPct, blurRadius = d.blurRadius,
                                showSuggestions = d.showSuggestions, showShortcuts = d.showShortcuts,
                                showHandle = d.showHandle, floatingMode = d.floatingMode
                            )
                        )
                    },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Reset layout & look to default", color = Color.White) }
            }
        }

        // ---------------- AI ----------------
        item {
            SectionCard("AI Features (Gemini API Key)") {
                Text(
                    "Inline Live Translator နဲ့ AI Rewrite သုံးဖို့ Gemini API Key ထည့်ပါ။",
                    color = Color(0xFFA1A1AA),
                    fontSize = 12.sp
                )
                OutlinedTextField(
                    value = apiKey,
                    onValueChange = { apiKey = it; savedBanner = false },
                    placeholder = { Text("AIzaSy...") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                )
                Button(
                    onClick = {
                        prefs.geminiApiKey = apiKey
                        savedBanner = true
                    },
                    shape = RoundedCornerShape(12.dp)
                ) { Text(if (savedBanner) "Saved ✓" else "Save API Key") }
            }
        }

        // ---------------- SNIPPETS ----------------
        item {
            SectionCard("Smart Snippets (Shortcuts)") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = newTrigger,
                        onValueChange = { newTrigger = it },
                        placeholder = { Text("/kpay") },
                        singleLine = true,
                        modifier = Modifier.weight(0.38f),
                        shape = RoundedCornerShape(12.dp)
                    )
                    OutlinedTextField(
                        value = newContent,
                        onValueChange = { newContent = it },
                        placeholder = { Text("အစားထိုးမည့်စာ...") },
                        singleLine = true,
                        modifier = Modifier.weight(0.62f),
                        shape = RoundedCornerShape(12.dp)
                    )
                }
                Button(
                    onClick = {
                        prefs.addSnippet(newTrigger, newContent)
                        snippets = prefs.getSnippets()
                        newTrigger = ""
                        newContent = ""
                    },
                    shape = RoundedCornerShape(12.dp)
                ) { Text("+ Add Snippet") }
            }
        }

        items(snippets) { item ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(CardColor)
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(item.trigger, color = Color(0xFFA78BFA), fontWeight = FontWeight.Bold, fontSize = 13.sp)
                Spacer(Modifier.width(10.dp))
                Text(item.content, color = Color.White, fontSize = 13.sp, modifier = Modifier.weight(1f))
                Text(
                    "Delete",
                    color = Color(0xFFFCA5A5),
                    fontSize = 12.sp,
                    modifier = Modifier.clickable {
                        prefs.deleteSnippet(item.trigger)
                        snippets = prefs.getSnippets()
                    }
                )
            }
        }

        item { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
private fun SectionCard(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(CardColor)
            .border(1.dp, Color(0x22FFFFFF), RoundedCornerShape(16.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(title, color = Color.White, fontWeight = FontWeight.SemiBold)
        content()
    }
}

@Composable
private fun SliderRow(
    label: String,
    valueText: String,
    value: Int,
    min: Int,
    max: Int,
    onChange: (Int) -> Unit
) {
    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(label, color = Color(0xFFE4E4E7), fontSize = 13.sp)
            Text(valueText, color = Color(0xFFA78BFA), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }
        Slider(
            value = value.toFloat(),
            onValueChange = { onChange(it.roundToInt()) },
            valueRange = min.toFloat()..max.toFloat()
        )
    }
}

@Composable
private fun ChipRow(
    label: String,
    options: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, color = Color(0xFFE4E4E7), fontSize = 13.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            options.forEachIndexed { index, text ->
                val on = index == selected
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (on) Color(0xFF7F5AF0) else Color(0x22FFFFFF))
                        .clickable { onSelect(index) }
                        .padding(vertical = 9.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text,
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = if (on) FontWeight.Bold else FontWeight.Normal
                    )
                }
            }
        }
    }
}

@Composable
private fun ToggleRow(title: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(title, color = Color.White, fontSize = 14.sp, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
