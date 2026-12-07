package example

import groovy.transform.CompileStatic
import io.micronaut.graphql.tools.annotation.GraphQLType

@CompileStatic
@GraphQLType
class SecurityError implements PayloadError {
    String code = 'AUTH'
}
