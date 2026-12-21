package org.hydrogenoid.app.ui

import android.content.res.ColorStateList
import android.graphics.Color
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import androidx.appcompat.content.res.AppCompatResources
import androidx.recyclerview.widget.RecyclerView
import org.hydrogenoid.app.R
import org.hydrogenoid.app.drumkit.DrumkitInstrument
import org.hydrogenoid.app.drumkit.PanMapping

data class StripState(val volume: Float, val pan: Float, val muted: Boolean, val soloed: Boolean)

/**
 * Console de mixage : la piste maître puis un strip vertical par instrument
 * (nom vertical, volume, potentiomètre de panoramique, effets placeholder,
 * solo/mute). Défilement horizontal.
 */
class MixerAdapter(private val listener: Listener) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    interface Listener {
        fun onMasterVolume(volume: Float)
        fun onMonoChanged(mono: Boolean)
        fun onInstrumentChanged(instrumentIndex: Int)
    }

    var instruments: List<DrumkitInstrument> = emptyList()
        set(value) {
            field = value
            volumes.clear()
            pans.clear()
            mutes.clear()
            solos.clear()
            masterVolume = 1f
            mono = false
            notifyDataSetChanged()
        }

    private val volumes = mutableMapOf<Int, Float>()
    private val pans = mutableMapOf<Int, Float>()
    private val mutes = mutableMapOf<Int, Boolean>()
    private val solos = mutableMapOf<Int, Boolean>()
    private var masterVolume = 1f
    private var mono = false

    fun stateOf(instrumentIndex: Int): StripState {
        val instrument = instruments[instrumentIndex]
        return StripState(
            volume = volumes[instrument.id] ?: instrument.volume,
            pan = pans[instrument.id] ?: PanMapping.toPan(instrument.panL, instrument.panR),
            muted = mutes[instrument.id] ?: instrument.isMuted,
            soloed = solos[instrument.id] ?: false,
        )
    }

    override fun getItemCount(): Int = instruments.size + 1

    override fun getItemViewType(position: Int): Int =
        if (position == 0) TYPE_MASTER else TYPE_STRIP

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val layout = if (viewType == TYPE_MASTER) R.layout.item_mixer_master else R.layout.item_mixer_strip
        val view = LayoutInflater.from(parent.context).inflate(layout, parent, false)
        return if (viewType == TYPE_MASTER) MasterHolder(view) else StripHolder(view)
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        if (holder is MasterHolder) holder.bind()
        else (holder as StripHolder).bind(position - 1)
    }

    inner class MasterHolder(view: View) : RecyclerView.ViewHolder(view) {
        private val label: VerticalLabelView = view.findViewById(R.id.mixerName)
        private val volume: VerticalSliderView = view.findViewById(R.id.mixerVolume)
        private val monoButton: Button = view.findViewById(R.id.mixerMono)

        fun bind() {
            label.text = "MASTER"
            monoButton.setTextColor(Color.WHITE)
            volume.setRange(0f, 1.5f, 0.05f)
            volume.setValue(masterVolume)
            volume.onValueChange = { value ->
                masterVolume = value
                listener.onMasterVolume(value)
            }
            monoButton.setOnClickListener {
                mono = !mono
                updateMonoButton()
                listener.onMonoChanged(mono)
            }
            updateMonoButton()
        }

        private fun updateMonoButton() {
            monoButton.backgroundTintList = ColorStateList.valueOf(
                if (mono) COLOR_ACCENT else COLOR_INACTIVE,
            )
        }
    }

    inner class StripHolder(view: View) : RecyclerView.ViewHolder(view) {
        private val label: VerticalLabelView = view.findViewById(R.id.mixerName)
        private val volume: VerticalSliderView = view.findViewById(R.id.mixerVolume)
        private val pan: KnobView = view.findViewById(R.id.mixerPan)
        private val soloButton: Button = view.findViewById(R.id.mixerSolo)
        private val muteButton: Button = view.findViewById(R.id.mixerMute)

        fun bind(instrumentIndex: Int) {
            val instrument = instruments[instrumentIndex]
            val state = stateOf(instrumentIndex)
            label.text = instrument.name

            volume.setRange(0f, 1.5f, 0.05f)
            volume.setValue(ValueSnap.snap(state.volume, 0f, 1.5f, 0.05f))
            volume.onValueChange = { value ->
                volumes[instrument.id] = value
                listener.onInstrumentChanged(instrumentIndex)
            }

            pan.setValue(state.pan)
            pan.onValueChange = { value ->
                pans[instrument.id] = value
                listener.onInstrumentChanged(instrumentIndex)
            }

            soloButton.setOnClickListener {
                solos[instrument.id] = !stateOf(instrumentIndex).soloed
                updateToggleButtons(instrumentIndex)
                listener.onInstrumentChanged(instrumentIndex)
            }
            muteButton.setOnClickListener {
                mutes[instrument.id] = !stateOf(instrumentIndex).muted
                updateToggleButtons(instrumentIndex)
                listener.onInstrumentChanged(instrumentIndex)
            }
            updateToggleButtons(instrumentIndex)
        }

        private fun updateToggleButtons(instrumentIndex: Int) {
            val state = stateOf(instrumentIndex)
            val context = itemView.context
            // Solo sur fond jaune, mute sur fond rouge (discret au repos,
            // franc une fois engagé), comme le bouton d'enregistrement.
            soloButton.backgroundTintList = null
            soloButton.background = AppCompatResources.getDrawable(
                context,
                if (state.soloed) R.drawable.bg_button_solo_active else R.drawable.bg_button_solo_idle,
            )
            soloButton.setTextColor(if (state.soloed) Color.BLACK else Color.WHITE)
            muteButton.backgroundTintList = null
            muteButton.background = AppCompatResources.getDrawable(
                context,
                if (state.muted) R.drawable.bg_button_mute_active else R.drawable.bg_button_mute_idle,
            )
            muteButton.setTextColor(Color.WHITE)
        }
    }

    companion object {
        private const val TYPE_MASTER = 0
        private const val TYPE_STRIP = 1
        private val COLOR_ACCENT = Color.rgb(255, 152, 0)
        private val COLOR_INACTIVE = Color.rgb(70, 70, 70)
    }
}
