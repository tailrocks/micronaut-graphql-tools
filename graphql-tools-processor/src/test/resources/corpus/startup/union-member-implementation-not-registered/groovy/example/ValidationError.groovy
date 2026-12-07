package example

import groovy.transform.CompileStatic
import io.micronaut.graphql.tools.annotation.GraphQLType

@CompileStatic
@GraphQLType
class ValidationError implements PayloadError {
    Integer code = 123
}
