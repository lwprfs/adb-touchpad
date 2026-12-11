package com.alex.touchpad.ui.settings

import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.alex.touchpad.R
import com.alex.touchpad.ui.components.BadgeKind
import com.alex.touchpad.ui.components.StatusBadge
import com.google.android.material.card.MaterialCardView

class SettingsCategoryAdapter(
    private val categories: List<SettingsCategory>,
    private val onClick: (SettingsCategory) -> Unit,
) : RecyclerView.Adapter<SettingsCategoryAdapter.Holder>() {

    class Holder(val card: MaterialCardView) : RecyclerView.ViewHolder(card) {
        val icon: ImageView = card.findViewById(R.id.categoryIcon)
        val title: TextView = card.findViewById(R.id.categoryTitle)
        val description: TextView = card.findViewById(R.id.categoryDescription)
        val count: StatusBadge = card.findViewById(R.id.categoryCount)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val card = LayoutInflater.from(parent.context).inflate(R.layout.item_settings_category, parent, false) as MaterialCardView
        return Holder(card)
    }

    override fun getItemCount(): Int = categories.size

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val category = categories[position]
        holder.icon.setImageResource(category.iconRes)
        holder.title.setText(category.titleRes)
        holder.description.setText(category.descriptionRes)
        val count = category.settingCount
        if (count > 0) {
            holder.count.setBadge(
                BadgeKind.NEUTRAL,
                holder.itemView.resources.getQuantityString(R.plurals.settings_count, count, count),
            )
            holder.count.visibility = android.view.View.VISIBLE
        } else {
            holder.count.visibility = android.view.View.GONE
        }
        holder.card.setOnClickListener { onClick(category) }
    }
}
