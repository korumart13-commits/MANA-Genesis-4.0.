package com.mana.rebuild.core.engine

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class ManaGraphTest {
    @Test fun graphExecutesInDeclaredOrder() {
        val graph = ManaGraph(
            nodes = listOf(
                ManaGraphNode.Input("x"),
                ManaGraphNode.Constant("weights", ManaTensor.matrix(2, 2, floatArrayOf(1f, 0f, 0f, 1f))),
                ManaGraphNode.MatMul("projection", "x", "weights"),
                ManaGraphNode.Relu("activation", "projection")
            ),
            outputs = listOf("activation")
        )
        val result = graph.run(mapOf("x" to ManaTensor.matrix(1, 2, floatArrayOf(-2f, 3f))))
        assertArrayEquals(floatArrayOf(0f, 3f), result.getValue("activation").values(), 0f)
    }

    @Test fun graphRejectsForwardReferences() {
        assertThrows(IllegalArgumentException::class.java) {
            ManaGraph(
                listOf(ManaGraphNode.Relu("y", "x"), ManaGraphNode.Input("x")),
                listOf("y")
            )
        }
    }

    @Test fun graphRequiresAllRuntimeInputs() {
        val graph = ManaGraph(listOf(ManaGraphNode.Input("tokens")), listOf("tokens"))
        assertThrows(IllegalArgumentException::class.java) { graph.run(emptyMap()) }
    }
}
