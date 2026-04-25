package com.example

class Demo(private val name: String) {
    fun greet(): String = "Hello from $name!"
}

fun main() {
    val demo = Demo("DurableAgents")
    println(demo.greet())
    println("Application started successfully.")
}
