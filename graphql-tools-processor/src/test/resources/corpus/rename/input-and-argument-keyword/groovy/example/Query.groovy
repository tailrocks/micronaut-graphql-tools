package example

import jakarta.inject.Singleton
import io.micronaut.graphql.tools.annotation.GraphQLArgument
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver

@Singleton
@GraphQLRootResolver
class Query {

    String describe(Rule rule, @GraphQLArgument("default") int defaultValue) {
        return rule.caseValue + ':' + rule.title + ':' + defaultValue
    }

}
