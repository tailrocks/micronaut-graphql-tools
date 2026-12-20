package example

import io.micronaut.scheduling.annotation.ExecuteOn
import jakarta.inject.Singleton

@Singleton
open class Report {

    @ExecuteOn("io")
    open fun load(keys: List<String>): List<String> = keys

}
