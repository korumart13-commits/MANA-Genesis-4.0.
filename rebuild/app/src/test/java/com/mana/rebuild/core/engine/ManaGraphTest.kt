package com.mana.rebuild.core.engine

import com.mana.rebuild.core.ManaCancellation
import com.mana.rebuild.core.ManaTaskCancelledException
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

    @Test fun graphRequiresExactRuntimeInputs() {
        val graph = ManaGraph(listOf(ManaGraphNode.Input("tokens")), listOf("tokens"))
        assertThrows(IllegalArgumentException::class.java) { graph.run(emptyMap()) }
        assertThrows(IllegalArgumentException::class.java) {
            graph.run(mapOf("tokens" to ManaTensor.vector(1f), "unexpected" to ManaTensor.vector(2f)))
        }
    }

    @Test fun graphExecutionCanBeCancelled() {
        val graph = ManaGraph(
            listOf(ManaGraphNode.Input("x"), ManaGraphNode.Relu("y", "x")),
            listOf("y")
        )
        val cancellation = ManaCancellation().apply { cancel() }
        assertThrows(ManaTaskCancelledException::class.java) {
            graph.run(mapOf("x" to ManaTensor.vector(1f)), cancellation)
        }
    }

    @Test fun graphEnforcesNodeLimit() {
        val nodes = buildList {
            add(ManaGraphNode.Input("x"))
            repeat(ManaGraph.MAX_NODES) { index ->
                val previous = if (index == 0) "x" else "n${index - 1}"
                add(ManaGraphNode.Relu("n$index", previous))
            }
        }
        assertThrows(IllegalArgumentException::class.java) {
            ManaGraph(nodes, listOf("n${ManaGraph.MAX_NODES - 1}"))
        }
    }
}
