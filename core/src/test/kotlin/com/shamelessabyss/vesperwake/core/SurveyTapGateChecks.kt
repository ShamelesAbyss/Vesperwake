package com.shamelessabyss.vesperwake.core
fun main() {
    val gate=SurveyTapGate(12f)
    gate.down(0,35f,40f); gate.move(0,90f,40f); gate.move(0,35f,40f)
    check(gate.up(0,35f,40f)==null)
    gate.down(0,35f,40f); check(gate.up(0,36f,41f)==36f)
    check(gate.up(0,36f,41f)==null)
    gate.down(0,35f,40f); gate.move(1,35f,40f); check(gate.up(0,35f,40f)==null)
    gate.down(0,35f,40f); gate.cancel(); check(gate.up(0,35f,40f)==null)
    gate.down(0,35f,40f); check(gate.up(0,Float.NaN,40f)==null)
    gate.down(0,35f,40f); check(gate.up(0,35f,52f)==35f)
    println("Survey tap gate PASS: confirmed small tap, drag-return, pointer replacement, cancel, no duplicate, bounds")
}
