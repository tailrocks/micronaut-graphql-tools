package example

import jakarta.inject.Singleton
import io.micronaut.graphql.tools.annotation.GraphQLArgument
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver

@Singleton
@GraphQLRootResolver
class Query {

    fun describe(rule: Rule, @GraphQLArgument("default") defaultValue: Int): String =
        rule.caseValue + ":" + rule.title + ":" + defaultValue

}
