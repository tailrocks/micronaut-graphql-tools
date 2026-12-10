package example

@JvmSuppressWildcards
interface C2 {
    @JvmSuppressWildcards(suppress = false)
    suspend fun f(l: Long): List<String>
    @JvmSuppressWildcards(suppress = false)
    suspend fun f(s: String, t: String): List<String>
}
