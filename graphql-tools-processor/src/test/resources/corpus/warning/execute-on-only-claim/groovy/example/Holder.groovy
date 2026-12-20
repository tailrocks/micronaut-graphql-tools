package example

import io.micronaut.scheduling.annotation.ExecuteOn
import jakarta.inject.Singleton

@Singleton
class Holder {

    @ExecuteOn('io')
    String getName() {
        return 'name'
    }

}
