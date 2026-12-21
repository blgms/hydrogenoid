package org.hydrogenoid.app.ui

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.AttributeSet
import android.view.Gravity
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.content.res.AppCompatResources
import androidx.appcompat.widget.AppCompatButton
import org.hydrogenoid.app.R
import org.hydrogenoid.app.music.Pattern
import org.hydrogenoid.app.music.Song
import org.hydrogenoid.app.music.SongColumn

class SongView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : LinearLayout(context, attrs) {

    interface Listener {
        fun onAddColumnRequested()
        fun onDeleteColumnRequested(index: Int)
        fun onMoveColumnRequested(index: Int, direction: Int)
        fun onPatternToggled(columnIndex: Int, patternIndex: Int)
    }

    var listener: Listener? = null

    private val density = resources.displayMetrics.density
    private var song: Song? = null
    private var patterns: List<Pattern> = emptyList()
    private var selectedIndex = -1
    private var playingIndex = -1
    private var playingStep = -1

    private val statusText: TextView
    private val progressBar: ProgressBar
    private val deleteButton: AppCompatButton
    private val leftButton: AppCompatButton
    private val rightButton: AppCompatButton
    private val labelsContainer = LinearLayout(context).apply { orientation = VERTICAL }
    private val columnsContainer = LinearLayout(context).apply { orientation = HORIZONTAL }
    private val horizontalScroll = HorizontalScrollView(context)
    private val columnHeaders = mutableListOf<TextView>()
    private val columnCells = mutableListOf<MutableList<AppCompatButton>>()
    private val columnViews = mutableListOf<LinearLayout>()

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
            listener?.onAddColumnRequested()
        })
        leftButton = toolButton("◀", R.string.cd_song_move_left) {
            if (selectedIndex >= 0) listener?.onMoveColumnRequested(selectedIndex, -1)
        }
        rightButton = toolButton("▶", R.string.cd_song_move_right) {
            if (selectedIndex >= 0) listener?.onMoveColumnRequested(selectedIndex, 1)
        }
        deleteButton = toolButton("✕", R.string.cd_song_delete) {
            if (selectedIndex >= 0) listener?.onDeleteColumnRequested(selectedIndex)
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
            maxLines = 3
            ellipsize = TextUtils.TruncateAt.END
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

        val verticalScroll = ScrollView(context).apply { isFillViewport = true }
        val content = LinearLayout(context).apply { orientation = HORIZONTAL }
        labelsContainer.layoutParams = LinearLayout.LayoutParams(
            dp(LABEL_WIDTH),
            ViewGroup.LayoutParams.WRAP_CONTENT,
        )
        content.addView(labelsContainer)
        horizontalScroll.isFillViewport = true
        horizontalScroll.layoutParams = LinearLayout.LayoutParams(
            0,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            1f,
        )
        horizontalScroll.addView(columnsContainer, ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        ))
        content.addView(horizontalScroll)
        verticalScroll.addView(content, ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        ))
        addView(verticalScroll, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            0,
            1f,
        ))
        updateToolbarState()
        updateStatus()
    }

    fun selectedColumn(): Int = selectedIndex

    fun setSelectedColumn(index: Int) {
        if (song?.columns?.indices?.contains(index) == true) selectColumn(index)
    }

    fun setSong(song: Song, patterns: List<Pattern>) {
        this.song = song
        this.patterns = patterns
        selectedIndex = if (song.columns.isEmpty()) {
            -1
        } else {
            selectedIndex.coerceIn(0, song.columns.lastIndex)
        }
        if (playingIndex !in song.columns.indices) {
            playingIndex = -1
            playingStep = -1
        }
        rebuildGrid()
        updateToolbarState()
        updateProgress()
        updateStatus()
    }

    fun setPlaybackPosition(columnIndex: Int, step: Int) {
        val previousIndex = playingIndex
        playingIndex = columnIndex
        playingStep = step
        if (previousIndex != columnIndex) {
            updateColumnVisuals()
            if (columnIndex >= 0) scrollToColumn(columnIndex)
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

    private fun rebuildGrid() {
        labelsContainer.removeAllViews()
        columnsContainer.removeAllViews()
        columnHeaders.clear()
        columnCells.clear()
        columnViews.clear()

        labelsContainer.addView(TextView(context).apply {
            text = context.getString(R.string.song_pattern_header)
            textSize = 12f
            gravity = Gravity.CENTER
            setTextColor(Color.rgb(180, 180, 180))
            background = headerBackground(playing = false, selected = false)
        }, rowParams(HEADER_HEIGHT))
        patterns.indices.forEach { index ->
            labelsContainer.addView(TextView(context).apply {
                text = patternDisplayName(index)
                textSize = 13f
                gravity = Gravity.CENTER
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
                setTextColor(Color.WHITE)
                background = cellBackground(active = false, playing = false, selected = false)
            }, rowParams(ROW_HEIGHT))
        }

        song?.columns?.indices?.forEach { columnIndex ->
            val columnView = LinearLayout(context).apply { orientation = VERTICAL }
            val header = TextView(context).apply {
                text = context.getString(R.string.song_column_number, columnIndex + 1)
                textSize = 12f
                gravity = Gravity.CENTER
            }
            columnHeaders.add(header)
            columnView.addView(header, rowParams(HEADER_HEIGHT))
            val cells = mutableListOf<AppCompatButton>()
            patterns.indices.forEach { patternIndex ->
                val cell = AppCompatButton(context).apply {
                    textSize = 14f
                    gravity = Gravity.CENTER
                    setAllCaps(false)
                    setMinimumWidth(0)
                    setMinimumHeight(0)
                    setPadding(0, 0, 0, 0)
                    backgroundTintList = null
                    setOnClickListener {
                        selectColumn(columnIndex)
                        listener?.onPatternToggled(columnIndex, patternIndex)
                    }
                }
                cells.add(cell)
                columnView.addView(cell, rowParams(ROW_HEIGHT))
            }
            columnCells.add(cells)
            columnViews.add(columnView)
            columnsContainer.addView(columnView, LinearLayout.LayoutParams(
                dp(COLUMN_WIDTH),
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                setMargins(dp(2), 0, dp(2), 0)
            })
        }
        updateColumnVisuals()
        if (selectedIndex >= 0) scrollToColumn(selectedIndex)
    }

    private fun selectColumn(index: Int) {
        if (song?.columns?.indices?.contains(index) != true) return
        selectedIndex = index
        updateColumnVisuals()
        updateToolbarState()
        updateStatus()
        scrollToColumn(index)
    }

    private fun updateColumnVisuals() {
        val currentSong = song ?: return
        for (columnIndex in columnHeaders.indices) {
            val column = currentSong.columns.getOrNull(columnIndex) ?: continue
            val playing = columnIndex == playingIndex
            val selected = columnIndex == selectedIndex
            val header = columnHeaders[columnIndex]
            header.background = headerBackground(playing, selected)
            header.setTextColor(if (playing) Color.BLACK else Color.WHITE)
            columnCells.getOrNull(columnIndex)?.forEachIndexed { patternIndex, cell ->
                val active = patternIndex in column.patternIndices
                cell.text = if (active) context.getString(R.string.song_cell_active) else ""
                cell.setTextColor(if (active) Color.BLACK else Color.WHITE)
                cell.background = cellBackground(active, playing, selected)
                cell.contentDescription = context.getString(
                    if (active) R.string.song_cell_selected else R.string.song_cell_unselected,
                    patternDisplayName(patternIndex),
                    columnIndex + 1,
                )
            }
        }
    }

    private fun updateToolbarState() {
        val columnCount = song?.columns?.size ?: 0
        val hasSelection = selectedIndex >= 0 && selectedIndex < columnCount
        deleteButton.isEnabled = hasSelection
        leftButton.isEnabled = hasSelection && selectedIndex > 0
        rightButton.isEnabled = hasSelection && selectedIndex < columnCount - 1
    }

    private fun updateProgress() {
        val column = song?.columns?.getOrNull(playingIndex)
        val totalSteps = column?.totalSteps(patterns) ?: 0
        if (column == null || totalSteps <= 0 || playingStep < 0) {
            progressBar.visibility = GONE
            return
        }
        progressBar.visibility = VISIBLE
        progressBar.max = totalSteps
        progressBar.progress = (playingStep + 1).coerceIn(0, totalSteps)
    }

    private fun updateStatus() {
        val currentSong = song
        if (currentSong == null || currentSong.columns.isEmpty()) {
            statusText.text = context.getString(R.string.song_empty)
            return
        }
        val playingColumn = currentSong.columns.getOrNull(playingIndex)
        if (playingColumn != null && playingStep >= 0) {
            statusText.text = context.getString(
                R.string.song_playback_status,
                playingIndex + 1,
                currentSong.columns.size,
                columnPatternNames(playingColumn),
                playingStep + 1,
                playingColumn.totalSteps(patterns),
            )
        } else {
            val selected = currentSong.columns.getOrNull(selectedIndex)
            val patternNames = selected?.let { columnPatternNames(it) }
                ?: context.getString(R.string.song_no_selection)
            statusText.text = resources.getQuantityString(
                R.plurals.song_idle_status,
                currentSong.columns.size,
                currentSong.columns.size,
                selectedIndex + 1,
                patternNames,
            )
        }
    }

    private fun columnPatternNames(column: SongColumn): String =
        column.patternIndices.joinToString(", ") { patternDisplayName(it) }

    private fun patternDisplayName(index: Int): String =
        patterns.getOrNull(index)?.name
            ?: context.getString(R.string.pattern_name_format, index + 1)

    private fun scrollToColumn(index: Int) {
        if (index !in columnViews.indices) return
        horizontalScroll.post {
            val view = columnViews.getOrNull(index) ?: return@post
            val target = view.left - (horizontalScroll.width - view.width) / 2
            horizontalScroll.smoothScrollTo(target.coerceAtLeast(0), 0)
        }
    }

    private fun rowParams(height: Int) = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT,
        dp(height),
    ).apply {
        setMargins(dp(2), dp(2), dp(2), dp(2))
    }

    private fun headerBackground(playing: Boolean, selected: Boolean) = GradientDrawable().apply {
        cornerRadius = 6f * density
        setColor(when {
            playing -> Color.rgb(255, 213, 74)
            selected -> Color.rgb(70, 70, 70)
            else -> Color.rgb(35, 35, 35)
        })
        setStroke(
            if (playing || selected) dp(2) else dp(1),
            when {
                playing -> Color.rgb(255, 213, 74)
                selected -> Color.WHITE
                else -> Color.rgb(80, 80, 80)
            },
        )
    }

    private fun cellBackground(active: Boolean, playing: Boolean, selected: Boolean) =
        GradientDrawable().apply {
            cornerRadius = 5f * density
            setColor(when {
                active -> Color.rgb(255, 213, 74)
                playing -> Color.rgb(90, 70, 20)
                else -> Color.rgb(40, 40, 40)
            })
            setStroke(
                if (playing || selected) dp(2) else dp(1),
                when {
                    playing -> Color.rgb(255, 213, 74)
                    selected -> Color.WHITE
                    else -> Color.rgb(80, 80, 80)
                },
            )
        }

    private fun dp(value: Int): Int = (value * density).toInt()

    private companion object {
        const val HEADER_HEIGHT = 40
        const val ROW_HEIGHT = 56
        const val COLUMN_WIDTH = 72
        const val LABEL_WIDTH = 96
    }
}
