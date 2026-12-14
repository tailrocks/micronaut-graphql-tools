package example

import graphql.ExecutionResult
import io.micronaut.configuration.graphql.GraphQLInvocation
import io.micronaut.configuration.graphql.GraphQLInvocationData
import io.micronaut.http.HttpRequest
import io.micronaut.http.MutableHttpResponse
import org.reactivestreams.Publisher
import reactor.core.publisher.Mono

class Invocation : GraphQLInvocation {

    override fun invoke(
        invocationData: GraphQLInvocationData,
        httpRequest: HttpRequest<*>,
        httpResponse: MutableHttpResponse<String>?
    ): Publisher<ExecutionResult> = Mono.empty()

}
