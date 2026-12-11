package com.example.model

import io.micronaut.core.`annotation`.Introspected
import io.micronaut.graphql.tools.input.ArgumentValue
import javax.`annotation`.processing.Generated
import kotlin.String
import kotlin.collections.List

@Generated("io.micronaut.graphql.tools.codegen")
@Introspected
public data class BookInput(
    public var id: String? = null,
    public var title: String,
    public var tags: List<String>? = null,
    public var note: ArgumentValue<String> = ArgumentValue.omitted(),
)
