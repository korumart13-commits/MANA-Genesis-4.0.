# /mana-dispatch

Decompose the current MANA objective into dependency-ordered work packages. Assign each package one owner, disjoint file scope, explicit inputs/outputs and acceptance checks. Identify independent work. Do not claim parallel execution unless separate workers actually ran. Preserve one canonical MANA identity and state.