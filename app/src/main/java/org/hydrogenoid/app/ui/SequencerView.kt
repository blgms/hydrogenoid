package org.hydrogenoid.app.ui

import android.content.Context
import android.graphics.Color
import android.util.AttributeSet
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import org.hydrogenoid.app.R
import org.hydrogenoid.app.music.Pattern

/**
 * Grille du séquenceur et panneau de vélocité. Les contrôles de transport
 * vivent dans la barre du haut (MainActivity) ; cette vue ne gère que la
 * grille et l'édition des notes.
 *
 * Interaction : un clic sur une cellule la sélectionne, crée la note si elle
 * est vide (vélocité par défaut, avec aperçu sonore via le listener) et ouvre
 * le panneau vertical de vélocité à droite. Un second clic sur la cellule
 * sélectionnée supprime la note. Le panneau se ferme par sa croix.
 */
class SequencerView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : LinearLayout(context, attrs) {

    interface Listener {
        /** Création, édition ou suppression (velocity = 0) d'une note. */
        fun onNoteChanged(step: Int, instrumentIndex: Int, velocity: Float)
        fun onPreviewRequested(instrumentIndex: Int, velocity: Float)
        fun onPatternCleared()
    }

    var listener: Listener? = null

    val currentPattern: Pattern?
        get() = pattern

    private var pattern: Pattern? = null
    private var instrumentNames: List<String> = emptyList()
    private var selectedStep = -1
    private var selectedInstrument = -1

    private val density = resources.displayMetrics.density
    private val columnWidth = (COLUMN_WIDTH_DP * density).toInt()
    private val cellHeight = (CELL_HEIGHT_DP * density).toInt()
    private val headerHeight = (HEADER_HEIGHT_DP * density).toInt()

    private val namesColumn: LinearLayout
    private val adapter: SequencerAdapter
    private val velocityPanel: LinearLayout
    private val velocitySlider: VerticalSliderView
    private val velocityValueText: TextView
    private val velocityInstrumentText: TextView

    init {
        orientation = VERTICAL

        val hintRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        hintRow.addView(TextView(context).apply {
            text = context.getString(R.string.sequencer_hint)
            textSize = 11f
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        val clearButton = Button(context).apply {
            text = context.getString(R.string.sequencer_clear)
            textSize = 12f
        }
        hintRow.addView(clearButton)
        addView(hintRow)

        val mainRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f,
            )
        }

        val scrollView = ScrollView(context).apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
        }
        val gridRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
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
            // Le surlignage du pas de lecture notifie toutes les 60 ms : sans
            // animator, pas d'animations concurrentes (crashs "Inconsistency
            // detected" et scintillement du playhead).
            itemAnimator = null
        }
        adapter = SequencerAdapter(
            cellHeight, columnWidth, headerHeight,
            onCellClick = { step, index -> selectCell(step, index) },
        )
        stepsRecycler.adapter = adapter
        gridRow.addView(namesColumn)
        gridRow.addView(stepsRecycler)
        scrollView.addView(gridRow)
        mainRow.addView(scrollView)

        velocityPanel = LinearLayout(context).apply {
            orientation = VERTICAL
            visibility = GONE
            setBackgroundColor(Color.rgb(35, 35, 35))
            setPadding(8, 8, 8, 8)
            layoutParams = LinearLayout.LayoutParams(
                (VELOCITY_PANEL_WIDTH_DP * density).toInt(),
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
        }
        val closeButton = Button(context).apply {
            text = "✕"
            textSize = 12f
            contentDescription = context.getString(R.string.cd_close)
            setOnClickListener { hideVelocityPanel() }
        }
        velocityInstrumentText = TextView(context).apply {
            textSize = 12f
            gravity = Gravity.CENTER
            maxLines = 2
        }
        velocityValueText = TextView(context).apply {
            textSize = 16f
            gravity = Gravity.CENTER
        }
        velocitySlider = VerticalSliderView(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f,
            )
            onValueChange = { value -> onSliderValueChanged(value) }
        }
        val deleteButton = Button(context).apply {
            text = context.getString(R.string.sequencer_delete)
            textSize = 11f
            setOnClickListener { deleteSelectedNote() }
        }
        velocityPanel.addView(closeButton)
        velocityPanel.addView(velocityInstrumentText)
        velocityPanel.addView(velocityValueText)
        velocityPanel.addView(velocitySlider)
        velocityPanel.addView(deleteButton)
        mainRow.addView(velocityPanel)

        addView(mainRow)

        clearButton.setOnClickListener {
            pattern?.clear()
            adapter.notifyDataSetChanged()
            hideVelocityPanel()
            listener?.onPatternCleared()
        }
    }

    /** Attache un pattern et les noms d'instruments correspondants. */
    fun setPattern(pattern: Pattern, instrumentNames: List<String>) {
        this.pattern = pattern
        this.instrumentNames = instrumentNames
        adapter.pattern = pattern
        rebuildNames(instrumentNames)
        hideVelocityPanel()
    }

    fun refresh() {
        // Après un changement de signature/longueur, la sélection courante peut
        // pointer hors des nouvelles bornes : on ferme le panneau vélocité.
        hideVelocityPanel()
        adapter.notifyDataSetChanged()
    }

    fun refreshStep(step: Int) {
        if (step >= 0 && step < adapter.itemCount) adapter.notifyItemChanged(step)
    }

    fun setPlayingStep(step: Int) = adapter.setPlayingStep(step)

    private fun selectCell(step: Int, instrumentIndex: Int) {
        val pattern = pattern ?: return

        // Second clic sur la cellule déjà sélectionnée : suppression de la note.
        if (step == selectedStep && instrumentIndex == selectedInstrument &&
            velocityPanel.visibility == VISIBLE
        ) {
            pattern.setVelocity(step, instrumentIndex, 0f)
            adapter.notifyItemChanged(step)
            listener?.onNoteChanged(step, instrumentIndex, 0f)
            hideVelocityPanel()
            return
        }

        selectedStep = step
        selectedInstrument = instrumentIndex
        adapter.setSelection(step, instrumentIndex)

        var velocity = pattern.getVelocity(step, instrumentIndex)
        if (velocity <= 0f) {
            velocity = Pattern.DEFAULT_VELOCITY
            pattern.setVelocity(step, instrumentIndex, velocity)
            listener?.onNoteChanged(step, instrumentIndex, velocity)
            adapter.notifyItemChanged(step)
        }
        listener?.onPreviewRequested(instrumentIndex, velocity)
        showVelocityPanel(step, instrumentIndex, velocity)
    }

    private fun showVelocityPanel(step: Int, instrumentIndex: Int, velocity: Float) {
        velocityInstrumentText.text = instrumentNames.getOrElse(instrumentIndex) { "" }
        velocityValueText.text = context.getString(R.string.sequencer_velocity_format, velocity)
        velocitySlider.setValue(velocity)
        velocityPanel.visibility = VISIBLE
    }

    private fun hideVelocityPanel() {
        velocityPanel.visibility = GONE
        selectedStep = -1
        selectedInstrument = -1
        adapter.setSelection(-1, -1)
    }

    private fun onSliderValueChanged(value: Float) {
        val pattern = pattern ?: return
        if (selectedStep < 0 || selectedInstrument < 0) return
        pattern.setVelocity(selectedStep, selectedInstrument, value)
        velocityValueText.text = context.getString(R.string.sequencer_velocity_format, value)
        adapter.notifyItemChanged(selectedStep)
        listener?.onNoteChanged(selectedStep, selectedInstrument, value)
    }

    private fun deleteSelectedNote() {
        val pattern = pattern ?: return
        if (selectedStep < 0 || selectedInstrument < 0) return
        pattern.setVelocity(selectedStep, selectedInstrument, 0f)
        adapter.notifyItemChanged(selectedStep)
        listener?.onNoteChanged(selectedStep, selectedInstrument, 0f)
        hideVelocityPanel()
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

    companion object {
        private const val COLUMN_WIDTH_DP = 48
        private const val CELL_HEIGHT_DP = 36
        private const val HEADER_HEIGHT_DP = 22
        private const val NAMES_WIDTH_DP = 88
        private const val VELOCITY_PANEL_WIDTH_DP = 84
    }
}
