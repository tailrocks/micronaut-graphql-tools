package example

import io.micronaut.core.annotation.Introspected

@Introspected
class TagImpl implements TagEntity {

    String id = '1'

    String label = 'first'

}
