package com.livesub.history

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.livesub.databinding.ActivityHistoryDetailBinding
import com.livesub.databinding.ItemHistoryEntryBinding
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class HistoryDetailActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_SESSION_ID = "extra_session_id"
    }

    private lateinit var binding: ActivityHistoryDetailBinding
    private lateinit var dbHelper: HistoryDatabaseHelper
    private var entries: List<TranscriptEntry> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityHistoryDetailBinding.inflate(layoutInflater)
        setContentView(binding.root)

        dbHelper = HistoryDatabaseHelper(this)
        val sessionId = intent.getLongExtra(EXTRA_SESSION_ID, -1L)
        if (sessionId <= 0L) {
            finish()
            return
        }

        val session = dbHelper.getSessionById(sessionId)
        entries = dbHelper.getEntriesForSession(sessionId)

        binding.tvDetailTitle.text = session?.title ?: "双语笔记"
        binding.tvDetailSubtitle.text = "${session?.provider ?: ""} · 共 ${entries.size} 句（点击单句可复制）"

        binding.btnBack.setOnClickListener { finish() }
        binding.btnCopyAll.setOnClickListener { copyAllToClipboard() }

        binding.rvEntries.layoutManager = LinearLayoutManager(this)
        binding.rvEntries.adapter = EntryAdapter(entries) { entry ->
            val text = if (entry.originalText.isNotBlank()) {
                "${entry.translatedText}\n${entry.originalText}"
            } else {
                entry.translatedText
            }
            copyText("单句双语", text)
        }
    }

    private fun copyAllToClipboard() {
        if (entries.isEmpty()) return
        val timeFmt = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
        val fullText = buildString {
            for (e in entries) {
                append("[").append(timeFmt.format(Date(e.timestamp))).append("] ")
                append(e.translatedText).append("\n")
                if (e.originalText.isNotBlank()) {
                    append(e.originalText).append("\n")
                }
                append("\n")
            }
        }.trim()
        copyText("LiveSub 双语笔记", fullText)
    }

    private fun copyText(label: String, text: String) {
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
        Toast.makeText(this, "已复制到剪贴板", Toast.LENGTH_SHORT).show()
    }

    private class EntryAdapter(
        private val items: List<TranscriptEntry>,
        private val onItemClick: (TranscriptEntry) -> Unit
    ) : RecyclerView.Adapter<EntryAdapter.ViewHolder>() {

        private val timeFmt = SimpleDateFormat("HH:mm:ss", Locale.getDefault())

        class ViewHolder(val binding: ItemHistoryEntryBinding) :
            RecyclerView.ViewHolder(binding.root)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
            val binding = ItemHistoryEntryBinding.inflate(
                LayoutInflater.from(parent.context),
                parent,
                false
            )
            return ViewHolder(binding)
        }

        override fun onBindViewHolder(holder: ViewHolder, position: Int) {
            val item = items[position]
            holder.binding.tvTime.text = timeFmt.format(Date(item.timestamp))
            holder.binding.tvTranslated.text = item.translatedText

            if (item.originalText.isNotBlank()) {
                holder.binding.layoutOriginal.visibility = View.VISIBLE
                holder.binding.tvOriginal.text = item.originalText
            } else {
                holder.binding.layoutOriginal.visibility = View.GONE
            }

            holder.binding.root.setOnClickListener { onItemClick(item) }
        }

        override fun getItemCount(): Int = items.size
    }
}
