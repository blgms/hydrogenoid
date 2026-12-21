package org.hydrogenoid.app.ui

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import org.hydrogenoid.app.music.Pattern

/**
 * Adaptateur de la grille du séquenceur : un item par étape (colonne),
 * contenant une cellule par instrument. Largeur de colonne dynamique
 * (pinch-to-zoom) ; le playhead est mis à jour sans rebind via
 * [updatePlayhead] pour rester synchronisé avec l'audio.
 */
class SequencerAdapter(
    private val cellHeight: Int,
    columnWidth: Int,
    private val headerHeight: Int,
    private val onCellClick: (step: Int, instrumentIndex: Int) -> Unit,
) : RecyclerView.Adapter<SequencerAdapter.ColumnViewHolder>() {

    var columnWidth: Int = columnWidth
        private set

    var pattern: Pattern? = null
        set(value) {
            field = value
            playingStep = -1
            selectedStep = -1
            selectedInstrument = -1
            notifyDataSetChanged()
        }

    private var playingStep: Int = -1
    private var selectedStep: Int = -1
    private var selectedInstrument: Int = -1

    override fun getItemCount(): Int = pattern?.totalSteps ?: 0

    fun setColumnWidth(width: Int) {
        if (width == columnWidth) return
        columnWidth = width
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ColumnViewHolder {
        val column = LinearLayout(parent.context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = ViewGroup.LayoutParams(columnWidth, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        val header = TextView(parent.context).apply {
            layoutParams = LinearLayout.LayoutParams(columnWidth, headerHeight)
            gravity = Gravity.CENTER
            textSize = 10f
        }
        val cells = LinearLayout(parent.context).apply {
            orientation = LinearLayout.VERTICAL
        }
        column.addView(header)
        column.addView(cells)
        return ColumnViewHolder(column, header, cells)
    }

    override fun onBindViewHolder(holder: ColumnViewHolder, position: Int) {
        val pattern = pattern ?: return
        holder.itemView.layoutParams.width = columnWidth
        holder.header.layoutParams.width = columnWidth
        bindHeader(holder, position)

        val barStart = position % pattern.stepsPerBar == 0
        holder.cells.removeAllViews()
        for (index in pattern.instrumentIds.indices) {
            val velocity = pattern.getVelocity(position, index)
            val selected = position == selectedStep && index == selectedInstrument
            val cell = View(holder.cells.context).apply {
                layoutParams = LinearLayout.LayoutParams(columnWidth - 4, cellHeight - 4).apply {
                    setMargins(2, 2, 2, 2)
                }
                background = cellBackground(velocity, barStart, selected)
                setOnClickListener { onCellClick(position, index) }
            }
            holder.cells.addView(cell)
        }
    }

    /** Couleurs de l'en-tête de colonne, sans déclencher de rebind. */
    fun bindHeader(holder: ColumnViewHolder, position: Int) {
        val pattern = pattern ?: return
        val barStart = position % pattern.stepsPerBar == 0
        holder.header.text = (position + 1).toString()
        holder.header.layoutParams.width = columnWidth
        if (position == playingStep) {
            holder.header.setBackgroundColor(COLOR_ACCENT)
            holder.header.setTextColor(Color.BLACK)
        } else {
            holder.header.setBackgroundColor(Color.TRANSPARENT)
            holder.header.setTextColor(if (barStart) COLOR_ACCENT else COLOR_TEXT)
        }
    }

    /**
     * Met à jour le playhead en retouchant uniquement les en-têtes visibles :
     * pas de notifyItemChanged, donc pas de passe de layout — synchronisé avec
     * la frame audio lue par la vue.
     */
    fun updatePlayhead(recyclerView: RecyclerView, newStep: Int) {
        if (newStep == playingStep) return
        val previous = playingStep
        playingStep = newStep
        for (position in intArrayOf(previous, newStep)) {
            if (position >= 0 && position < itemCount) {
                val holder = recyclerView.findViewHolderForAdapterPosition(position)
                    as? ColumnViewHolder
                if (holder != null) bindHeader(holder, position)
            }
        }
    }

    fun setSelection(step: Int, instrumentIndex: Int) {
        val previousStep = selectedStep
        selectedStep = step
        selectedInstrument = instrumentIndex
        if (previousStep >= 0 && previousStep < itemCount && previousStep != step) {
            notifyItemChanged(previousStep)
        }
        if (step >= 0 && step < itemCount) notifyItemChanged(step)
    }

    private fun cellBackground(velocity: Float, barStart: Boolean, selected: Boolean): GradientDrawable {
        val color = when {
            velocity > 0f -> Color.argb((255 * (0.35f + 0.65f * velocity)).toInt(), 255, 152, 0)
            barStart -> COLOR_CELL_BAR
            else -> COLOR_CELL
        }
        return GradientDrawable().apply {
            setColor(color)
            cornerRadius = 6f
            if (selected) setStroke(4, COLOR_SELECTION)
        }
    }

    class ColumnViewHolder(
        view: View,
        val header: TextView,
        val cells: LinearLayout,
    ) : RecyclerView.ViewHolder(view)

    companion object {
        private val COLOR_ACCENT = Color.rgb(255, 152, 0)
        private val COLOR_TEXT = Color.rgb(200, 200, 200)
        private val COLOR_CELL = Color.rgb(50, 50, 50)
        private val COLOR_CELL_BAR = Color.rgb(75, 75, 75)
        private val COLOR_SELECTION = Color.rgb(255, 255, 255)
    }
}
