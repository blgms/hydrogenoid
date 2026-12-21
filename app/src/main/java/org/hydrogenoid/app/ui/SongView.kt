package org.hydrogenoid.app.ui

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.util.AttributeSet
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.appcompat.content.res.AppCompatResources
import androidx.appcompat.widget.AppCompatButton
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import org.hydrogenoid.app.R
import org.hydrogenoid.app.music.Pattern
import org.hydrogenoid.app.music.Song

class SongView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : LinearLayout(context, attrs) {

    interface Listener {
        fun onAddSegmentRequested()
        fun onDeleteSegmentRequested(index: Int)
        fun onMoveSegmentRequested(index: Int, direction: Int)
        fun onPatternRequested(index: Int)
        fun onRepetitionsRequested(index: Int)
    }

    var listener: Listener? = null

    private val density = resources.displayMetrics.density
    private var song: Song? = null
    private var patterns: List<Pattern> = emptyList()
    private var selectedIndex = -1
    private var playingIndex = -1
    private var playingRepetition = -1
    private var playingStep = -1

    private val statusText: TextView
    private val progressBar: ProgressBar
    private val recyclerView: RecyclerView
    private val adapter: SongAdapter
    private val deleteButton: AppCompatButton
    private val leftButton: AppCompatButton
    private val rightButton: AppCompatButton

    init {
        orientation = VERTICAL
        setPadding(dp(8), dp(8), dp(8), dp(8))

        val toolbar = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        toolbar.addView(TextView(context).apply {
            text = context.getString(R.string.tab_chanson)
            textSize = 16f
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        toolbar.addView(toolButton("+", R.string.cd_song_add) {
            listener?.onAddSegmentRequested()
        })
        leftButton = toolButton("◀", R.string.cd_song_move_left) {
            if (selectedIndex >= 0) listener?.onMoveSegmentRequested(selectedIndex, -1)
        }
        rightButton = toolButton("▶", R.string.cd_song_move_right) {
            if (selectedIndex >= 0) listener?.onMoveSegmentRequested(selectedIndex, 1)
        }
        deleteButton = toolButton("✕", R.string.cd_song_delete) {
            if (selectedIndex >= 0) listener?.onDeleteSegmentRequested(selectedIndex)
        }
        toolbar.addView(leftButton)
        toolbar.addView(rightButton)
        toolbar.addView(deleteButton)
        addView(toolbar, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        ))

        statusText = TextView(context).apply {
            textSize = 13f
            setPadding(0, dp(8), 0, dp(4))
            maxLines = 2
        }
        addView(statusText, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        ))

        progressBar = ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
            visibility = GONE
            max = 1
        }
        addView(progressBar, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        ))

        recyclerView = RecyclerView(context).apply {
            layoutManager = LinearLayoutManager(context, LinearLayoutManager.HORIZONTAL, false)
            itemAnimator = null
        }
        adapter = SongAdapter()
        recyclerView.adapter = adapter
        addView(recyclerView, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            0,
            1f,
        ))
        updateToolbarState()
        updateStatus()
    }

    fun selectedSegment(): Int = selectedIndex

    fun setSelectedSegment(index: Int) {
        if (song?.segments?.indices?.contains(index) == true) {
            selectedIndex = index
            adapter.notifyDataSetChanged()
            recyclerView.smoothScrollToPosition(index)
            updateToolbarState()
            updateStatus()
        }
    }

    fun setSong(song: Song, patterns: List<Pattern>) {
        this.song = song
        this.patterns = patterns
        selectedIndex = if (song.segments.isEmpty()) {
            -1
        } else {
            selectedIndex.coerceIn(0, song.segments.lastIndex)
        }
        if (playingIndex !in song.segments.indices) {
            playingIndex = -1
            playingRepetition = -1
            playingStep = -1
        }
        adapter.notifyDataSetChanged()
        updateToolbarState()
        updateProgress()
        updateStatus()
    }

    fun setPlaybackPosition(segmentIndex: Int, repetitionIndex: Int, step: Int) {
        val previousIndex = playingIndex
        val previousRepetition = playingRepetition
        playingIndex = segmentIndex
        playingRepetition = repetitionIndex
        playingStep = step
        if (previousIndex != segmentIndex || previousRepetition != repetitionIndex) {
            adapter.updatePlayhead(recyclerView, previousIndex, segmentIndex)
            if (segmentIndex >= 0) recyclerView.smoothScrollToPosition(segmentIndex)
        }
        updateProgress()
        updateStatus()
    }

    private fun toolButton(
        label: String,
        description: Int,
        action: () -> Unit,
    ): AppCompatButton = AppCompatButton(context).apply {
        text = label
        textSize = 16f
        setAllCaps(false)
        setTextColor(Color.WHITE)
        setMinimumWidth(0)
        setMinimumHeight(0)
        setPadding(dp(4), 0, dp(4), 0)
        backgroundTintList = null
        background = AppCompatResources.getDrawable(context, R.drawable.bg_button_small)
        contentDescription = context.getString(description)
        layoutParams = LinearLayout.LayoutParams(dp(44), dp(40)).apply {
            setMargins(dp(2), 0, dp(2), 0)
        }
        setOnClickListener { action() }
    }

    private fun selectSegment(index: Int) {
        if (song?.segments?.indices?.contains(index) != true) return
        selectedIndex = index
        adapter.notifyDataSetChanged()
        recyclerView.smoothScrollToPosition(index)
        updateToolbarState()
        updateStatus()
    }

    private fun updateToolbarState() {
        val hasSelection = selectedIndex >= 0 && selectedIndex < (song?.segments?.size ?: 0)
        deleteButton.isEnabled = hasSelection
        leftButton.isEnabled = hasSelection && selectedIndex > 0
        rightButton.isEnabled = hasSelection && selectedIndex < (song?.segments?.size ?: 0) - 1
    }

    private fun updateProgress() {
        val segment = song?.segments?.getOrNull(playingIndex)
        val pattern = segment?.let { patterns.getOrNull(it.patternIndex) }
        if (segment == null || pattern == null || playingStep < 0) {
            progressBar.visibility = GONE
            return
        }
        progressBar.visibility = VISIBLE
        progressBar.max = pattern.totalSteps
        progressBar.progress = (playingStep + 1).coerceIn(0, pattern.totalSteps)
    }

    private fun updateStatus() {
        val currentSong = song
        if (currentSong == null || currentSong.segments.isEmpty()) {
            statusText.text = context.getString(R.string.song_empty)
            return
        }
        val playingSegment = currentSong.segments.getOrNull(playingIndex)
        if (playingSegment != null && playingStep >= 0) {
            val pattern = patterns.getOrNull(playingSegment.patternIndex)
            statusText.text = context.getString(
                R.string.song_playback_status,
                playingIndex + 1,
                currentSong.segments.size,
                patternDisplayName(playingSegment.patternIndex),
                playingRepetition + 1,
                playingSegment.repetitions,
                playingStep + 1,
                pattern?.totalSteps ?: 0,
            )
        } else {
            val selected = currentSong.segments.getOrNull(selectedIndex)
            statusText.text = context.getString(
                R.string.song_idle_status,
                currentSong.segments.size,
                selectedIndex + 1,
                selected?.patternIndex?.let { patternDisplayName(it) } ?: "—",
            )
        }
    }

    private fun patternDisplayName(index: Int): String =
        patterns.getOrNull(index)?.name
            ?: context.getString(R.string.pattern_name_format, index + 1)

    private fun dp(value: Int): Int = (value * density).toInt()

    private inner class SongAdapter : RecyclerView.Adapter<SongHolder>() {
        override fun getItemCount(): Int = song?.segments?.size ?: 0

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): SongHolder {
            val card = LinearLayout(parent.context).apply {
                orientation = VERTICAL
                gravity = Gravity.CENTER
                setPadding(dp(8), dp(8), dp(8), dp(8))
                layoutParams = ViewGroup.MarginLayoutParams(dp(128), ViewGroup.LayoutParams.MATCH_PARENT).apply {
                    setMargins(dp(4), dp(4), dp(4), dp(4))
                }
            }
            val number = TextView(parent.context).apply {
                textSize = 11f
                gravity = Gravity.CENTER
                setTextColor(Color.rgb(180, 180, 180))
            }
            val pattern = TextView(parent.context).apply {
                textSize = 14f
                gravity = Gravity.CENTER
                maxLines = 3
                setTextColor(Color.WHITE)
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    0,
                    1f,
                )
            }
            val repetitions = TextView(parent.context).apply {
                textSize = 18f
                gravity = Gravity.CENTER
                setTextColor(Color.rgb(255, 213, 74))
                setPadding(0, dp(8), 0, 0)
            }
            card.addView(number)
            card.addView(pattern)
            card.addView(repetitions)
            return SongHolder(card, number, pattern, repetitions)
        }

        override fun onBindViewHolder(holder: SongHolder, position: Int) {
            bindCard(holder, position)
        }

        fun updatePlayhead(recyclerView: RecyclerView, previousIndex: Int, newIndex: Int) {
            for (position in setOf(previousIndex, newIndex)) {
                if (position < 0 || position >= itemCount) continue
                val holder = recyclerView.findViewHolderForAdapterPosition(position) as? SongHolder
                if (holder != null) bindCard(holder, position)
            }
        }
    }

    private fun bindCard(holder: SongHolder, position: Int) {
        val segment = song?.segments?.getOrNull(position) ?: return
        val pattern = patterns.getOrNull(segment.patternIndex)
        holder.number.text = context.getString(R.string.song_segment_number, position + 1)
        holder.pattern.text = if (pattern != null) {
            context.getString(
                R.string.song_segment_pattern,
                patternDisplayName(segment.patternIndex),
                pattern.numerator,
                pattern.denominator,
            )
        } else {
            context.getString(R.string.song_invalid_pattern)
        }
        holder.repetitions.text = context.getString(
            R.string.song_repetitions_format,
            segment.repetitions,
        )
        holder.itemView.setOnClickListener { selectSegment(position) }
        holder.pattern.setOnClickListener {
            selectSegment(position)
            listener?.onPatternRequested(position)
        }
        holder.repetitions.setOnClickListener {
            selectSegment(position)
            listener?.onRepetitionsRequested(position)
        }
        val playing = position == playingIndex
        val selected = position == selectedIndex
        holder.itemView.background = GradientDrawable().apply {
            cornerRadius = 8f * density
            setColor(if (playing) Color.rgb(90, 70, 20) else Color.rgb(40, 40, 40))
            setStroke(
                if (playing || selected) dp(2) else dp(1),
                when {
                    playing -> Color.rgb(255, 213, 74)
                    selected -> Color.WHITE
                    else -> Color.rgb(80, 80, 80)
                },
            )
        }
    }

    private inner class SongHolder(
        view: View,
        val number: TextView,
        val pattern: TextView,
        val repetitions: TextView,
    ) : RecyclerView.ViewHolder(view)
}
