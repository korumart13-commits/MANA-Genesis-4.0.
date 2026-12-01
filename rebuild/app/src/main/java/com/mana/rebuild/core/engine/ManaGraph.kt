package com.mana.rebuild.core.engine

import com.mana.rebuild.core.ManaCancellation

/** Declarative nodes for the first version of MANA's own computation graph. */
sealed class ManaGraphNode(open val id: String) {
    data class Input(override val id: String) : ManaGraphNode(id)
    data class Constant(override val id: String, val tensor: ManaTensor) : ManaGraphNode(id)
    data class Add(override val id: String, val left: String, val right: String) : ManaGraphNode(id)
    data class MatMul(override val id: String, val left: String, val right: String) : ManaGraphNode(id)
    data class Relu(override val id: String, val input: String) : ManaGraphNode(id)
    data class Softmax(override val id: String, val input: String) : ManaGraphNode(id)
    data class LayerNorm(override val id: String, val input: String) : ManaGraphNode(id)
}

/**
 * Immutable, topologically ordered graph. Every dependency must be declared before its consumer.
 * This intentionally small graph format is an initial native MANA format, not an ONNX/TFLite wrapper.
 */
class ManaGraph(nodes: List<ManaGraphNode>, outputs: List<String>) {
    val nodes: List<ManaGraphNode> = nodes.toList()
    val outputs: List<String> = outputs.toList()

    init {
        require(this.nodes.isNotEmpty()) { "Graph must contain nodes" }
        require(this.nodes.size <= MAX_NODES) { "Graph exceeds the node limit" }
        require(this.outputs.isNotEmpty()) { "Graph must declare at least one output" }
        val declared = mutableSetOf<String>()
        for (node in this.nodes) {
            require(node.id.matches(Regex("[A-Za-z_][A-Za-z0-9_]{0,63}"))) {
                "Invalid graph node id: ${node.id}"
            }
            require(declared.add(node.id)) { "Duplicate node id: ${node.id}" }
            val dependencies = when (node) {
                is ManaGraphNode.Input, is ManaGraphNode.Constant -> emptyList()
                is ManaGraphNode.Add -> listOf(node.left, node.right)
                is ManaGraphNode.MatMul -> listOf(node.left, node.right)
                is ManaGraphNode.Relu -> listOf(node.input)
                is ManaGraphNode.Softmax -> listOf(node.input)
                is ManaGraphNode.LayerNorm -> listOf(node.input)
            }
            require(dependencies.all { it in declared }) {
                "Node ${node.id} depends on an undeclared or later node"
            }
            if (node is ManaGraphNode.Constant) {
                require(node.tensor.size <= MAX_TENSOR_ELEMENTS) { "Constant tensor exceeds the element limit" }
            }
        }
        require(this.outputs.all { it in declared }) { "Every graph output must reference a declared node" }
    }

    /**
     * Executes locally on the CPU. Input keys must exactly match declared Input nodes.
     * The interpreter has no network, filesystem, reflection, or shell access.
     */
    fun run(
        inputs: Map<String, ManaTensor>,
        cancellation: ManaCancellation = ManaCancellation()
    ): Map<String, ManaTensor> {
        val expectedInputs = nodes.filterIsInstance<ManaGraphNode.Input>().map { it.id }.toSet()
        require(inputs.keys == expectedInputs) { "Provided inputs must exactly match declared graph inputs" }

        var totalElements = 0L
        for (tensor in inputs.values) {
            require(tensor.size <= MAX_TENSOR_ELEMENTS) { "Input tensor exceeds the element limit" }
            totalElements += tensor.size
        }
        for (node in nodes.filterIsInstance<ManaGraphNode.Constant>()) {
            totalElements += node.tensor.size
        }
        require(totalElements <= MAX_TOTAL_ELEMENTS) { "Graph input memory budget exceeded" }

        val values = LinkedHashMap<String, ManaTensor>()
        for (node in nodes) {
            cancellation.throwIfCancelled()
            val result = when (node) {
                is ManaGraphNode.Input -> inputs.getValue(node.id)
                is ManaGraphNode.Constant -> node.tensor
                is ManaGraphNode.Add -> ManaCpuOps.add(values.getValue(node.left), values.getValue(node.right))
                is ManaGraphNode.MatMul -> ManaCpuOps.matmul(values.getValue(node.left), values.getValue(node.right))
                is ManaGraphNode.Relu -> ManaCpuOps.relu(values.getValue(node.input))
                is ManaGraphNode.Softmax -> ManaCpuOps.softmaxLastDimension(values.getValue(node.input))
                is ManaGraphNode.LayerNorm -> ManaCpuOps.layerNormLastDimension(values.getValue(node.input))
            }
            require(result.size <= MAX_TENSOR_ELEMENTS) { "Node ${node.id} output exceeds the tensor element limit" }
            totalElements += result.size
            require(totalElements <= MAX_TOTAL_ELEMENTS) { "Graph execution memory budget exceeded" }
            values[node.id] = result
        }
        cancellation.throwIfCancelled()
        return outputs.associateWith { values.getValue(it) }
    }

    companion object {
        const val MAX_NODES = 1024
        const val MAX_TENSOR_ELEMENTS = 1_048_576
        const val MAX_TOTAL_ELEMENTS = 4_194_304
    }
}
