package ru.mazda3bl.diagnostic

internal class ClusterLayout(w: Float, h: Float) {
    val mainR = minOf(w * 0.180f, h * 0.209f)
    val mainY = h * 0.276f
    val displayWidth = minOf(w * 0.17f, mainR * 1.15f)
    val left = (w - displayWidth) / 2f - mainR * 1.11f
    val miniY = h * 0.725f
    val miniR = minOf(w * 0.15f, h * 0.143f)
    val tempX = w / 2f - minOf(w * 0.228f, h * 0.265f)
}
