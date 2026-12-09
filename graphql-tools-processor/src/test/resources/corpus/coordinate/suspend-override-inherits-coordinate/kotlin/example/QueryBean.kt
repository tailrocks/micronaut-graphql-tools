package example

import jakarta.inject.Singleton

@Singleton
class QueryBean : InheritedBase() {

    override suspend fun classValue(): String = "keyword"

    override fun plainValue(): String = "plain"

    override suspend fun nameList(): List<String> = listOf("a", "b")

    override suspend fun maybeNames(): List<String>? = null

    override suspend fun find(term: String): List<String> = listOf(term)

}
