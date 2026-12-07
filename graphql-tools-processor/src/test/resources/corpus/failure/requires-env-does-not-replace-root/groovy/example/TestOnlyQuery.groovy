package example

import io.micronaut.context.annotation.Requires
import jakarta.inject.Singleton

@Singleton
@Requires(env = 'test')
class TestOnlyQuery extends OriginalQuery {
}
