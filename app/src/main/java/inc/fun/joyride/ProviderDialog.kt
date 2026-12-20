package inc.`fun`.joyride

import android.app.AlertDialog
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.*
import kotlinx.coroutines.*

/** Native dark Joyride dialogs for switching AI providers (free/BYOK/Pro) and typing tasks. */
internal object ProviderDialog {
    private fun dp(context: Context, value: Int) =
        (context.resources.displayMetrics.density * value).toInt()

    private fun boxBg(context: Context, fill: Int = 0xff26262e.toInt(), stroke: Int = 0x33ffffff) =
        GradientDrawable().apply {
            cornerRadius = dp(context, 12).toFloat()
            setColor(fill)
            setStroke(1, stroke)
        }

    private fun styledInput(context: Context, hint: String, password: Boolean = false) =
        EditText(context).apply {
            this.hint = hint
            setHintTextColor(0xff8e8e98.toInt())
            setTextColor(0xffe6e6ee.toInt())
            textSize = 14f
            background = boxBg(context)
            setPadding(dp(context, 12), dp(context, 10), dp(context, 12), dp(context, 10))
            isSingleLine = true
            inputType = if (password) {
                InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            } else {
                InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            }
        }

    private fun label(context: Context, text: String, size: Float = 13f, color: Int = 0xffa1a1aa.toInt()) =
        TextView(context).apply {
            this.text = text
            textSize = size
            setTextColor(color)
        }

    fun showConfig(
        context: Context,
        config: ProviderConfig,
        chatSignedIn: Boolean,
        onSaved: (ProviderConfig.Spec) -> Unit,
        onSignInChatGpt: () -> Unit,
    ): AlertDialog {
        val specs = ProviderConfig.CATALOG
        val currentId = config.activeProviderId.ifEmpty { "enrique" }
        var selected = ProviderConfig.spec(currentId)

        val root = ScrollView(context)
        val body = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            val p = dp(context, 20)
            setPadding(p, dp(context, 14), p, dp(context, 10))
        }
        root.addView(body)

        val spinner = Spinner(context).apply {
            background = boxBg(context, 0xff26262e.toInt(), 0x5567b3ff)
            setPadding(dp(context, 10), dp(context, 8), dp(context, 10), dp(context, 8))
            adapter = object : ArrayAdapter<String>(
                context,
                android.R.layout.simple_spinner_dropdown_item,
                specs.map { it.title }
            ) {
                override fun getView(pos: Int, convertView: View?, parent: ViewGroup): View {
                    val v = super.getView(pos, convertView, parent) as TextView
                    v.setTextColor(Color.WHITE)
                    v.textSize = 15f
                    return v
                }

                override fun getDropDownView(pos: Int, convertView: View?, parent: ViewGroup): View {
                    val v = super.getDropDownView(pos, convertView, parent) as TextView
                    v.setBackgroundColor(0xff1c1c24.toInt())
                    v.setTextColor(Color.WHITE)
                    v.textSize = 14.5f
                    return v
                }
            }
        }

        val hintView = label(context, "", 12.5f, 0xff67b3ff.toInt())
        val keyLabel = label(context, "API Key (encrypted with Android Keystore)")
        val keyInput = styledInput(context, "Paste API key...", password = true)
        val keyToggle = CheckBox(context).apply {
            text = "Show key"
            setTextColor(0xffc7c7d1.toInt())
            textSize = 12.5f
            setOnCheckedChangeListener { _, checked ->
                val cursor = keyInput.selectionEnd
                keyInput.inputType = if (checked) {
                    InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                } else {
                    InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
                }
                keyInput.setSelection(cursor.coerceAtLeast(0))
            }
        }

        val modelLabel = label(context, "Model ID")
        val modelInput = styledInput(context, "Model name")
        val presetsRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        val presetsScroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            addView(presetsRow)
        }

        val fetchModelsLink = TextView(context).apply {
            text = "↻ Fetch live models from API"
            textSize = 12.5f
            setTextColor(0xff67b3ff.toInt())
            setPadding(0, dp(context, 4), 0, dp(context, 2))
        }
        val dialogScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

        val urlLabel = label(context, "Endpoint Base URL")
        val urlInput = styledInput(context, "https://...")

        val confirmBox = CheckBox(context).apply {
            text = context.getString(R.string.safety_confirm)
            isChecked = config.confirmationsEnabled
            setTextColor(0xffe6e6ee.toInt())
            textSize = 13.5f
        }
        val voiceBox = CheckBox(context).apply {
            text = context.getString(R.string.voice_mode)
            isChecked = config.voiceLoopEnabled
            setTextColor(0xffe6e6ee.toInt())
            textSize = 13.5f
        }
        val errorBanner = label(context, "", 13f, 0xffff6b6b.toInt()).apply {
            visibility = View.GONE
        }

        fun gap(view: View, topDp: Int = 10) {
            body.addView(view, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
                topMargin = dp(context, topDp)
            })
        }

        gap(label(context, "Choose AI Provider (Subscription or Free/BYOK)", 13f, 0xffd0d0da.toInt()), 0)
        gap(spinner, 6)
        gap(hintView, 6)
        gap(keyLabel, 12)
        gap(keyInput, 4)
        gap(keyToggle, 2)
        gap(modelLabel, 10)
        gap(modelInput, 4)
        gap(presetsScroll, 6)
        gap(fetchModelsLink, 2)
        gap(urlLabel, 10)
        gap(urlInput, 4)
        gap(confirmBox, 12)
        gap(voiceBox, 4)
        gap(errorBanner, 10)

        fun renderPresetChips(items: List<String>) {
            presetsRow.removeAllViews()
            presetsScroll.visibility = if (items.isNotEmpty()) View.VISIBLE else View.GONE
            for (preset in items) {
                val chip = TextView(context).apply {
                    text = preset.substringAfterLast('/')
                    textSize = 12f
                    setTextColor(0xff67b3ff.toInt())
                    background = boxBg(context, 0xff1e293b.toInt(), 0x5567b3ff)
                    setPadding(dp(context, 10), dp(context, 5), dp(context, 10), dp(context, 5))
                    setOnClickListener { modelInput.setText(preset) }
                }
                presetsRow.addView(chip, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply {
                    marginEnd = dp(context, 6)
                })
            }
        }

        fun populate(spec: ProviderConfig.Spec) {
            selected = spec
            hintView.text = spec.keyHint
            errorBanner.visibility = View.GONE

            val showKey = spec.id != "enrique" && spec.id != "offline_demo" && spec.id != "chatgpt_skydive"
            keyLabel.visibility = if (showKey) View.VISIBLE else View.GONE
            keyInput.visibility = if (showKey) View.VISIBLE else View.GONE
            keyToggle.visibility = if (showKey) View.VISIBLE else View.GONE
            keyLabel.text = if (spec.requiresKey) {
                "API Key (stored encrypted in Android Keystore)"
            } else {
                "API Key (optional for local server)"
            }
            keyInput.setText(config.apiKey(spec.id))

            val showModel = spec.id != "offline_demo" && spec.id != "chatgpt_skydive"
            modelLabel.visibility = if (showModel) View.VISIBLE else View.GONE
            modelInput.visibility = if (showModel) View.VISIBLE else View.GONE
            presetsScroll.visibility = if (showModel && spec.presets.size > 1) View.VISIBLE else View.GONE
            fetchModelsLink.visibility = if (showModel && spec.id != "deepseek") View.VISIBLE else View.GONE
            fetchModelsLink.text = "↻ Fetch live models from API"
            modelInput.setText(config.model(spec.id))

            if (showModel) renderPresetChips(spec.presets) else presetsRow.removeAllViews()

            val showUrl = spec.id != "enrique" && spec.id != "offline_demo" && spec.id != "chatgpt_skydive"
            urlLabel.visibility = if (showUrl) View.VISIBLE else View.GONE
            urlInput.visibility = if (showUrl) View.VISIBLE else View.GONE
            urlInput.setText(config.baseUrl(spec.id))
        }

        fetchModelsLink.setOnClickListener {
            val spec = selected
            val key = keyInput.text.toString().trim()
            val url = urlInput.text.toString().trim()
            if (spec.requiresKey && key.isEmpty() && spec.id != "openrouter") {
                errorBanner.text = "Enter your ${spec.shortName} API key first to fetch live models."
                errorBanner.visibility = View.VISIBLE
                return@setOnClickListener
            }
            errorBanner.visibility = View.GONE
            fetchModelsLink.text = "Fetching live models…"
            dialogScope.launch {
                val found = runCatching {
                    withContext(Dispatchers.IO) { ProviderConfig.fetchLiveModels(spec.id, url, key) }
                }.getOrDefault(spec.presets)
                if (selected.id == spec.id) {
                    renderPresetChips(found)
                    if (found.isNotEmpty() && modelInput.text.toString().trim() !in found) {
                        modelInput.setText(found.first())
                    }
                    fetchModelsLink.text = "↻ Loaded ${found.size} models (tap chip to select)"
                }
            }
        }

        spinner.setSelection(specs.indexOfFirst { it.id == selected.id }.coerceAtLeast(0))
        spinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, pos: Int, id: Long) {
                populate(specs[pos])
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
        populate(selected)

        val dialog = AlertDialog.Builder(context)
            .setTitle("AI Provider Setup")
            .setView(root)
            .setNegativeButton("Cancel", null)
            .setNeutralButton("Offline Demo") { _, _ ->
                config.activeProviderId = "offline_demo"
                config.confirmationsEnabled = confirmBox.isChecked
                config.voiceLoopEnabled = voiceBox.isChecked
                onSaved(ProviderConfig.spec("offline_demo"))
            }
            .setPositiveButton("Save & Use", null)
            .create()

        dialog.setOnShowListener {
            val saveBtn = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
            saveBtn.setOnClickListener {
                errorBanner.visibility = View.GONE
                if (selected.id == "chatgpt_skydive") {
                    config.activeProviderId = "chatgpt_skydive"
                    config.confirmationsEnabled = confirmBox.isChecked
                    config.voiceLoopEnabled = voiceBox.isChecked
                    dialog.dismiss()
                    if (chatSignedIn) onSaved(selected) else onSignInChatGpt()
                    return@setOnClickListener
                }
                val rawUrl = urlInput.text.toString().trim()
                if (selected.id != "offline_demo") {
                    val urlErr = ProviderConfig.validateBaseUrl(rawUrl)
                    if (urlErr != null) {
                        errorBanner.text = urlErr
                        errorBanner.visibility = View.VISIBLE
                        return@setOnClickListener
                    }
                }
                val rawKey = keyInput.text.toString().trim()
                if (selected.requiresKey && rawKey.isEmpty()) {
                    errorBanner.text = "Paste a ${selected.shortName} API key, or tap Offline Demo for zero-key mode."
                    errorBanner.visibility = View.VISIBLE
                    return@setOnClickListener
                }
                config.activeProviderId = selected.id
                config.confirmationsEnabled = confirmBox.isChecked
                config.voiceLoopEnabled = voiceBox.isChecked
                if (selected.id != "offline_demo" && selected.id != "enrique") {
                    config.setModel(selected.id, modelInput.text.toString())
                    config.setBaseUrl(selected.id, rawUrl)
                    config.saveApiKey(selected.id, rawKey)
                }
                dialog.dismiss()
                onSaved(selected)
            }
        }
        dialog.setOnDismissListener { dialogScope.cancel() }
        dialog.show()
        return dialog
    }

    fun showTaskPrompt(
        context: Context,
        providerSummary: String,
        onStartVoice: () -> Unit,
        onRunTask: (String) -> Unit,
    ): AlertDialog {
        val box = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            val p = dp(context, 20)
            setPadding(p, dp(context, 12), p, dp(context, 4))
        }
        val subtitle = label(context, "Active engine: $providerSummary", 12.5f, 0xff67b3ff.toInt())
        val input = EditText(context).apply {
            hint = "e.g., Open YouTube and search lo-fi beats, or draw highlight"
            setHintTextColor(0xff8e8e98.toInt())
            setTextColor(Color.WHITE)
            textSize = 15f
            background = boxBg(context)
            setPadding(dp(context, 12), dp(context, 12), dp(context, 12), dp(context, 12))
            minLines = 2
            maxLines = 4
        }
        val examples = TextView(context).apply {
            text = "Tip: Leave empty and tap Speak by Voice to control hands-free."
            textSize = 12f
            setTextColor(0xffa1a1aa.toInt())
            setTypeface(typeface, Typeface.ITALIC)
        }
        box.addView(subtitle, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        box.addView(input, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(context, 10) })
        box.addView(examples, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(context, 8) })

        return AlertDialog.Builder(context)
            .setTitle("Ask Joy")
            .setView(box)
            .setNegativeButton("Cancel", null)
            .setNeutralButton("Speak by Voice") { _, _ -> onStartVoice() }
            .setPositiveButton("Run Task") { _, _ ->
                val text = input.text.toString().trim()
                if (text.isEmpty()) onStartVoice() else onRunTask(text)
            }
            .show()
    }
}
