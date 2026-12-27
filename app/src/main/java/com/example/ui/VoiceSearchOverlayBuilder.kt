/*
 * ============================================================================
 * File: VoiceSearchOverlayBuilder.kt
 * Why it exists: Builds a sleek, remote-friendly Voice Search & Discovery
 *                overlay with reactive mic pulse visualizer, keyboard input
 *                bar, quick category chips, live 16:9 glowing app matches,
 *                and generic media/device content search actions.
 * What it does: 100% pure Kotlin + Android SDK Views scaled dynamically via
 *               LauncherMetrics with zero external libraries or brand names.
 * ============================================================================
 */
package com.example.ui

import android.animation.ValueAnimator
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.example.R
import com.example.model.LauncherPreferences
import com.example.model.TvAppInfo
import kotlin.math.sin

object VoiceSearchOverlayBuilder {

    // Callbacks decoupling VoiceSearchOverlayBuilder from Activity / SpeechRecognizer lifecycle.
    data class Callbacks(
        val onDismiss: () -> Unit,
        val onToggleMic: () -> Unit,
        val onLaunchApp: (TvAppInfo) -> Unit,
        val onSearchMedia: (String) -> Unit,
        val onSearchDevice: (String) -> Unit,
        val onOpenInputs: () -> Unit,
        val onOpenSettings: () -> Unit
    )

    // Handle returned to MainActivity for live mic waveform, state, and transcript updates.
    class Controller(
        val root: FrameLayout,
        private val pulseView: VoicePulseView,
        private val micBtn: FrameLayout,
        private val inputEdit: EditText,
        private val statusLabel: TextView,
        private val clearBtn: View,
        private val defaultAccent: Int
    ) {
        // Updates visual listening ring, mic tint, and status prompt text.
        fun setListening(listening: Boolean, statusText: String) {
            pulseView.setListening(listening)
            statusLabel.text = statusText
            statusLabel.setTextColor(if (listening) defaultAccent else UiHelpers.COLOR_TEXT_SECONDARY)
            val fill = if (listening) UiHelpers.withAlpha(defaultAccent, 0.40f) else UiHelpers.COLOR_SURFACE_GLASS
            val focusedFill = if (listening) UiHelpers.withAlpha(defaultAccent, 0.60f) else 0x45FFFFFF.toInt()
            micBtn.background = UiHelpers.focusableBackground(
                micBtn.context,
                normalFill = fill,
                focusedFill = focusedFill,
                normalStroke = if (listening) defaultAccent else UiHelpers.COLOR_STROKE_SUBTLE,
                focusedStroke = UiHelpers.COLOR_WHITE,
                radiusDp = 999f,
                strokeNormalDp = if (listening) 2f else 1f,
                strokeFocusedDp = 2.5f
            )
            micBtn.invalidate()
        }

        // Updates status line with optional rose error emphasis.
        fun setStatus(message: String, isError: Boolean = false) {
            statusLabel.text = message
            statusLabel.setTextColor(if (isError) UiHelpers.COLOR_ERR_ROSE else UiHelpers.COLOR_TEXT_SECONDARY)
        }

        // Streams real-time SpeechRecognizer RMS dB amplitude into the animated waveform.
        fun setRmsDb(rmsDb: Float) {
            // Normalize typical speech range (-2dB..10dB) cleanly into 0f..1f.
            val normalized = ((rmsDb + 2f) / 12f).coerceIn(0f, 1f)
            pulseView.setTargetLevel(normalized)
        }

        // Updates search input text from spoken partial/final transcript.
        fun setQuery(query: String, moveCursorToEnd: Boolean = true) {
            if (inputEdit.text.toString() != query) {
                inputEdit.setText(query)
                if (moveCursorToEnd) {
                    inputEdit.setSelection(query.length)
                }
            }
            clearBtn.visibility = if (query.isNotEmpty()) View.VISIBLE else View.GONE
        }

        // Requests initial focus onto the Mic button for instant remote voice activation.
        fun focusMic() {
            micBtn.post { micBtn.requestFocus() }
        }

        // Stops waveform animator cleanly when overlay closes.
        fun release() {
            pulseView.stop()
        }
    }

    // Reactive Canvas equalizer + concentric pulse rings driven by live speech RMS levels.
    class VoicePulseView(
        context: Context,
        private val accentColor: Int
    ) : View(context) {

        private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
        }
        private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
        }
        private val barRect = RectF()
        private var isListening = false
        private var phase = 0f
        private var smoothedLevel = 0.08f
        private var targetLevel = 0.08f
        private var animator: ValueAnimator? = null

        fun setListening(listening: Boolean) {
            if (isListening == listening) return
            isListening = listening
            if (listening) {
                if (isAttachedToWindow && windowVisibility == VISIBLE) {
                    startLoop()
                }
            } else {
                stop()
                targetLevel = 0.06f
                smoothedLevel = 0.06f
                phase = 0f
                invalidate()
            }
        }

        fun setTargetLevel(level: Float) {
            targetLevel = level.coerceIn(0.05f, 1f)
        }

        fun stop() {
            animator?.cancel()
            animator = null
        }

        override fun onWindowVisibilityChanged(visibility: Int) {
            super.onWindowVisibilityChanged(visibility)
            if (visibility != VISIBLE) {
                stop()
            } else if (isListening && animator == null) {
                startLoop()
            }
        }

        private fun startLoop() {
            animator?.cancel()
            animator = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 1600L
                repeatCount = ValueAnimator.INFINITE
                interpolator = AccelerateDecelerateInterpolator()
                addUpdateListener { anim ->
                    phase = anim.animatedValue as Float
                    smoothedLevel += (targetLevel - smoothedLevel) * 0.24f
                    invalidate()
                }
                start()
            }
        }

        override fun onDraw(canvas: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            if (w <= 0f || h <= 0f) return
            val cx = w * 0.5f
            val cy = h * 0.5f
            val baseR = minOf(w, h) * 0.22f

            // Concentric breathing pulse rings around the waveform core.
            val ringCount = if (isListening) 3 else 1
            for (i in 0 until ringCount) {
                val p = (phase + i * 0.33f) % 1f
                val radius = baseR + (p * baseR * (if (isListening) 1.55f + smoothedLevel * 0.8f else 0.7f))
                val alpha = ((1f - p) * (if (isListening) 0.52f else 0.16f)).coerceIn(0f, 0.6f)
                ringPaint.strokeWidth = UiHelpers.dpF(context, if (isListening) 2.2f else 1.2f)
                ringPaint.color = UiHelpers.withAlpha(accentColor, alpha)
                canvas.drawCircle(cx, cy, radius, ringPaint)
            }

            // 5 reactive rounded equalizer bars.
            val barCount = 5
            val barW = UiHelpers.dpF(context, 4.5f)
            val gap = UiHelpers.dpF(context, 5.5f)
            val totalW = (barCount * barW) + ((barCount - 1) * gap)
            var left = cx - totalW * 0.5f
            val maxBarH = h * 0.56f
            val minBarH = UiHelpers.dpF(context, 6f)

            for (i in 0 until barCount) {
                val centerWeight = 1f - (kotlin.math.abs(i - 2) * 0.24f)
                val wave = if (isListening) {
                    (sin((phase * Math.PI * 2.0) + i * 0.95).toFloat() * 0.5f + 0.5f)
                } else {
                    (sin((phase * Math.PI * 2.0) + i * 0.7).toFloat() * 0.5f + 0.5f) * 0.2f
                }
                val amp = if (isListening) (0.25f + smoothedLevel * 0.75f) * wave else wave
                val barH = (minBarH + maxBarH * amp * centerWeight).coerceIn(minBarH, maxBarH)
                val top = cy - barH * 0.5f
                barRect.set(left, top, left + barW, top + barH)
                barPaint.color = if (isListening) {
                    UiHelpers.lerpColor(accentColor, UiHelpers.COLOR_WHITE, 0.35f * wave)
                } else {
                    UiHelpers.withAlpha(UiHelpers.COLOR_TEXT_MUTED, 0.55f)
                }
                canvas.drawRoundRect(barRect, barW * 0.5f, barW * 0.5f, barPaint)
                left += barW + gap
            }
        }

        override fun onDetachedFromWindow() {
            super.onDetachedFromWindow()
            stop()
        }
    }

    // Builds the full-screen dimmed frosted Voice Search & Discovery overlay.
    fun build(
        context: Context,
        allApps: List<TvAppInfo>,
        prefs: LauncherPreferences,
        callbacks: Callbacks
    ): Controller {
        val sm = LauncherMetrics.computeScreenMetrics(context)
        val accent = prefs.theme.accentColor
        val wide = sm.isWide

        val backdrop = FrameLayout(context).apply {
            setBackgroundColor(0xCC040810.toInt())
            isClickable = true
            setOnClickListener { callbacks.onDismiss() }
            alpha = 0f
            animate().alpha(1f).setDuration(LauncherMetrics.OVERLAY_ENTER_MS).setInterpolator(LauncherMetrics.GLIDE_EASE).start()
        }

        val shell = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            isClickable = true
            clipChildren = true
            clipToPadding = true
            translationY = UiHelpers.dpF(context, 18f)
            animate()
                .translationY(0f)
                .setDuration(LauncherMetrics.GLIDE_DURATION_MS)
                .setInterpolator(LauncherMetrics.GLIDE_EASE)
                .withLayer()
                .start()
        }
        UiHelpers.applySystemBarInsets(
            shell,
            sm.safeHorizontalPaddingPx,
            sm.safeTopPaddingPx,
            sm.safeHorizontalPaddingPx,
            sm.safeBottomPaddingPx
        )

        // Top Header: Title + Status + Close button
        val headerRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            tag = "horizontal_row"
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = UiHelpers.dp(context, 12)
            }
        }

        val pulseView = VoicePulseView(context, accent).apply {
            val sizePx = (sm.pillHeightPx * 1.15f).toInt().coerceAtLeast(UiHelpers.dp(context, 52))
            layoutParams = LinearLayout.LayoutParams((sizePx * 1.25f).toInt(), sizePx).apply {
                marginEnd = UiHelpers.dp(context, 12)
            }
        }
        headerRow.addView(pulseView)

        val titleCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val titleTv = UiHelpers.label(
            context,
            context.getString(R.string.label_voice_search),
            (sm.heroTitleSizeSp * 0.56f).coerceIn(20f, 34f),
            UiHelpers.COLOR_TEXT_PRIMARY,
            isDisplay = true,
            bold = true
        ).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        val statusLabel = UiHelpers.label(
            context,
            context.getString(R.string.label_voice_ready),
            sm.captionTextSizeSp * 1.05f,
            UiHelpers.COLOR_TEXT_SECONDARY
        ).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, UiHelpers.dp(context, 3), 0, 0)
        }
        titleCol.addView(titleTv)
        titleCol.addView(statusLabel)
        headerRow.addView(titleCol)

        val closeBtn = UiHelpers.dynamicCircleIconButton(
            context,
            R.drawable.ic_close,
            context.getString(R.string.cd_close),
            sm.pillHeightPx
        ) {
            callbacks.onDismiss()
        }
        headerRow.addView(closeBtn)
        shell.addView(headerRow)

        // Capsule Search Input Bar (Mic Button + EditText + Clear Button)
        val barHeight = (sm.pillHeightPx * 1.16f).toInt().coerceAtLeast(UiHelpers.dp(context, 56))
        val barContainer = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            tag = "horizontal_row"
            minimumHeight = barHeight
            val pad = (barHeight * 0.14f).toInt()
            setPadding(pad, pad, pad, pad)
            background = UiHelpers.liquidGlassLayer(
                context,
                0x12FFFFFF,
                (barHeight / 2f) / context.resources.displayMetrics.density,
                UiHelpers.withAlpha(accent, 0.88f),
                1.6f,
                specularStrength = 1.18f
            )
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, barHeight).apply {
                bottomMargin = UiHelpers.dp(context, 14)
            }
        }

        val micBtnSize = (barHeight - UiHelpers.dp(context, 10)).coerceAtLeast(UiHelpers.dp(context, 48))
        val micBtn = FrameLayout(context).apply {
            isFocusable = true
            isClickable = true
            contentDescription = context.getString(R.string.cd_mic_button)
            minimumWidth = UiHelpers.dp(context, 48)
            minimumHeight = UiHelpers.dp(context, 48)
            layoutParams = LinearLayout.LayoutParams(micBtnSize, micBtnSize).apply {
                marginEnd = UiHelpers.dp(context, 12)
            }
            background = UiHelpers.focusableBackground(
                context,
                normalFill = UiHelpers.withAlpha(accent, 0.24f),
                focusedFill = UiHelpers.withAlpha(accent, 0.48f),
                normalStroke = UiHelpers.withAlpha(accent, 0.65f),
                focusedStroke = UiHelpers.COLOR_WHITE,
                radiusDp = 999f
            )
            val micIconSize = (micBtnSize * 0.48f).toInt()
            addView(
                ImageView(context).apply {
                    setImageResource(R.drawable.ic_mic)
                    imageTintList = ColorStateList.valueOf(UiHelpers.COLOR_WHITE)
                    scaleType = ImageView.ScaleType.FIT_CENTER
                },
                FrameLayout.LayoutParams(micIconSize, micIconSize, Gravity.CENTER)
            )
            UiHelpers.attachFocusScale(this, 1.09f)
            setOnClickListener {
                playSoundEffect(android.view.SoundEffectConstants.CLICK)
                callbacks.onToggleMic()
            }
        }
        barContainer.addView(micBtn)

        val inputEdit = EditText(context).apply {
            hint = context.getString(R.string.label_voice_hint)
            setHintTextColor(UiHelpers.COLOR_TEXT_MUTED)
            setTextColor(UiHelpers.COLOR_TEXT_PRIMARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, (sm.pillTextSizeSp * 1.15f).coerceIn(15f, 22f))
            typeface = UiHelpers.bodyFont(context)
            background = null
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            imeOptions = EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
            setPadding(UiHelpers.dp(context, 6), 0, UiHelpers.dp(context, 6), 0)
        }
        barContainer.addView(inputEdit)

        val clearBtn = UiHelpers.dynamicCircleIconButton(
            context,
            R.drawable.ic_close,
            context.getString(R.string.cd_clear_search),
            micBtnSize,
            iconSizePx = (micBtnSize * 0.40f).toInt(),
            bgColor = 0x22FFFFFF
        ) {
            inputEdit.setText("")
            inputEdit.requestFocus()
        }.apply {
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(micBtnSize, micBtnSize).apply {
                marginStart = UiHelpers.dp(context, 6)
            }
        }
        barContainer.addView(clearBtn)
        shell.addView(barContainer)

        // Scrollable Discovery Results Container (padded so tile glow & focus zoom never clip)
        val focusRoom = UiHelpers.dp(context, 8)
        val scroll = ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            clipChildren = true
            clipToPadding = true
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        val body = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
            setPadding(focusRoom, focusRoom, focusRoom, sm.sectionGapPx)
        }

        // Quick Discovery Suggestion Chips Row
        body.addView(sectionLabel(context, sm, R.drawable.ic_search, context.getString(R.string.label_quick_suggestions)))
        val chipsRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            tag = "horizontal_row"
            clipChildren = false
            clipToPadding = false
            setPadding(0, focusRoom / 2, 0, focusRoom / 2)
        }
        val chips = listOf(
            Triple(R.drawable.ic_play, context.getString(R.string.label_chip_video)) {
                inputEdit.setText(context.getString(R.string.label_chip_video))
                inputEdit.setSelection(inputEdit.text.length)
            },
            Triple(R.drawable.ic_sound, context.getString(R.string.label_chip_music)) {
                inputEdit.setText(context.getString(R.string.label_chip_music))
                inputEdit.setSelection(inputEdit.text.length)
            },
            Triple(R.drawable.ic_apps, context.getString(R.string.label_chip_games)) {
                inputEdit.setText(context.getString(R.string.label_chip_games))
                inputEdit.setSelection(inputEdit.text.length)
            },
            Triple(R.drawable.ic_inputs, context.getString(R.string.label_chip_live_tv)) {
                callbacks.onDismiss()
                callbacks.onOpenInputs()
            },
            Triple(R.drawable.ic_settings, context.getString(R.string.label_chip_settings)) {
                callbacks.onDismiss()
                callbacks.onOpenSettings()
            }
        )
        chips.forEachIndexed { idx, (iconRes, label, action) ->
            chipsRow.addView(
                UiHelpers.dynamicPillButton(
                    context,
                    iconRes,
                    label,
                    sm.pillHeightPx,
                    sm.pillIconSizePx,
                    sm.pillTextSizeSp,
                    accentTint = accent,
                    bgColor = 0x10FFFFFF
                ) { action() }.apply {
                    layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, sm.pillHeightPx).apply {
                        if (idx > 0) marginStart = UiHelpers.dp(context, 8)
                    }
                }
            )
        }
        val chipScroller = android.widget.HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            clipChildren = false
            clipToPadding = false
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = sm.itemGapPx
            }
            addView(chipsRow)
        }
        body.addView(chipScroller)

        // Dynamic Content Discovery Actions Row (horizontally scrollable so long queries never clip)
        val discoverHeader = sectionLabel(context, sm, R.drawable.ic_play, context.getString(R.string.label_content_discovery))
        val discoverRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            tag = "horizontal_row"
            clipChildren = false
            clipToPadding = false
            setPadding(0, focusRoom / 2, 0, focusRoom / 2)
        }
        val discoverScroller = android.widget.HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            clipChildren = false
            clipToPadding = false
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = sm.itemGapPx
            }
            addView(discoverRow)
        }
        body.addView(discoverHeader)
        body.addView(discoverScroller)

        // Matching Installed Apps Grid
        val appsHeader = sectionLabel(context, sm, R.drawable.ic_apps, context.getString(R.string.label_matching_apps))
        val appsGrid = GridLayout(context).apply {
            val cols = if (wide) 4 else 2
            columnCount = cols
            clipChildren = false
            clipToPadding = false
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        }
        val emptyMsg = UiHelpers.label(context, "", sm.bodyTextSizeSp, UiHelpers.COLOR_TEXT_MUTED).apply {
            visibility = View.GONE
            setPadding(UiHelpers.dp(context, 6), sm.itemGapPx, 0, sm.itemGapPx)
        }
        body.addView(appsHeader)
        body.addView(appsGrid)
        body.addView(emptyMsg)

        val cols = if (wide) 4 else 2
        val availW = (sm.widthPx - sm.safeHorizontalPaddingPx * 2 - focusRoom * 2).coerceAtLeast(UiHelpers.dp(context, 220))
        val gap = sm.itemGapPx
        val cardW = ((availW - gap * (cols - 1)) / cols.toFloat()).toInt().coerceAtLeast(UiHelpers.dp(context, 108))
        val cardH = (cardW * (9f / 16f)).toInt()

        // Cache FocusGlowTileViews per package so typing/voice partial results don't allocate tiles each keystroke.
        val tileCache = HashMap<String, FocusGlowTileView>()
        fun getOrBuildTile(app: TvAppInfo): FocusGlowTileView {
            tileCache[app.packageName]?.let { return it }
            val created = FocusGlowTileView(context, prefs, app.ambientColor).apply {
                configure(prefs, app.ambientColor, false)
                contentDescription = app.label

                if (app.bannerDrawable != null) {
                    addView(ImageView(context).apply {
                        setImageDrawable(app.bannerDrawable)
                        scaleType = ImageView.ScaleType.CENTER_CROP
                    }, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
                } else {
                    val vib = LauncherMetrics.tintWithDominant(prefs.theme.surfaceColor, app.ambientColor, 0.72f, 92)
                    val clr = LauncherMetrics.tintWithDominant(prefs.theme.baseColor, app.ambientColor, 0.34f, 28)
                    val deep = LauncherMetrics.tintWithDominant(prefs.theme.baseColor, app.ambientColor, 0.56f, 108)
                    addView(View(context).apply {
                        background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(vib, clr, deep))
                    }, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))

                    val iconPx = (cardH * 0.44f).toInt().coerceAtLeast(UiHelpers.dp(context, 28))
                    addView(ImageView(context).apply {
                        setImageDrawable(app.iconDrawable)
                        scaleType = ImageView.ScaleType.FIT_CENTER
                    }, FrameLayout.LayoutParams(iconPx, iconPx, Gravity.CENTER).apply {
                        bottomMargin = UiHelpers.dp(context, 8)
                    })
                }

                // Bottom label scrim for effortless readability during search discovery.
                addView(TextView(context).apply {
                    text = app.label
                    textSize = sm.captionTextSizeSp
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    setTextColor(UiHelpers.COLOR_TEXT_PRIMARY)
                    typeface = UiHelpers.bodyFont(context)
                    gravity = Gravity.CENTER_HORIZONTAL
                    setPadding(UiHelpers.dp(context, 6), UiHelpers.dp(context, 4), UiHelpers.dp(context, 6), UiHelpers.dp(context, 5))
                    background = GradientDrawable(
                        GradientDrawable.Orientation.TOP_BOTTOM,
                        intArrayOf(Color.TRANSPARENT, 0xCC000000.toInt())
                    )
                }, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))

                setOnFocusChangeListener { v, hasFocus ->
                    setGlowActive(hasFocus)
                    v.animate().cancel()
                    v.animate()
                        .scaleX(if (hasFocus) 1.07f else 1f)
                        .scaleY(if (hasFocus) 1.07f else 1f)
                        .translationZ(if (hasFocus) UiHelpers.dpF(context, 14f) else 0f)
                        .setDuration(if (hasFocus) 190L else 140L)
                        .setInterpolator(if (hasFocus) LauncherMetrics.SPRING_EASE else LauncherMetrics.GLIDE_EASE)
                        .withLayer()
                        .start()
                    if (hasFocus) {
                        val rect = android.graphics.Rect()
                        v.getDrawingRect(rect)
                        v.requestRectangleOnScreen(rect, false)
                    }
                }

                setOnClickListener {
                    playSoundEffect(android.view.SoundEffectConstants.CLICK)
                    callbacks.onLaunchApp(app)
                }
            }
            tileCache[app.packageName] = created
            return created
        }

        var lastQuery = "\u0000"
        var lastMatchPkgs: List<String>? = null

        // Populates matching 16:9 glowing app tiles + contextual media/device search pills.
        fun refreshResults(rawQuery: String) {
            val q = rawQuery.trim()
            clearBtn.visibility = if (q.isNotEmpty()) View.VISIBLE else View.GONE

            if (q != lastQuery) {
                lastQuery = q
                discoverRow.removeAllViews()
                if (q.isEmpty()) {
                    discoverHeader.visibility = View.GONE
                    discoverScroller.visibility = View.GONE
                } else {
                    discoverHeader.visibility = View.VISIBLE
                    discoverScroller.visibility = View.VISIBLE
                    discoverRow.addView(
                        UiHelpers.dynamicPillButton(
                            context,
                            R.drawable.ic_play,
                            context.getString(R.string.label_search_media_for, q),
                            sm.pillHeightPx,
                            sm.pillIconSizePx,
                            sm.pillTextSizeSp,
                            accentTint = accent,
                            bgColor = UiHelpers.withAlpha(accent, 0.22f)
                        ) { callbacks.onSearchMedia(q) }.apply {
                            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, sm.pillHeightPx).apply {
                                marginEnd = UiHelpers.dp(context, 10)
                            }
                        }
                    )
                    discoverRow.addView(
                        UiHelpers.dynamicPillButton(
                            context,
                            R.drawable.ic_search,
                            context.getString(R.string.label_search_web_for, q),
                            sm.pillHeightPx,
                            sm.pillIconSizePx,
                            sm.pillTextSizeSp,
                            bgColor = 0x10FFFFFF
                        ) { callbacks.onSearchDevice(q) }
                    )
                }
            }

            // Filter installed apps instantaneously.
            val matches = if (q.isEmpty()) {
                allApps.take(if (wide) 8 else 6)
            } else {
                val lower = q.lowercase()
                allApps.filter {
                    it.label.lowercase().contains(lower) || it.packageName.lowercase().contains(lower)
                }
            }
            val nextPkgs = matches.map { it.packageName }
            if (nextPkgs == lastMatchPkgs) return
            lastMatchPkgs = nextPkgs

            appsGrid.removeAllViews()
            if (matches.isEmpty()) {
                emptyMsg.visibility = View.VISIBLE
                emptyMsg.text = context.getString(R.string.label_no_matching_apps, q)
                return
            }
            emptyMsg.visibility = View.GONE

            matches.forEachIndexed { idx, app ->
                val tile = getOrBuildTile(app)
                val col = idx % cols
                val lp = GridLayout.LayoutParams().apply {
                    width = cardW
                    height = cardH
                    setMargins(
                        if (col == 0) 0 else gap / 2,
                        gap / 2,
                        if (col == cols - 1) 0 else gap / 2,
                        gap / 2
                    )
                }
                appsGrid.addView(tile, lp)
            }
        }

        // Initial unfiltered suggestions grid.
        refreshResults("")

        inputEdit.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                refreshResults(s?.toString().orEmpty())
            }
            override fun afterTextChanged(s: Editable?) {}
        })

        inputEdit.setOnEditorActionListener { v, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH || actionId == EditorInfo.IME_ACTION_DONE) {
                val q = v.text?.toString()?.trim().orEmpty()
                if (q.isNotEmpty()) {
                    val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
                    imm?.hideSoftInputFromWindow(v.windowToken, 0)
                    val firstMatch = allApps.firstOrNull { it.label.equals(q, ignoreCase = true) }
                    if (firstMatch != null) {
                        callbacks.onLaunchApp(firstMatch)
                    } else {
                        callbacks.onSearchMedia(q)
                    }
                }
                true
            } else {
                false
            }
        }

        scroll.addView(body)
        shell.addView(scroll)
        backdrop.addView(
            shell,
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
        )

        return Controller(
            root = backdrop,
            pulseView = pulseView,
            micBtn = micBtn,
            inputEdit = inputEdit,
            statusLabel = statusLabel,
            clearBtn = clearBtn,
            defaultAccent = accent
        )
    }

    // Small uppercase section header with dynamic XML vector icon.
    private fun sectionLabel(context: Context, sm: LauncherMetrics.ScreenMetrics, iconRes: Int, title: String): LinearLayout {
        val iconSize = (sm.iconSmPx * 0.85f).toInt()
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(UiHelpers.dp(context, 4), sm.itemGapPx / 2, 0, sm.itemGapPx / 2)
            addView(
                UiHelpers.iconPx(context, iconRes, iconSize, UiHelpers.COLOR_TEXT_MUTED),
                LinearLayout.LayoutParams(iconSize, iconSize).apply {
                    marginEnd = (sm.itemGapPx * 0.7f).toInt()
                }
            )
            addView(UiHelpers.label(context, title.uppercase(), sm.captionTextSizeSp * 0.96f, UiHelpers.COLOR_TEXT_MUTED, bold = true))
        }
    }
}
