package example

import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import jakarta.inject.Singleton
import jakarta.validation.ConstraintViolation
import jakarta.validation.ConstraintViolationException
import jakarta.validation.ElementKind
import jakarta.validation.Path
import java.lang.reflect.Proxy

@Singleton
@GraphQLRootResolver
class Query {

    fun invalid(): String {
        throw ConstraintViolationException(linkedSetOf(
            violation("must not be blank", listOf(node("invalid", ElementKind.METHOD), node("book", ElementKind.PARAMETER), node("title", ElementKind.PROPERTY))),
            violation("must be positive", listOf(node("invalid", ElementKind.METHOD), node("count", ElementKind.PARAMETER)))))
    }

    fun invalidElements(): String {
        throw ConstraintViolationException(linkedSetOf(
            violation("plain", listOf(node("m", ElementKind.METHOD), node("bag", ElementKind.PARAMETER), element("item", 1))),
            violation("bracketed", listOf(node("m", ElementKind.METHOD), node("crate", ElementKind.PARAMETER), element("<crate item>", 2))),
            violation("built in", listOf(node("m", ElementKind.METHOD), node("list", ElementKind.PARAMETER), element("<list element>", 0)))))
    }

    private fun node(name: String, kind: ElementKind): Path.Node =
        proxy(Path.Node::class.java, mapOf("getName" to name, "getKind" to kind, "isInIterable" to false))

    private fun element(name: String, index: Int): Path.Node =
        proxy(Path.Node::class.java, mapOf("getName" to name, "getKind" to ElementKind.CONTAINER_ELEMENT, "isInIterable" to true, "getIndex" to index))

    private fun violation(message: String, nodes: List<Path.Node>): ConstraintViolation<*> {
        val path: Path = proxy(Path::class.java, mapOf("iterator" to nodes.iterator()))
        return proxy(ConstraintViolation::class.java, mapOf("getMessage" to message, "getPropertyPath" to path))
    }

    @Suppress("UNCHECKED_CAST")
    private fun <T> proxy(type: Class<*>, answers: Map<String, Any?>): T =
        Proxy.newProxyInstance(Query::class.java.classLoader, arrayOf(type)) { proxy, method, args ->
            when {
                answers.containsKey(method.name) -> answers[method.name]
                method.name == "hashCode" -> System.identityHashCode(proxy)
                method.name == "equals" -> proxy === args[0]
                method.name == "toString" -> type.simpleName
                else -> null
            }
        } as T

}
