package example

import jakarta.inject.Singleton

@Singleton
class Q : C1, C2 {
    override suspend fun f(l: Long): List<String> = listOf("L")
    override suspend fun f(s: String, t: String): List<String> = listOf("SS")
    override suspend fun f(i: Int): List<String> = listOf("I:$i")
    override suspend fun f(s: String): List<String> = listOf("S:$s")
}
