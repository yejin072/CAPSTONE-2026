package com.example.myapplication

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView
import android.widget.ImageView
import androidx.recyclerview.widget.RecyclerView

class AlarmMedicineGroupAdapter(
    private val groupList: List<AlarmMedicineGroup>
) : RecyclerView.Adapter<AlarmMedicineGroupAdapter.GroupViewHolder>() {

    class GroupViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val numberCircle: TextView = view.findViewById(R.id.numberCircle)
        val medicineNameText: TextView = view.findViewById(R.id.medicineNameText)
        val frequencyLabelText: TextView = view.findViewById(R.id.frequencyLabelText)
        val timeRowContainer: LinearLayout = view.findViewById(R.id.timeRowContainer)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): GroupViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_alarm_medicine_group, parent, false)
        return GroupViewHolder(view)
    }

    override fun onBindViewHolder(holder: GroupViewHolder, position: Int) {
        val group = groupList[position]
        holder.numberCircle.text = (position + 1).toString()
        holder.medicineNameText.text = group.name
        holder.frequencyLabelText.text = "(하루 ${group.times.size}회)"

        // 기존에 그려둔 시간 행들 지우고 새로 그리기
        holder.timeRowContainer.removeAllViews()
        for (time in group.times) {
            val rowView = LayoutInflater.from(holder.itemView.context)
                .inflate(R.layout.item_alarm_time_row, holder.timeRowContainer, false)
            rowView.findViewById<TextView>(R.id.timeText).text = time
            val switchView = rowView.findViewById<Switch>(R.id.alarmSwitch)
            switchView.setOnCheckedChangeListener(null)
            switchView.isChecked = time in group.enabledTimes
            switchView.setOnCheckedChangeListener { _, isChecked ->
                if (isChecked) group.enabledTimes.add(time)
                else group.enabledTimes.remove(time)
            }
            rowView.findViewById<ImageView>(R.id.btnDelete).apply {
                visibility = if (group.times.size > 1) View.VISIBLE else View.GONE
                setOnClickListener {
                    group.times.remove(time)
                    group.enabledTimes.remove(time)
                    notifyItemChanged(position)
                }
            }
            holder.timeRowContainer.addView(rowView)
        }
    }

    override fun getItemCount(): Int = groupList.size
}
