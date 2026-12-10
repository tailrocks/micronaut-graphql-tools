package example

import io.micronaut.graphql.tools.annotation.GraphQLTypeResolver
import jakarta.inject.Singleton

@Singleton
@GraphQLTypeResolver(Section::class)
class SectionResolver {
    fun summary(section: Section): String = "resolved ${section.title}"
}
