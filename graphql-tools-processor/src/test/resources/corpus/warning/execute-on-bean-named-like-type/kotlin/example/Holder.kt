package example

import io.micronaut.scheduling.annotation.ExecuteOn
import jakarta.inject.Singleton

@Singleton
open class Holder {

    @ExecuteOn("io")
    open fun getName(): String = "name"

}
