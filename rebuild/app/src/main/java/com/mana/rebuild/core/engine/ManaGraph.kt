package com.mana.rebuild.core.engine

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
        require(this.outputs.isNotEmpty()) { "Graph must declare at least one output" }
        val declared = mutableSetOf<String>()
        for (node in this.nodes) {
            require(node.id.isNotBlank()) { "Node id must not be blank" }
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
        }
        require(this.outputs.all { it in declared }) { "Every graph output must reference a declared node" }
    }

    fun run(inputs: Map<String, ManaTensor>): Map<String, ManaTensor> {
        val values = LinkedHashMap<String, ManaTensor>()
        for (node in nodes) {
            values[node.id] = when (node) {
                is ManaGraphNode.Input -> inputs[node.id]
                    ?: throw IllegalArgumentException("Missing graph input: ${node.id}")
                is ManaGraphNode.Constant -> node.tensor
                is ManaGraphNode.Add -> ManaCpuOps.add(values.getValue(node.left), values.getValue(node.right))
                is ManaGraphNode.MatMul -> ManaCpuOps.matmul(values.getValue(node.left), values.getValue(node.right))
                is ManaGraphNode.Relu -> ManaCpuOps.relu(values.getValue(node.input))
                is ManaGraphNode.Softmax -> ManaCpuOps.softmaxLastDimension(values.getValue(node.input))
                is ManaGraphNode.LayerNorm -> ManaCpuOps.layerNormLastDimension(values.getValue(node.input))
            }
        }
        return outputs.associateWith { values.getValue(it) }
    }
}
