package example

import jakarta.inject.Singleton

@Singleton
class NamesBean : NamesContract {

    override suspend fun names(): List<String> = listOf("N")

    override suspend fun extra(): List<String> = listOf("E")

}
