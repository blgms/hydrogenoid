package org.hydrogenoid.app.ui

import android.content.Context
import android.graphics.Color
import android.util.AttributeSet
import android.view.Gravity
import android.view.ScaleGestureDetector
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.view.doOnLayout
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import org.hydrogenoid.app.R
import org.hydrogenoid.app.music.Pattern

/**
 * Grille du séquenceur et panneau de vélocité. Les contrôles de transport
 * vivent dans la barre du haut (MainActivity).
 *
 * Interaction : un clic sur une cellule la sélectionne, crée la note si elle
 * est vide (aperçu sonore via le listener) et ouvre le panneau vertical de
 * vélocité à droite ; un second clic sur la cellule sélectionnée supprime la
 * note. Pincement horizontal pour zoomer le nombre d'étapes visibles
 * (16 étapes sur la largeur par défaut).
 */
class SequencerView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : LinearLayout(context, attrs) {

    interface Listener {
        /** Création, édition ou suppression (velocity = 0) d'une note. */
        fun onNoteChanged(step: Int, instrumentIndex: Int, velocity: Float)
        fun onPreviewRequested(instrumentIndex: Int, velocity: Float)
    }

    var listener: Listener? = null

    val currentPattern: Pattern?
        get() = pattern

    private var pattern: Pattern? = null
    private var instrumentNames: List<String> = emptyList()
    private var selectedStep = -1
    private var selectedInstrument = -1

    private val density = resources.displayMetrics.density
    private val cellHeight = (CELL_HEIGHT_DP * density).toInt()
    private val headerHeight = (HEADER_HEIGHT_DP * density).toInt()
    private val minColumnWidth = (MIN_COLUMN_DP * density).toInt()
    private val maxColumnWidth = (MAX_COLUMN_DP * density).toInt()
    private var columnWidth = (DEFAULT_COLUMN_DP * density).toInt()
    private var zoomInitialized = false
    private var pendingZoomFactor = 1f

    private val namesColumn: LinearLayout
    private val stepsRecycler: RecyclerView
    private lateinit var adapter: SequencerAdapter
    private val velocityPanel: LinearLayout
    private val velocitySlider: VerticalSliderView
    private val velocityValueText: TextView
    private val velocityInstrumentText: TextView

    private val scaleDetector = ScaleGestureDetector(context,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                pendingZoomFactor *= detector.scaleFactor
                return true
            }

            override fun onScaleEnd(detector: ScaleGestureDetector) {
                val newWidth = (columnWidth * pendingZoomFactor).toInt()
                    .coerceIn(minColumnWidth, maxColumnWidth)
                pendingZoomFactor = 1f
                if (newWidth != columnWidth) {
                    columnWidth = newWidth
                    adapter.setColumnWidth(newWidth)
                }
            }
        })

    init {
        orientation = VERTICAL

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
        stepsRecycler = RecyclerView(context).apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            layoutManager = LinearLayoutManager(context, LinearLayoutManager.HORIZONTAL, false)
            // Playhead mis à jour à chaque frame : pas d'animations concurrentes.
            itemAnimator = null
            setOnTouchListener { _, event ->
                scaleDetector.onTouchEvent(event)
                // Hors pincement, on laisse la RecyclerView gérer clics et scroll.
                scaleDetector.isInProgress
            }
            doOnLayout {
                if (!zoomInitialized && it.width > 0) {
                    zoomInitialized = true
                    // Par défaut : 16 étapes sur toute la largeur disponible.
                    columnWidth = (it.width / DEFAULT_VISIBLE_STEPS)
                        .coerceIn(minColumnWidth, maxColumnWidth)
                    this@SequencerView.adapter.setColumnWidth(columnWidth)
                }
            }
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
            setPadding(4, 8, 4, 8)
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
            textSize = 11f
            gravity = Gravity.CENTER
            maxLines = 2
        }
        velocityValueText = TextView(context).apply {
            textSize = 16f
            gravity = Gravity.CENTER
        }
        velocitySlider = VerticalSliderView(context).apply {
            setRange(MIN_VELOCITY, 1f, VELOCITY_STEP)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f,
            )
            onValueChange = { value -> onSliderValueChanged(value) }
        }
        velocityPanel.addView(closeButton)
        velocityPanel.addView(velocityInstrumentText)
        velocityPanel.addView(velocityValueText)
        velocityPanel.addView(velocitySlider)
        mainRow.addView(velocityPanel)

        addView(mainRow)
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

    /** Playhead synchronisé frame par frame (appelé depuis le Choreographer). */
    fun setPlayingStep(step: Int) = adapter.updatePlayhead(stepsRecycler, step)

    /** Efface toutes les notes du pattern courant (bouton ✕ de la barre du haut). */
    fun clearPattern() {
        pattern?.clear()
        hideVelocityPanel()
        adapter.notifyDataSetChanged()
    }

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
        showVelocityPanel(instrumentIndex, velocity)
    }

    private fun showVelocityPanel(instrumentIndex: Int, velocity: Float) {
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
        private const val CELL_HEIGHT_DP = 36
        private const val HEADER_HEIGHT_DP = 22
        private const val NAMES_WIDTH_DP = 88
        private const val VELOCITY_PANEL_WIDTH_DP = 64
        private const val DEFAULT_COLUMN_DP = 48
        private const val MIN_COLUMN_DP = 24
        private const val MAX_COLUMN_DP = 120
        private const val DEFAULT_VISIBLE_STEPS = 16
        private const val MIN_VELOCITY = 0.05f
        private const val VELOCITY_STEP = 0.05f
    }
}
