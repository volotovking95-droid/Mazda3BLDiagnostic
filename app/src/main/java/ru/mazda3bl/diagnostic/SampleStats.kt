package ru.mazda3bl.diagnostic

internal data class SampleStats(val count: Long, val min: Double, val max: Double, val mean: Double) {
    fun add(value: Double): SampleStats = if (!value.isFinite()) this else
        SampleStats(count + 1, minOf(min, value), maxOf(max, value), mean + (value - mean) / (count + 1))
}

internal fun recordSample(previous: SampleStats?, value: Double?): SampleStats? {
    if (value == null || !value.isFinite()) return previous
    return previous?.add(value) ?: SampleStats(1, value, value, value)
}
