package com.pulsecapsule.oppo

import android.app.Activity
import android.view.LayoutInflater
import android.view.View
import android.widget.*

/** A second instance of the actual mini layout. No listener permission, mock OTP or media commands. */
class IslandTour(private val activity: Activity) {
    private data class Page(val title: String, val right: String, val icon: Int, val help: String)
    private val pages = listOf(
        Page("Gece Mavisi","01:16",R.drawable.ic_vec_play,"Parça değiştirmek için mini adada sağa veya sola kaydır."),
        Page("Pulse Radio","",R.drawable.ic_vec_timer,"Müzik ve zamanlayıcı birlikte çalışırken kalan süre ayrı görünür."),
        Page("Kurye yolda","4 dk",R.drawable.ic_vec_delivery,"Geçici uyarı bittiğinde devam eden etkinlik yeniden görünür."),
        Page("Doğrulama kodu","",R.drawable.ic_vec_copy,"Kodu açığa çıkarmadan kopyalamak için adayı genişlet."),
        Page("M-Pencil","Bağlı",R.drawable.ic_vec_pencil,"Uyumlu kalem ve klavyeler bağlandığında kısa bir rozet görünür."),
        Page("Dosya indiriliyor","%74",R.drawable.ic_vec_download,"İndirme ilerlemesini alt çizgiden izle."),
        Page("Şarj hedefi","%85",R.drawable.ic_vec_charge,"Pil hedefini Ayarlar bölümünden değiştirebilirsin.")
    )
    private val motion = CapsuleMotionEngine()
    private val next = activity.findViewById<Button>(R.id.btnStartTour)
    private val banner = activity.findViewById<TextView>(R.id.tvTourBanner)
    private val parent = banner.parent as LinearLayout
    private var panel: View? = null
    private var page = 0

    fun advance() {
        if (page == pages.size) { close(); return }
        val root = panel ?: LayoutInflater.from(activity).inflate(R.layout.overlay_capsule,parent,false).also {
            panel = it
            parent.addView(it,parent.indexOfChild(banner),LinearLayout.LayoutParams(-1,-2).apply {
                topMargin = (activity.resources.displayMetrics.density*12).toInt()
            })
            it.findViewById<View>(R.id.layoutDot).visibility = View.GONE
            it.findViewById<LinearLayout>(R.id.layoutMiniRow).apply {
                visibility = View.VISIBLE
                layoutParams = layoutParams.apply { width = -1 }
            }
            it.findViewById<View>(R.id.layoutMini).layoutParams = LinearLayout.LayoutParams(0,-2,1f)
        }
        val sample = pages[page]
        val mini = root.findViewById<View>(R.id.layoutMini)
        val spec = ThemeRegistry.getIslandTheme(CapsulePrefs.getMiniIslandTheme(activity))
        val dp = activity.resources.displayMetrics.density
        fun glass() = SafeSystemBridge.buildCapsuleBackground(activity,spec.borderColors,
            CapsulePrefs.getCapCornerDp(activity)*dp,dp.toInt().coerceAtLeast(1),
            CapsulePrefs.isLiquidGlass(activity),CapsulePrefs.getCapOpacity(activity),false)
        mini.background = glass()
        root.findViewById<View>(R.id.layoutSplitBubble).apply {
            visibility = if (page==1) View.VISIBLE else View.GONE
            background = glass()
        }
        root.findViewById<TextView>(R.id.tvSplitText).setTextColor(spec.textPrimary)
        root.findViewById<TextView>(R.id.tvMiniText).apply {
            text = sample.title
            setTextColor(spec.textPrimary)
            textSize = 13f
            isSelected = true
        }
        root.findViewById<TextView>(R.id.tvMiniRight).apply {
            text = sample.right
            setTextColor(spec.textSecondary)
        }
        root.findViewById<ImageView>(R.id.imgMiniIcon).apply {
            setImageResource(sample.icon)
            setColorFilter(spec.textPrimary)
        }
        root.findViewById<ProgressBar>(R.id.progressCapsuleBottom).apply {
            visibility = if (page==5) View.VISIBLE else View.GONE
            progress = 74
        }
        motion.animateModeReveal(activity,root.findViewById(R.id.layoutMiniRow),false)
        page++
        banner.visibility = View.VISIBLE
        banner.text = "$page / ${pages.size}    ${sample.help}"
        next.text = if (page==pages.size) "Turu bitir" else "Sonraki"
    }
    fun close() {
        panel?.let { motion.cancelAll(it); parent.removeView(it) }
        panel = null
        page = 0
        banner.visibility = View.GONE
        next.text = "Ada turu"
    }
}
