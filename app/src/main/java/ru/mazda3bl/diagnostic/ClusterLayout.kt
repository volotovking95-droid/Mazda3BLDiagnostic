package ru.mazda3bl.diagnostic

internal class ClusterLayout(w: Float, h: Float) {
    val wide = w >= h * 1.48f
    val mainR = if (wide) minOf(w * 0.126f, h * 0.39f) else minOf(w * 0.174f, h * 0.209f)
    val mainY = if (wide) h*0.50f else h * 0.276f
    val displayWidth = if (wide) w*0.142f else minOf(w * 0.17f, mainR * 1.15f)
    val left = (w - displayWidth) / 2f - mainR * 1.11f - w*0.003f
    val miniY = if (wide) h*0.46f else h * 0.725f
    val miniR = if (wide) minOf(w*0.056f,h*0.211f) else minOf(w * 0.15f, h * 0.143f)
    val tempX = if (wide) left - 1.12f*(mainR+miniR) else w / 2f - minOf(w * 0.228f, h * 0.265f)
}
