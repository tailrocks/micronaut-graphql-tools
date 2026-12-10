package example

import io.micronaut.graphql.tools.annotation.GraphQLTypeResolver
import jakarta.inject.Singleton

@Singleton
@GraphQLTypeResolver(Node::class)
class NodeResolver {
    fun name(node: Node): String = "user-${node.id}"
}
