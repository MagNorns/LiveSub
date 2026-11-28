package com.livesub.history

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.livesub.databinding.ActivityHistoryListBinding
import com.livesub.databinding.ItemHistorySessionBinding
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class HistoryListActivity : AppCompatActivity() {

    private lateinit var binding: ActivityHistoryListBinding
    private lateinit var dbHelper: HistoryDatabaseHelper
    private val sessions = mutableListOf<TranscriptSession>()
    private lateinit var adapter: SessionAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityHistoryListBinding.inflate(layoutInflater)
        setContentView(binding.root)

        dbHelper = HistoryDatabaseHelper(this)
        binding.btnBack.setOnClickListener { finish() }

        adapter = SessionAdapter(
            items = sessions,
            onClick = { session ->
                val intent = Intent(this, HistoryDetailActivity::class.java).apply {
                    putExtra(HistoryDetailActivity.EXTRA_SESSION_ID, session.id)
                }
                startActivity(intent)
            },
            onDelete = { session ->
                AlertDialog.Builder(this)
                    .setTitle("删除这条笔记？")
                    .setMessage("删除后「${session.title}」的双语记录将无法恢复。")
                    .setPositiveButton("删除") { _, _ ->
                        dbHelper.deleteSession(session.id)
                        loadSessions()
                    }
                    .setNegativeButton("取消", null)
                    .show()
            }
        )

        binding.rvSessions.layoutManager = LinearLayoutManager(this)
        binding.rvSessions.adapter = adapter
    }

    override fun onResume() {
        super.onResume()
        loadSessions()
    }

    private fun loadSessions() {
        dbHelper.deleteEmptySessions()
        sessions.clear()
        sessions.addAll(dbHelper.getAllSessions())
        adapter.notifyDataSetChanged()
        binding.emptyView.visibility = if (sessions.isEmpty()) View.VISIBLE else View.GONE
    }

    private class SessionAdapter(
        private val items: List<TranscriptSession>,
        private val onClick: (TranscriptSession) -> Unit,
        private val onDelete: (TranscriptSession) -> Unit
    ) : RecyclerView.Adapter<SessionAdapter.ViewHolder>() {

        private val dateFmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())

        class ViewHolder(val binding: ItemHistorySessionBinding) :
            RecyclerView.ViewHolder(binding.root)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
            val binding = ItemHistorySessionBinding.inflate(
                LayoutInflater.from(parent.context),
                parent,
                false
            )
            return ViewHolder(binding)
        }

        override fun onBindViewHolder(holder: ViewHolder, position: Int) {
            val item = items[position]
            holder.binding.tvSessionTitle.text = item.title
            holder.binding.tvProviderTag.text = item.provider
            holder.binding.tvPreview.text = item.preview.ifBlank { "暂无预览" }
            holder.binding.tvMeta.text = "${dateFmt.format(Date(item.startTime))} · 共 ${item.entryCount} 句双语"

            holder.binding.root.setOnClickListener { onClick(item) }
            holder.binding.btnDelete.setOnClickListener { onDelete(item) }
        }

        override fun getItemCount(): Int = items.size
    }
}
