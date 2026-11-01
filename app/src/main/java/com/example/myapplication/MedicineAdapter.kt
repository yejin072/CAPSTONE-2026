package com.example.myapplication

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView

class MedicineAdapter(
    private val medicineList: List<Medicine>,
    private val onItemClick: (Medicine) -> Unit
) : RecyclerView.Adapter<MedicineAdapter.MedicineViewHolder>() {

    class MedicineViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val numberCircle: TextView = view.findViewById(R.id.numberCircle)
        val medicineName: TextView = view.findViewById(R.id.medicineName)
        val medicineDosage: TextView = view.findViewById(R.id.medicineDosage)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): MedicineViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_medicine_summary, parent, false)
        return MedicineViewHolder(view)
    }

    override fun onBindViewHolder(holder: MedicineViewHolder, position: Int) {
        val medicine = medicineList[position]
        holder.numberCircle.text = (position + 1).toString()
        holder.medicineName.text = medicine.name
        holder.medicineDosage.text = "${medicine.frequency}회 / ${medicine.days}일"

        holder.itemView.setOnClickListener {
            onItemClick(medicine)
        }
    }

    override fun getItemCount(): Int = medicineList.size
}