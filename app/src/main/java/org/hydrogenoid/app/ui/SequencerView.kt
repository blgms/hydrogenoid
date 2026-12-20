package org.hydrogenoid.app.ui

import android.content.Context
import android.util.AttributeSet
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.slider.Slider
import org.hydrogenoid.app.R
import org.hydrogenoid.app.music.Pattern

/**
 * Vue complète du séquenceur : contrôles de transport (lecture, tempo,
 * signature rythmique, nombre de mesures) et grille des pas. La colonne des
 * noms d'instruments reste fixe ; les étapes défilent horizontalement et la
 * grille entière défile verticalement dans un ScrollView commun.
 *
 * Un appui sur une cellule active/désactive la note ; un appui long ouvre
 * le réglage de vélocité.
 */
class SequencerView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : LinearLayout(context, attrs) {

    interface Listener {
        fun onTempoChanged(bpm: Float)
        fun onPlayRequested()
        fun onStopRequested()
        fun onPatternChanged()
    }

    var listener: Listener? = null

    val currentPattern: Pattern?
        get() = pattern

    private var pattern: Pattern? = null
    private var playing = false
    private var updatingSpinners = false

    private val density = resources.displayMetrics.density
    private val columnWidth = (COLUMN_WIDTH_DP * density).toInt()
    private val cellHeight = (CELL_HEIGHT_DP * density).toInt()
    private val headerHeight = (HEADER_HEIGHT_DP * density).toInt()

    private val playButton: Button
    private val numeratorSpinner: Spinner
    private val denominatorSpinner: Spinner
    private val barsSpinner: Spinner
    private val namesColumn: LinearLayout
    private val adapter: SequencerAdapter

    init {
        orientation = VERTICAL

        val transportRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        playButton = Button(context).apply {
            text = context.getString(R.string.sequencer_play)
        }
        val tempoText = TextView(context).apply {
            text = context.getString(R.string.sequencer_tempo_format, DEFAULT_TEMPO)
            textSize = 14f
            setPadding(12, 0, 12, 0)
        }
        val tempoSlider = Slider(context).apply {
            valueFrom = MIN_TEMPO
            valueTo = MAX_TEMPO
            stepSize = 1f
            value = DEFAULT_TEMPO.toFloat()
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            addOnChangeListener { _, value, fromUser ->
                if (fromUser) {
                    tempoText.text = context.getString(R.string.sequencer_tempo_format, value.toInt())
                    listener?.onTempoChanged(value)
                }
            }
        }
        transportRow.addView(playButton)
        transportRow.addView(tempoText)
        transportRow.addView(tempoSlider)
        addView(transportRow)

        val signatureRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        numeratorSpinner = makeSpinner((1..Pattern.MAX_NUMERATOR).map { it.toString() })
        denominatorSpinner = makeSpinner(Pattern.ALLOWED_DENOMINATORS.map { it.toString() })
        barsSpinner = makeSpinner((1..Pattern.MAX_BARS).map { it.toString() })
        val clearButton = Button(context).apply {
            text = context.getString(R.string.sequencer_clear)
        }
        signatureRow.addView(numeratorSpinner)
        signatureRow.addView(TextView(context).apply { text = "/" })
        signatureRow.addView(denominatorSpinner)
        signatureRow.addView(TextView(context).apply {
            text = "×"
            setPadding(12, 0, 4, 0)
        })
        signatureRow.addView(barsSpinner)
        signatureRow.addView(TextView(context).apply {
            text = context.getString(R.string.sequencer_bars_label)
            setPadding(4, 0, 12, 0)
        })
        signatureRow.addView(clearButton)
        addView(signatureRow)

        val signatureListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                if (!updatingSpinners) applySignature()
            }

            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
        numeratorSpinner.onItemSelectedListener = signatureListener
        denominatorSpinner.onItemSelectedListener = signatureListener
        barsSpinner.onItemSelectedListener = signatureListener

        val scrollView = ScrollView(context).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        val gridRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
        }
        namesColumn = LinearLayout(context).apply {
            orientation = VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                (NAMES_WIDTH_DP * density).toInt(),
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        }
        val stepsRecycler = RecyclerView(context).apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            layoutManager = LinearLayoutManager(context, LinearLayoutManager.HORIZONTAL, false)
        }
        adapter = SequencerAdapter(
            cellHeight, columnWidth, headerHeight,
            onCellClick = { step, index -> toggleCell(step, index) },
            onCellLongClick = { step, index -> showVelocityDialog(step, index) },
        )
        stepsRecycler.adapter = adapter
        gridRow.addView(namesColumn)
        gridRow.addView(stepsRecycler)
        scrollView.addView(gridRow)
        addView(scrollView)

        playButton.setOnClickListener {
            setPlaying(!playing)
            if (playing) listener?.onPlayRequested() else listener?.onStopRequested()
        }
        clearButton.setOnClickListener {
            pattern?.clear()
            adapter.notifyDataSetChanged()
            listener?.onPatternChanged()
        }
    }

    /** Nouvelle grille pour le kit courant ; réinitialise la signature à 4/4, 1 mesure. */
    fun setKit(instruments: List<Pair<Int, String>>) {
        pattern = Pattern(instruments.map { it.first })
        adapter.pattern = pattern
        rebuildNames(instruments.map { it.second })
        updatingSpinners = true
        numeratorSpinner.setSelection(DEFAULT_NUMERATOR - 1)
        denominatorSpinner.setSelection(Pattern.ALLOWED_DENOMINATORS.indexOf(DEFAULT_DENOMINATOR))
        barsSpinner.setSelection(0)
        updatingSpinners = false
        setPlaying(false)
        adapter.setPlayingStep(-1)
    }

    fun setPlaying(playing: Boolean) {
        this.playing = playing
        playButton.text = context.getString(
            if (playing) R.string.sequencer_stop else R.string.sequencer_play
        )
    }

    fun setPlayingStep(step: Int) = adapter.setPlayingStep(step)

    private fun makeSpinner(values: List<String>): Spinner =
        Spinner(context).apply {
            adapter = ArrayAdapter(context, android.R.layout.simple_spinner_item, values).apply {
                setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
            }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        }

    private fun rebuildNames(names: List<String>) {
        namesColumn.removeAllViews()
        namesColumn.addView(TextView(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, headerHeight,
            )
            gravity = Gravity.CENTER_VERTICAL
            textSize = 10f
            text = context.getString(R.string.sequencer_instrument_header)
        })
        for (name in names) {
            namesColumn.addView(TextView(context).apply {
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, cellHeight,
                )
                gravity = Gravity.CENTER_VERTICAL
                textSize = 12f
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                setPadding(6, 0, 6, 0)
                text = name
            })
        }
    }

    private fun applySignature() {
        val pattern = pattern ?: return
        val numerator = numeratorSpinner.selectedItem.toString().toInt()
        val denominator = denominatorSpinner.selectedItem.toString().toInt()
        val bars = barsSpinner.selectedItem.toString().toInt()
        if (numerator == pattern.numerator &&
            denominator == pattern.denominator &&
            bars == pattern.bars
        ) return
        pattern.setTimeSignature(numerator, denominator, bars)
        adapter.notifyDataSetChanged()
        listener?.onPatternChanged()
    }

    private fun toggleCell(step: Int, instrumentIndex: Int) {
        val pattern = pattern ?: return
        val current = pattern.getVelocity(step, instrumentIndex)
        pattern.setVelocity(
            step, instrumentIndex,
            if (current > 0f) 0f else Pattern.DEFAULT_VELOCITY,
        )
        adapter.notifyItemChanged(step)
        listener?.onPatternChanged()
    }

    private fun showVelocityDialog(step: Int, instrumentIndex: Int) {
        val pattern = pattern ?: return
        val current = pattern.getVelocity(step, instrumentIndex)
            .let { if (it > 0f) it else Pattern.DEFAULT_VELOCITY }

        val valueText = TextView(context).apply {
            gravity = Gravity.CENTER
            text = context.getString(R.string.sequencer_velocity_format, current)
        }
        val slider = Slider(context).apply {
            valueFrom = MIN_VELOCITY
            valueTo = 1f
            stepSize = VELOCITY_STEP
            value = ValueSnap.snap(current, MIN_VELOCITY, 1f, VELOCITY_STEP)
            addOnChangeListener { _, value, _ ->
                valueText.text = context.getString(R.string.sequencer_velocity_format, value)
            }
        }
        val container = LinearLayout(context).apply {
            orientation = VERTICAL
            setPadding(48, 24, 48, 0)
            addView(valueText)
            addView(slider, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ))
        }
        AlertDialog.Builder(context)
            .setTitle(R.string.sequencer_velocity_title)
            .setView(container)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                pattern.setVelocity(step, instrumentIndex, slider.value)
                adapter.notifyItemChanged(step)
                listener?.onPatternChanged()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .setNeutralButton(R.string.sequencer_delete) { _, _ ->
                pattern.setVelocity(step, instrumentIndex, 0f)
                adapter.notifyItemChanged(step)
                listener?.onPatternChanged()
            }
            .show()
    }

    companion object {
        private const val COLUMN_WIDTH_DP = 48
        private const val CELL_HEIGHT_DP = 40
        private const val HEADER_HEIGHT_DP = 24
        private const val NAMES_WIDTH_DP = 88
        private const val DEFAULT_TEMPO = 120
        private const val MIN_TEMPO = 40f
        private const val MAX_TEMPO = 240f
        private const val DEFAULT_NUMERATOR = 4
        private const val DEFAULT_DENOMINATOR = 4
        private const val MIN_VELOCITY = 0.05f
        private const val VELOCITY_STEP = 0.05f
    }
}
