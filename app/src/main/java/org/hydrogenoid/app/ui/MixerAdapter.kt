package org.hydrogenoid.app.ui

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.slider.Slider
import org.hydrogenoid.app.R
import org.hydrogenoid.app.drumkit.DrumkitInstrument
import org.hydrogenoid.app.drumkit.PanMapping

/**
 * Liste de mixage : volume, panoramique et mute par instrument.
 * Les réglages sont conservés lors du défilement de la liste.
 */
class MixerAdapter(
    private val onChange: (instrument: DrumkitInstrument, volume: Float, pan: Float, muted: Boolean) -> Unit,
) : RecyclerView.Adapter<MixerAdapter.MixerViewHolder>() {

    var instruments: List<DrumkitInstrument> = emptyList()
        set(value) {
            field = value
            notifyDataSetChanged()
        }

    private val volumes = mutableMapOf<Int, Float>()
    private val pans = mutableMapOf<Int, Float>()
    private val mutes = mutableMapOf<Int, Boolean>()

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): MixerViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_mixer, parent, false)
        return MixerViewHolder(view)
    }

    override fun onBindViewHolder(holder: MixerViewHolder, position: Int) {
        holder.bind(instruments[position])
    }

    override fun getItemCount(): Int = instruments.size

    inner class MixerViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        private val nameText: TextView = view.findViewById(R.id.mixerName)
        private val volumeSlider: Slider = view.findViewById(R.id.mixerVolume)
        private val panSlider: Slider = view.findViewById(R.id.mixerPan)
        private val muteCheckBox: CheckBox = view.findViewById(R.id.mixerMute)

        fun bind(instrument: DrumkitInstrument) {
            nameText.text = instrument.name

            val volume = volumes[instrument.id] ?: instrument.volume
            val pan = pans[instrument.id] ?: PanMapping.toPan(instrument.panL, instrument.panR)
            val muted = mutes[instrument.id] ?: instrument.isMuted

            volumeSlider.clearOnChangeListeners()
            panSlider.clearOnChangeListeners()
            muteCheckBox.setOnCheckedChangeListener(null)

            volumeSlider.value = volume.coerceIn(0f, 1.5f)
            panSlider.value = pan
            muteCheckBox.isChecked = muted

            volumeSlider.addOnChangeListener { _, value, _ ->
                volumes[instrument.id] = value
                notifyChange(instrument)
            }
            panSlider.addOnChangeListener { _, value, _ ->
                pans[instrument.id] = value
                notifyChange(instrument)
            }
            muteCheckBox.setOnCheckedChangeListener { _, isChecked ->
                mutes[instrument.id] = isChecked
                notifyChange(instrument)
            }
        }

        private fun notifyChange(instrument: DrumkitInstrument) {
            onChange(
                instrument,
                volumes[instrument.id] ?: instrument.volume,
                pans[instrument.id] ?: PanMapping.toPan(instrument.panL, instrument.panR),
                mutes[instrument.id] ?: instrument.isMuted,
            )
        }
    }
}
