package example

import jakarta.inject.Singleton

@Singleton
class Bean : GenericContract<String>, PlainContract {

    override suspend fun gen(x: String): List<String> = listOf("gen:$x")

    override suspend fun boxed(): String = "boxed"

    override suspend fun sup(): List<String> = listOf("SUP")

}
