package example

import io.micronaut.serde.annotation.Serdeable
import example.custom.SnakeCaseStrategy

@Serdeable(naming = SnakeCaseStrategy::class)
data class Book(val bookTitle: String)
