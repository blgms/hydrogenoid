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
 * contenant une cellule par instrument. Défilement horizontal pour les
 * étapes, vertical pris en charge par le ScrollView parent.
 */
class SequencerAdapter(
    private val cellHeight: Int,
    private val columnWidth: Int,
    private val headerHeight: Int,
    private val onCellClick: (step: Int, instrumentIndex: Int) -> Unit,
) : RecyclerView.Adapter<SequencerAdapter.ColumnViewHolder>() {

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
        val barStart = position % pattern.stepsPerBar == 0

        holder.header.text = (position + 1).toString()
        if (position == playingStep) {
            holder.header.setBackgroundColor(COLOR_ACCENT)
            holder.header.setTextColor(Color.BLACK)
        } else {
            holder.header.setBackgroundColor(Color.TRANSPARENT)
            holder.header.setTextColor(if (barStart) COLOR_ACCENT else COLOR_TEXT)
        }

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

    fun setSelection(step: Int, instrumentIndex: Int) {
        val previousStep = selectedStep
        selectedStep = step
        selectedInstrument = instrumentIndex
        if (previousStep >= 0 && previousStep < itemCount && previousStep != step) {
            notifyItemChanged(previousStep)
        }
        if (step >= 0 && step < itemCount) notifyItemChanged(step)
    }

    fun setPlayingStep(step: Int) {
        if (step == playingStep) return
        val previous = playingStep
        playingStep = step
        if (previous >= 0 && previous < itemCount) notifyItemChanged(previous)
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
