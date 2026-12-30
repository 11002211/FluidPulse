package com.pulsecapsule.oppo

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

data class UiTableRow(
    val colTime: String,
    val colStatus: String,
    val isPositive: Boolean,
    val colLevel: String,
    val colTemp: String,
    val colPower: String
)

class BatteryRowAdapter : ListAdapter<UiTableRow, BatteryRowAdapter.VH>(DIFF_CALLBACK) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val v = LayoutInflater.from(parent.context).inflate(R.layout.item_battery_row, parent, false)
        return VH(v)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        val item = getItem(position)
        val context = holder.itemView.context
        val theme = ThemeRegistry.getInAppTheme(context,CapsulePrefs.getThemeId(context))
        listOf(holder.tvTime,holder.tvLevel,holder.tvTemp,holder.tvPower).forEach { it.setTextColor(theme.textPrimary) }
        holder.itemView.setBackgroundColor(if (position % 2 == 0) 0x00000000 else 0x08FFFFFF)
        holder.tvTime.text = item.colTime
        holder.tvStatus.text = item.colStatus
        holder.tvStatus.setBackgroundResource(if (item.isPositive) R.drawable.bg_badge_charge else R.drawable.bg_badge_discharge)
        holder.tvStatus.setTextColor(if (item.isPositive) 0xFF74E8D3.toInt() else 0xFFE2E8F0.toInt())
        holder.tvLevel.text = item.colLevel
        holder.tvTemp.text = item.colTemp
        holder.tvPower.text = item.colPower
    }

    class VH(v: View) : RecyclerView.ViewHolder(v) {
        val tvTime: TextView = v.findViewById(R.id.tvRowTime)
        val tvStatus: TextView = v.findViewById(R.id.tvRowStatus)
        val tvLevel: TextView = v.findViewById(R.id.tvRowLevel)
        val tvTemp: TextView = v.findViewById(R.id.tvRowTemp)
        val tvPower: TextView = v.findViewById(R.id.tvRowPower)
    }

    companion object {
        private val DIFF_CALLBACK = object : DiffUtil.ItemCallback<UiTableRow>() {
            override fun areItemsTheSame(oldItem: UiTableRow, newItem: UiTableRow): Boolean {
                return oldItem.colTime == newItem.colTime && oldItem.colStatus == newItem.colStatus
            }

            override fun areContentsTheSame(oldItem: UiTableRow, newItem: UiTableRow): Boolean {
                return oldItem == newItem
            }
        }

        fun fromEvents(events: List<BatteryEventRow>): List<UiTableRow> {
            val sdf = SimpleDateFormat("dd.MM HH:mm", Locale.getDefault())
            return events.map { e ->
                val voltV = e.voltageMv / 1000f
                val watt = voltV * (abs(e.currentMa) / 1000f)
                val powerStr = if (abs(e.currentMa) > 10) {
                    String.format(Locale.US, "%.1fW", watt)
                } else {
                    String.format(Locale.US, "%.2fV", voltV)
                }
                UiTableRow(
                    colTime = sdf.format(Date(e.timestamp)),
                    colStatus = if (e.isCharging) "Şarj" else "Deşarj",
                    isPositive = e.isCharging,
                    colLevel = "%${e.level}",
                    colTemp = String.format(Locale.US, "%.1f°C", e.tempTenths / 10f),
                    colPower = powerStr
                )
            }
        }

        fun fromSessions(sessions: List<ChargeSessionRow>): List<UiTableRow> {
            val sdf = SimpleDateFormat("dd.MM HH:mm", Locale.getDefault())
            return sessions.map { s ->
                val durMin = ((s.endTs - s.startTs) / 60_000L).coerceAtLeast(1L)
                val avgStr = if (s.avgWattTenths > 0) {
                    String.format(Locale.US, "%.1fW • %ddk", s.avgWattTenths / 10f, durMin)
                } else {
                    "${durMin} dk"
                }
                UiTableRow(
                    colTime = sdf.format(Date(s.startTs)),
                    colStatus = s.plugType,
                    isPositive = true,
                    colLevel = "+%${(s.endLevel - s.startLevel).coerceAtLeast(0)}",
                    colTemp = String.format(Locale.US, "%.1f°C", s.maxTempTenths / 10f),
                    colPower = avgStr
                )
            }
        }
    }
}
