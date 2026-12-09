package com.mana.rebuild.core.engine

/**
 * Immutable-shape, CPU-resident tensor used by the independent MANA reference runtime.
 * Values are stored in row-major order. This first version intentionally supports Float32 only.
 */
class ManaTensor(shape: IntArray, values: FloatArray) {
    val shape: IntArray = shape.copyOf()
    private val storage: FloatArray = values.copyOf()

    val rank: Int get() = shape.size
    val size: Int get() = storage.size

    init {
        require(this.shape.isNotEmpty()) { "Tensor shape must have at least one dimension" }
        require(this.shape.all { it > 0 }) { "Tensor dimensions must be positive" }
        val expected = this.shape.fold(1L) { acc, dim -> acc * dim.toLong() }
        require(expected <= Int.MAX_VALUE && expected.toInt() == storage.size) {
            "Tensor data size does not match shape"
        }
    }

    fun values(): FloatArray = storage.copyOf()

    operator fun get(index: Int): Float = storage[index]

    internal fun rawValues(): FloatArray = storage

    override fun equals(other: Any?): Boolean =
        other is ManaTensor && shape.contentEquals(other.shape) && storage.contentEquals(other.storage)

    override fun hashCode(): Int = 31 * shape.contentHashCode() + storage.contentHashCode()

    override fun toString(): String = "ManaTensor(shape=${shape.contentToString()}, size=$size)"

    companion object {
        fun vector(vararg values: Float): ManaTensor = ManaTensor(intArrayOf(values.size), values)
        fun matrix(rows: Int, columns: Int, values: FloatArray): ManaTensor =
            ManaTensor(intArrayOf(rows, columns), values)
        fun zeros(vararg shape: Int): ManaTensor {
            require(shape.isNotEmpty() && shape.all { it > 0 })
            val count = shape.fold(1) { acc, dim -> Math.multiplyExact(acc, dim) }
            return ManaTensor(shape, FloatArray(count))
        }
    }
}
