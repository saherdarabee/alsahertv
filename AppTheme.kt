package com.alsaher.tv.ui.theme

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable

/** لوحة ألوان كاملة لثيم واحد. */
data class Palette(
    val id: String,
    val name: String,
    val bg: Int,
    val surface: Int,
    val card: Int,
    val accent: Int,
    val accent2: Int,
    val text: Int,
    val textDim: Int,
    val live: Int = 0xFFE53935.toInt()
) {
    /** لون الكتابة فوق لون التمييز (أسود على الألوان الفاتحة، أبيض على الغامقة). */
    val onAccent: Int
        get() = if (luminance(accent) > 0.55) 0xFF111111.toInt() else Color.WHITE

    val isLight: Boolean get() = luminance(bg) > 0.5

    companion object {
        fun luminance(c: Int): Double =
            (0.299 * Color.red(c) + 0.587 * Color.green(c) + 0.114 * Color.blue(c)) / 255.0
    }
}

/** الثيمات المتاحة + حفظ اختيار المستخدم. */
object ThemeManager {
    private fun c(hex: String): Int = Color.parseColor(hex)

    val palettes: List<Palette> = listOf(
        Palette("royal", "ذهبي ملكي", c("#05070F"), c("#0B1430"), c("#121C3E"), c("#F5B627"), c("#1E3A8A"), c("#FFFFFF"), c("#A9B3D1")),
        Palette("cinema", "أحمر سينمائي", c("#0A0A0A"), c("#161616"), c("#222222"), c("#E50914"), c("#5C0A0F"), c("#FFFFFF"), c("#B3B3B3")),
        Palette("ocean", "أزرق ليلي", c("#06101F"), c("#0D1B33"), c("#13264A"), c("#2EA8FF"), c("#0B3D7A"), c("#FFFFFF"), c("#9FB4D6")),
        Palette("emerald", "أخضر زمردي", c("#04110D"), c("#0A1F18"), c("#102D23"), c("#1ED760"), c("#0B4A33"), c("#FFFFFF"), c("#9CC7B5")),
        Palette("violet", "بنفسجي", c("#0C0718"), c("#170E2E"), c("#22153F"), c("#B57BFF"), c("#4A119E"), c("#FFFFFF"), c("#BCA9DD")),
        Palette("sunset", "برتقالي", c("#100904"), c("#1F140A"), c("#2C1D0F"), c("#FF8A00"), c("#6B3500"), c("#FFFFFF"), c("#D2B79C")),
        Palette("light", "فاتح", c("#EEF1F6"), c("#FFFFFF"), c("#DDE3EC"), c("#1E5BD8"), c("#C9D6F5"), c("#111827"), c("#4B5563"))
    )

    /** أحجام البطاقات: صغير، متوسط، كبير. */
    val cardScales = listOf(0.85f to "صغير", 1.0f to "متوسط", 1.18f to "كبير")

    private fun sp(ctx: Context) = ctx.applicationContext.getSharedPreferences("alsaher_theme", Context.MODE_PRIVATE)

    fun current(ctx: Context): Palette {
        val id = sp(ctx).getString("palette", null)
        return palettes.firstOrNull { it.id == id } ?: palettes[0]
    }

    fun setPalette(ctx: Context, id: String) {
        sp(ctx).edit().putString("palette", id).apply()
    }

    fun cardScale(ctx: Context): Float = sp(ctx).getFloat("card_scale", 1.0f)

    fun setCardScale(ctx: Context, scale: Float) {
        sp(ctx).edit().putFloat("card_scale", scale).apply()
    }

    /** بصمة للإعدادات الحالية لمعرفة إن تغيّرت. */
    fun signature(ctx: Context): String = current(ctx).id + ":" + cardScale(ctx)
}

/** أدوات رسم بسيطة بالألوان الحالية. */
object Ui {
    fun dp(ctx: Context, v: Float): Int = (v * ctx.resources.displayMetrics.density + 0.5f).toInt()

    fun rounded(color: Int, radius: Float, strokeColor: Int = 0, strokeWidth: Int = 0): GradientDrawable {
        val d = GradientDrawable()
        d.shape = GradientDrawable.RECTANGLE
        d.cornerRadius = radius
        d.setColor(color)
        if (strokeWidth > 0) d.setStroke(strokeWidth, strokeColor)
        return d
    }

    fun gradient(orientation: GradientDrawable.Orientation, colors: IntArray, radius: Float = 0f): GradientDrawable {
        val d = GradientDrawable(orientation, colors)
        d.cornerRadius = radius
        return d
    }

    fun states(normal: Drawable, focused: Drawable, selected: Drawable? = null): StateListDrawable {
        val s = StateListDrawable()
        s.addState(intArrayOf(android.R.attr.state_focused), focused)
        s.addState(intArrayOf(android.R.attr.state_pressed), focused)
        if (selected != null) s.addState(intArrayOf(android.R.attr.state_selected), selected)
        s.addState(intArrayOf(), normal)
        return s
    }

    fun textStates(normal: Int, focused: Int, selected: Int = normal): ColorStateList =
        ColorStateList(
            arrayOf(
                intArrayOf(android.R.attr.state_focused),
                intArrayOf(android.R.attr.state_pressed),
                intArrayOf(android.R.attr.state_selected),
                intArrayOf()
            ),
            intArrayOf(focused, focused, selected, normal)
        )

    /** زر على شكل حبة دواء: شفاف عادةً، وبلون التمييز عند التحديد. */
    fun pillButton(ctx: Context, p: Palette, selected: Boolean = false): StateListDrawable {
        val r = dp(ctx, 28f).toFloat()
        val normal = rounded(if (selected) p.accent2 else p.card, r, withAlpha(p.text, 40), dp(ctx, 1f))
        val focused = rounded(p.accent, r)
        return states(normal, focused)
    }

    fun pillText(p: Palette): ColorStateList = textStates(p.text, p.onAccent)

    fun withAlpha(color: Int, alpha: Int): Int =
        Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color))
}
