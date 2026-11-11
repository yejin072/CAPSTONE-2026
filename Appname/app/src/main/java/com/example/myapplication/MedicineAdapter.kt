package com.example.myapplication

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView

class MedicineAdapter(
    private val medicineList: MutableList<Medicine>,
    private val onItemClick: (Int, Medicine) -> Unit,
    private val onDeleteClick: (Int) -> Unit
) : RecyclerView.Adapter<MedicineAdapter.MedicineViewHolder>() {

    class MedicineViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val numberCircle: TextView = view.findViewById(R.id.numberCircle)
        val medicineName: TextView = view.findViewById(R.id.medicineName)
        val medicineDosage: TextView = view.findViewById(R.id.medicineDosage)
    }

    override fun onCreateViewHolder(
        parent: ViewGroup,
        viewType: Int
    ): MedicineViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_medicine_list, parent, false)

        return MedicineViewHolder(view)
    }

    override fun onBindViewHolder(
        holder: MedicineViewHolder,
        position: Int
    ) {
        val medicine = medicineList[position]

        // 약 번호 표시
        holder.numberCircle.text = (position + 1).toString()

        // 약 정보 표시
        holder.medicineName.text = medicine.name
        holder.medicineDosage.text =
            "${medicine.frequency}회 / ${medicine.days}일"

        // 항목 클릭 이벤트
        holder.itemView.setOnClickListener {
            val adapterPosition = holder.bindingAdapterPosition
            if (adapterPosition != RecyclerView.NO_POSITION) {
                onItemClick(adapterPosition, medicine)
            }
        }
        holder.itemView.setOnLongClickListener {
            val adapterPosition = holder.bindingAdapterPosition
            if (adapterPosition != RecyclerView.NO_POSITION) {
                onDeleteClick(adapterPosition)
                true
            } else {
                false
            }
        }
    }

    override fun getItemCount(): Int = medicineList.size
}
