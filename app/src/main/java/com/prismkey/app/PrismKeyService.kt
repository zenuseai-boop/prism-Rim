package com.prismkey.app

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.inputmethodservice.InputMethodService
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.prismkey.app.data.KeyboardSettings
import com.prismkey.app.data.PrefsManager
import com.prismkey.app.data.QuickNote
import com.prismkey.app.data.SnippetItem
import com.prismkey.app.engine.AppContextMode
import com.prismkey.app.engine.GeminiAiClient
import com.prismkey.app.engine.KeyboardFeatures
import com.prismkey.app.ui.PrismKeyUI
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class PrismKeyService :
    InputMethodService(),
    LifecycleOwner,
    ViewModelStoreOwner,
    SavedStateRegistryOwner {

    private val lifecycleRegistry = LifecycleRegistry(this)
    private val store = ViewModelStore()
    private val savedStateRegistryController = SavedStateRegistryController.create(this)
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    override val lifecycle: Lifecycle get() = lifecycleRegistry
    override val viewModelStore: ViewModelStore get() = store
    override val savedStateRegistry: SavedStateRegistry get() = savedStateRegistryController.savedStateRegistry

    private lateinit var prefs: PrefsManager
    private lateinit var clipboardManager: ClipboardManager

    private val previewTextState = mutableStateOf("")
    private val translatedPreviewState = mutableStateOf<String?>(null)
    private val isAiLoadingState = mutableStateOf(false)
    private val enToMmState = mutableStateOf(true)
    private val appContextState = mutableStateOf(AppContextMode.GENERAL)
    private val suggestionsState = mutableStateOf<List<String>>(emptyList())
    private val clipboardState = mutableStateOf<List<String>>(emptyList())
    private val notesState = mutableStateOf<List<QuickNote>>(emptyList())
    private val snippetsState = mutableStateOf<List<SnippetItem>>(emptyList())
    private val settingsState = mutableStateOf(KeyboardSettings())
    private var pendingVoice: String? = null
    private var composeView: ComposeView? = null
    private var panelBounds: Rect? = null

    // --- typing speed: keep the key-down path as short as possible ---------------------------
    private val uiHandler = Handler(Looper.getMainLooper())
    private val previewRunnable = Runnable { refreshPreviewNow() }
    private var cachedVibrator: Vibrator? = null
    private var cachedAudio: AudioManager? = null

    private val prefListener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
        settingsState.value = prefs.loadKeyboardSettings()
        applyWindowBlur()
    }

    private val clipListener = ClipboardManager.OnPrimaryClipChangedListener {
        val clip = clipboardManager.primaryClip
        val text = clip?.getItemAt(0)?.coerceToText(this)?.toString()
        if (!text.isNullOrBlank()) {
            val finalClip = if (prefs.autoZawgyiFix) KeyboardFeatures.convertZawgyiToUnicode(text) else text
            prefs.addClipboardItem(finalClip)
            clipboardState.value = prefs.getClipboardHistory()
        }
    }

    override fun onCreate() {
        super.onCreate()
        savedStateRegistryController.performRestore(null)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)

        prefs = PrefsManager(this)
        clipboardManager = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboardManager.addPrimaryClipChangedListener(clipListener)
        instance = this
        prefs.registerChangeListener(prefListener)
        refreshLocalData()
    }

    private fun refreshLocalData() {
        clipboardState.value = prefs.getClipboardHistory()
        notesState.value = prefs.getQuickNotes()
        snippetsState.value = prefs.getSnippets()
        settingsState.value = prefs.loadKeyboardSettings()
    }

    override fun onCreateInputView(): View {
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_START)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)

        window?.window?.let { win ->
            win.decorView.setViewTreeLifecycleOwner(this)
            win.decorView.setViewTreeViewModelStoreOwner(this)
            win.decorView.setViewTreeSavedStateRegistryOwner(this)
        }

        applyWindowBlur()

        return ComposeView(this).apply {
            composeView = this
            setBackgroundColor(Color.TRANSPARENT)
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setViewTreeLifecycleOwner(this@PrismKeyService)
            setViewTreeViewModelStoreOwner(this@PrismKeyService)
            setViewTreeSavedStateRegistryOwner(this@PrismKeyService)

            setContent {
                PrismKeyUI(
                    settings = settingsState.value,
                    previewText = previewTextState.value,
                    translatedPreview = translatedPreviewState.value,
                    isAiLoading = isAiLoadingState.value,
                    enToMm = enToMmState.value,
                    suggestions = suggestionsState.value,
                    clipboardHistory = clipboardState.value,
                    quickNotes = notesState.value,
                    snippets = snippetsState.value,
                    onKeyPress = { handleKeyInput(it) },
                    onBackspace = { handleBackspace() },
                    onDeleteWord = { handleDeleteWord() },
                    onEnter = { handleEnter() },
                    onSpace = { handleSpace() },
                    onMoveCursor = { delta -> handleMoveCursor(delta) },
                    onToggleTranslateDir = { enToMmState.value = !enToMmState.value },
                    onTranslateTrigger = { triggerInlineTranslate() },
                    onApplyTranslated = { applyReplacementText(it) },
                    onAiRewrite = { style -> triggerAiRewrite(style) },
                    onPasteText = { text ->
                        vibrateLight()
                        val finalTxt = if (prefs.autoZawgyiFix) KeyboardFeatures.convertZawgyiToUnicode(text) else text
                        currentInputConnection?.commitText(finalTxt, 1)
                        updatePreviewAndSuggestions()
                    },
                    onClearClipboard = {
                        prefs.clearClipboardHistory()
                        clipboardState.value = emptyList()
                    },
                    onAddQuickNote = { text ->
                        prefs.addQuickNote(text)
                        notesState.value = prefs.getQuickNotes()
                    },
                    onDeleteQuickNote = { id ->
                        prefs.deleteQuickNote(id)
                        notesState.value = prefs.getQuickNotes()
                    },
                    onFixZawgyi = { fixZawgyiInInput() },
                    onVoice = { isMyanmar ->
                        val intent = Intent(this@PrismKeyService, VoiceInputActivity::class.java).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            putExtra(VoiceInputActivity.EXTRA_LANG, if (isMyanmar) "my-MM" else "en-US")
                        }
                        startActivity(intent)
                    },
                    onPositionChange = { pos ->
                        prefs.saveKeyboardSettings(settingsState.value.copy(posX = pos))
                    },
                    onOpenSettings = {
                        val intent = Intent(this@PrismKeyService, MainActivity::class.java).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        startActivity(intent)
                    },
                    appContext = appContextState.value,
                    onSuggestionPick = { text ->
                        vibrateLight()
                        val ic = currentInputConnection
                        if (ic != null) {
                            val before = ic.getTextBeforeCursor(40, 0)?.toString() ?: ""
                            val word = before.substringAfterLast(" ").substringAfterLast("\n")
                            if (word.isNotEmpty()) ic.deleteSurroundingText(word.length, 0)
                            ic.commitText("$text ", 1)
                            translatedPreviewState.value = null
                            updatePreviewAndSuggestions()
                        }
                    },
                    onPanelBounds = { r ->
                        if (panelBounds != r) {
                            panelBounds = r
                            // make the system re-read the touchable region
                            composeView?.post { composeView?.requestLayout() }
                        }
                    }
                )
            }
        }
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        if (lifecycleRegistry.currentState == Lifecycle.State.STARTED) {
            lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
        }
        refreshLocalData()
        applyWindowBlur()
        makeWindowTransparent()
        pendingVoice?.let { text ->
            currentInputConnection?.commitText("$text ", 1)
            pendingVoice = null
        }
        appContextState.value = KeyboardFeatures.detectAppContext(info?.packageName)
        translatedPreviewState.value = null
        flushPreview()
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        super.onFinishInputView(finishingInput)
        if (lifecycleRegistry.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
        }
    }

    override fun onDestroy() {
        uiHandler.removeCallbacks(previewRunnable)
        clipboardManager.removePrimaryClipChangedListener(clipListener)
        prefs.unregisterChangeListener(prefListener)
        if (instance === this) instance = null
        serviceScope.cancel()
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
        store.clear()
        super.onDestroy()
    }

    private fun handleKeyInput(key: String) {
        val ic = currentInputConnection ?: return
        ic.commitText(key, 1)
        vibrateLight()
        if (translatedPreviewState.value != null) translatedPreviewState.value = null

        // Inline calculator ("15000*3=") is the only case that needs to read the text back immediately.
        if (key == "=") {
            val before = ic.getTextBeforeCursor(80, 0)?.toString() ?: ""
            val mathResult = KeyboardFeatures.evaluateInlineMath(before)
            if (mathResult != null) {
                ic.deleteSurroundingText(mathResult.first, 0)
                ic.commitText(mathResult.second, 1)
            }
        }

        updatePreviewAndSuggestions()
    }

    private fun handleSpace() {
        vibrateLight()
        val ic = currentInputConnection ?: return
        val before = ic.getTextBeforeCursor(40, 0)?.toString() ?: ""

        val lastToken = before.substringAfterLast(" ").substringAfterLast("\n")
        val matchedSnippet = snippetsState.value.firstOrNull {
            it.trigger.equals(lastToken, ignoreCase = true)
        }
        if (matchedSnippet != null) {
            ic.deleteSurroundingText(lastToken.length, 0)
            ic.commitText(matchedSnippet.content + " ", 1)
        } else {
            ic.commitText(" ", 1)
        }
        updatePreviewAndSuggestions()
    }

    private fun handleBackspace() {
        vibrateLight()
        val ic = currentInputConnection ?: return
        val selected = ic.getSelectedText(0)
        if (!selected.isNullOrEmpty()) {
            ic.commitText("", 1)
        } else {
            ic.deleteSurroundingText(1, 0)
        }
        updatePreviewAndSuggestions()
    }

    private fun handleDeleteWord() {
        vibrateLight()
        val ic = currentInputConnection ?: return
        val before = ic.getTextBeforeCursor(60, 0)?.toString() ?: return
        if (before.isEmpty()) return
        val trimmed = before.trimEnd()
        val lastSpace = trimmed.lastIndexOf(' ')
        val deleteCount = if (lastSpace == -1) before.length else before.length - lastSpace - 1
        ic.deleteSurroundingText(deleteCount.coerceAtLeast(1), 0)
        updatePreviewAndSuggestions()
    }

    private fun handleEnter() {
        vibrateLight()
        sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER)
        updatePreviewAndSuggestions()
    }

    private fun handleMoveCursor(direction: Int) {
        val keyCode = if (direction > 0) KeyEvent.KEYCODE_DPAD_RIGHT else KeyEvent.KEYCODE_DPAD_LEFT
        sendDownUpKeyEvents(keyCode)
    }

    /** Debounced: many quick keystrokes cause a single read-back + UI refresh instead of one each. */
    private fun updatePreviewAndSuggestions() {
        uiHandler.removeCallbacks(previewRunnable)
        uiHandler.postDelayed(previewRunnable, 90L)
    }

    /** Run the pending refresh right now (used before translate / rewrite so the text is current). */
    private fun flushPreview() {
        uiHandler.removeCallbacks(previewRunnable)
        refreshPreviewNow()
    }

    private fun refreshPreviewNow() {
        val ic = currentInputConnection ?: return
        val before = ic.getTextBeforeCursor(120, 0)?.toString() ?: ""
        val line = before.substringAfterLast("\n")
        if (previewTextState.value != line) previewTextState.value = line

        val currentWord = before.substringAfterLast(" ").substringAfterLast("\n")
        val sugg = KeyboardFeatures.getBurglishSuggestions(currentWord)
        if (suggestionsState.value != sugg) suggestionsState.value = sugg
    }

    private fun triggerInlineTranslate() {
        flushPreview()
        val text = previewTextState.value.trim()
        if (text.isEmpty() || isAiLoadingState.value) return
        isAiLoadingState.value = true
        serviceScope.launch {
            val res = GeminiAiClient.translate(text, enToMmState.value, prefs.geminiApiKey)
            isAiLoadingState.value = false
            translatedPreviewState.value = res.getOrElse { it.message ?: "Error" }
        }
    }

    private fun triggerAiRewrite(style: String) {
        flushPreview()
        val text = previewTextState.value.trim()
        if (text.isEmpty() || isAiLoadingState.value) return
        isAiLoadingState.value = true
        serviceScope.launch {
            val res = GeminiAiClient.rewrite(text, style, prefs.geminiApiKey)
            isAiLoadingState.value = false
            res.onSuccess { rewritten ->
                applyReplacementText(rewritten)
            }.onFailure { err ->
                translatedPreviewState.value = err.message ?: "Error"
            }
        }
    }

    private fun applyReplacementText(newText: String) {
        val ic = currentInputConnection ?: return
        flushPreview()
        val currentLine = previewTextState.value
        if (currentLine.isNotEmpty()) {
            ic.deleteSurroundingText(currentLine.length, 0)
        }
        ic.commitText(newText, 1)
        translatedPreviewState.value = null
        updatePreviewAndSuggestions()
    }

    private fun fixZawgyiInInput() {
        val ic = currentInputConnection ?: return
        val before = ic.getTextBeforeCursor(200, 0)?.toString() ?: return
        val converted = KeyboardFeatures.convertZawgyiToUnicode(before)
        if (converted != before) {
            ic.deleteSurroundingText(before.length, 0)
            ic.commitText(converted, 1)
            updatePreviewAndSuggestions()
        }
    }

    /**
     * The IME window itself is always full-width; the "floating" glass panel is only drawn inside it.
     * So the window must be completely see-through (no background, no dim, no blur, no nav scrim),
     * otherwise the empty strips around the panel show up as a grey frame.
     */
    private fun applyWindowBlur() = makeWindowTransparent()

    private fun makeWindowTransparent() {
        val win = window?.window ?: return
        val st = settingsState.value
        val density = resources.displayMetrics.density

        // Real blur of whatever is behind the keyboard (Android 12+, needs cross-window blur support).
        val blurPx = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && st.blurRadius > 0) {
            (st.blurRadius * 0.6f * density).toInt()
        } else 0
        val blurOn = blurPx > 0 && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            (getSystemService(Context.WINDOW_SERVICE) as? WindowManager)?.isCrossWindowBlurEnabled == true

        if (blurOn) {
            // the blur follows the rounded corners of the window background
            val corner = if (st.floatingMode) 28f * density else 0f
            win.setBackgroundDrawable(GradientDrawable().apply {
                setColor(Color.TRANSPARENT)
                cornerRadius = corner
            })
        } else {
            win.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        }
        win.clearFlags(
            WindowManager.LayoutParams.FLAG_DIM_BEHIND or WindowManager.LayoutParams.FLAG_BLUR_BEHIND
        )
        win.setDimAmount(0f)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) win.setBackgroundBlurRadius(if (blurOn) blurPx else 0)
        win.navigationBarColor = Color.TRANSPARENT
        win.statusBarColor = Color.TRANSPARENT
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            win.isNavigationBarContrastEnforced = false
            win.isStatusBarContrastEnforced = false
        }
        if (!blurOn) win.decorView.background = null
        win.decorView.elevation = 0f
        // clear any background painted by the IME frame layouts around our view
        // (never the decor view itself while blur is on: it carries the blur layer)
        var v: android.view.ViewParent? = composeView?.parent
        while (v is View) {
            if (!(blurOn && v === win.decorView)) {
                v.setBackgroundColor(Color.TRANSPARENT)
            }
            v.elevation = 0f
            v = v.parent
        }
    }

    /** Floating mode: only the glass panel (and drag handle) receives touches; the rest goes to the app. */
    override fun onComputeInsets(outInsets: InputMethodService.Insets) {
        super.onComputeInsets(outInsets)
        val b = panelBounds ?: return
        if (!settingsState.value.floatingMode || !isInputViewShown || b.isEmpty) return
        outInsets.touchableInsets = InputMethodService.Insets.TOUCHABLE_INSETS_REGION
        outInsets.touchableRegion.set(b)
    }

    private fun deliverVoiceText(text: String) {
        pendingVoice = text
    }

    @Suppress("DEPRECATION")
    private fun vibrateLight() {
        val st = settingsState.value
        if (st.soundEnabled) {
            val audio = cachedAudio ?: (getSystemService(Context.AUDIO_SERVICE) as? AudioManager)?.also { cachedAudio = it }
            audio?.playSoundEffect(AudioManager.FX_KEYPRESS_STANDARD, 0.6f)
        }
        if (!st.hapticEnabled) return
        val vibrator = cachedVibrator ?: (getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator)?.also { cachedVibrator = it } ?: return
        val ms = st.hapticMs.toLong()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            vibrator.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE))
        } else {
            vibrator.vibrate(ms)
        }
    }

    companion object {
        @Volatile
        private var instance: PrismKeyService? = null

        /** Called by VoiceInputActivity; the text is inserted as soon as the keyboard is shown again. */
        fun deliverVoice(text: String) {
            instance?.deliverVoiceText(text)
        }
    }
}
