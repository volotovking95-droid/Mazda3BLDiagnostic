package ru.mazda3bl.diagnostic

// Mazda3 BL sedan 1.6 AT, 2009–2011. Owner-specified 205/55 R16.
// https://www.drom.ru/catalog/mazda/mazda3/173047/
// Mazda3 workshop manual 02/2009–07/2011: Z6 and FN4A-EL.
internal object MazdaBL {
    const val tankLiters = 55
    const val displacement = 1598
    const val combined = 7.3
    const val finalDrive = 4.416
    const val reverse = 2.648
    val forward = listOf(2.816, 1.497, 1.000, 0.725)
    const val width = 205
    const val aspect = 55
    const val rim = 16
    val tire = "$width/$aspect R$rim"
    val diameterMm = rim * 25.4 + 2.0 * width * aspect / 100
    val circumference = Math.PI * diameterMm / 1000
    fun capacity(saved: String?): Int = saved?.trim()?.toIntOrNull()?.takeIf { it in 1..200 } ?: tankLiters
    fun remaining(level: Double?, capacity: Int): Double? {
        if (level == null || level !in 0.0..100.0 || capacity !in 1..200) return null
        return capacity * level / 100.0
    }
    // Nominal rolling geometry with a locked converter. Never rescale ECU speed.
    fun shaftRpm(speed: Double, ratio: Double): Double =
        speed * 1000 / (60 * circumference) * finalDrive * ratio

    // Approximate gasoline stoichiometry and density, not measured fuel properties.
    fun mafRate(gramsPerSecond: Double?): Double? =
        gramsPerSecond?.takeIf { it.isFinite() && it >= 0 }?.let { it * 3600.0 / (14.7 * 745.0) }
}
