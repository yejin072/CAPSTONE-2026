package com.example.myapplication

import android.app.AlertDialog
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView

class ConsultationHistoryAdapter(
    private val historyList: MutableList<ConsultationHistory>,
    private val onItemClick: (ConsultationHistory) -> Unit,
    private val onDeleteClick: (ConsultationHistory) -> Unit
) : RecyclerView.Adapter<ConsultationHistoryAdapter.HistoryViewHolder>() {

    class HistoryViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val dateText: TextView = view.findViewById(R.id.dateText)
        val titleText: TextView = view.findViewById(R.id.titleText)
        val tagText: TextView = view.findViewById(R.id.tagText)
        // 🎯 삭제 버튼 뷰 선언 (XML에 만들어둔 삭제 버튼 아이디가 btnDelete라고 가정)
        val btnDelete: ImageButton = view.findViewById(R.id.btnDelete)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): HistoryViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_consultation_history, parent, false)
        return HistoryViewHolder(view)
    }

    override fun onBindViewHolder(holder: HistoryViewHolder, position: Int) {
        val item = historyList[position]
        holder.dateText.text = item.date
        holder.titleText.text = item.title
        holder.tagText.text = item.tag
        holder.tagText.visibility = if (item.tag.isBlank()) View.GONE else View.VISIBLE

        // 1. 카드 전체 클릭 시 상세 보기 이동
        holder.itemView.setOnClickListener {
            onItemClick(item)
        }

        // 2. 🎯 눈에 보이는 삭제 버튼을 눌렀을 때 바로 삭제 다이얼로그 표시
        holder.btnDelete.setOnClickListener { view ->
            AlertDialog.Builder(view.context)
                .setTitle("상담 기록 삭제")
                .setMessage("선택하신 상담 기록을 삭제하시겠습니까?")
                .setPositiveButton("삭제") { _, _ ->
                    onDeleteClick(item) // 바로 삭제 실행
                }
                .setNegativeButton("취소", null)
                .show()
        }
    }

    override fun getItemCount(): Int = historyList.size
}
