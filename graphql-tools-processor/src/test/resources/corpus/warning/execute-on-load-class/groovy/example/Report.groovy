package example

import io.micronaut.scheduling.annotation.ExecuteOn
import jakarta.inject.Singleton

@Singleton
class Report {

    @ExecuteOn('io')
    List<String> load(List<String> keys) {
        return keys
    }

}
