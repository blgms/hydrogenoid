package org.hydrogenoid.app.ui

import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import androidx.recyclerview.widget.RecyclerView
import org.hydrogenoid.app.R
import org.hydrogenoid.app.drumkit.DrumkitInstrument

/**
 * Grille de pads tactiles. La vélocité dépend de la position du doigt dans le
 * pad : en haut = fort (1.0), en bas = doux (0.05).
 */
class PadsAdapter(
    private val onPad: (instrument: DrumkitInstrument, velocity: Float) -> Unit,
) : RecyclerView.Adapter<PadsAdapter.PadViewHolder>() {

    var instruments: List<DrumkitInstrument> = emptyList()
        set(value) {
            field = value
            notifyDataSetChanged()
        }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): PadViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_pad, parent, false)
        return PadViewHolder(view)
    }

    override fun onBindViewHolder(holder: PadViewHolder, position: Int) {
        holder.bind(instruments[position])
    }

    override fun getItemCount(): Int = instruments.size

    inner class PadViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        private val padButton: Button = view.findViewById(R.id.padButton)

        fun bind(instrument: DrumkitInstrument) {
            padButton.text = instrument.name
            padButton.setOnTouchListener { view, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        view.isPressed = true
                        val velocity = (1f - event.y / view.height.toFloat())
                            .coerceIn(MIN_VELOCITY, 1f)
                        onPad(instrument, velocity)
                        true
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        view.isPressed = false
                        true
                    }
                    else -> false
                }
            }
        }
    }

    companion object {
        const val MIN_VELOCITY = 0.05f
    }
}
