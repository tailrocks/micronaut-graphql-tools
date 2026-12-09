package example

import jakarta.inject.Singleton

@Singleton
class Q : D1, D2 {
    override suspend fun gv(): List<String> = listOf("G")
}
