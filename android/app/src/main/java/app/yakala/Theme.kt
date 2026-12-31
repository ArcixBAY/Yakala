package app.yakala

import androidx.compose.ui.graphics.Color

/** Tema renkleri. Aynıları PC'de renderer/style.css içinde. [on]: rengin üstündeki yazı, [deep]: koyu düğme ve etiketler. */
enum class Accent(val label: String, val color: Color, val deep: Color, val on: Color = Color.White) {
    MOR("Mor", Color(0xFF7C3AED), Color(0xFF1E0B3B)),
    MAVI("Mavi", Color(0xFF2563EB), Color(0xFF0A1A3D)),
    YESIL("Yeşil", Color(0xFF15803D), Color(0xFF06210F)),
    PEMBE("Pembe", Color(0xFFDB2777), Color(0xFF3A0620)),
    KIRMIZI("Kırmızı", Color(0xFFDC2626), Color(0xFF3A0808)),
    TURUNCU("Turuncu", Color(0xFFFF5A1F), Color(0xFF1B0D06), Color(0xFF1B0D06)),
}
