package com.example.campusmart

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.TextView
import com.example.campusmart.ui.BaseActivity

class Search : BaseActivity() {

    private lateinit var recentRows: List<Triple<View, TextView, View>>

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setScreenLayout(R.layout.activity_search)
        if (!requireLogin()) return

        val etSearch = findViewById<EditText>(R.id.etSearch)

        recentRows = listOf(
            Triple(findViewById(R.id.row1), findViewById<TextView>(R.id.tvRecent1), findViewById(R.id.ivRemove1)),
            Triple(findViewById(R.id.row2), findViewById<TextView>(R.id.tvRecent2), findViewById(R.id.ivRemove2)),
            Triple(findViewById(R.id.row3), findViewById<TextView>(R.id.tvRecent3), findViewById(R.id.ivRemove3))
        )

        findViewById<View>(R.id.ivBack).setOnClickListener { finish() }
        findViewById<View>(R.id.tvClearAll).setOnClickListener {
            session.recentSearches = emptyList()
            renderRecents()
        }

        etSearch.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                performSearch(etSearch.text.toString())
                true
            } else {
                false
            }
        }

        mapOf(
            R.id.chipCalculator to "Calculator",
            R.id.chipLabCoat to "Lab coat",
            R.id.chipNotes to "Notes",
            R.id.chipArduino to "Arduino kit",
            R.id.chipRugby to "Rugby",
            R.id.chipTextbooks to "Textbooks"
        ).forEach { (id, term) ->
            findViewById<View>(id).setOnClickListener { performSearch(term) }
        }

        renderRecents()
    }

    private fun renderRecents() {
        val recents = session.recentSearches
        recentRows.forEachIndexed { index, (row, label, remove) ->
            val term = recents.getOrNull(index)
            if (term == null) {
                row.visibility = View.GONE
            } else {
                row.visibility = View.VISIBLE
                label.text = term
                row.setOnClickListener { performSearch(term) }
                remove.setOnClickListener {
                    session.recentSearches = recents.filterNot { it.equals(term, true) }
                    renderRecents()
                }
            }
        }
    }

    private fun performSearch(query: String) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            toast("Type something to search")
            return
        }
        session.addRecentSearch(trimmed)
        startActivity(
            Intent(this, SearchResults::class.java)
                .putExtra(SearchResults.EXTRA_QUERY, trimmed)
        )
    }
}
