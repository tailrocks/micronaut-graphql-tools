package com.example.model

import io.micronaut.core.`annotation`.Introspected
import javax.`annotation`.processing.Generated
import kotlin.Int

@Generated("io.micronaut.graphql.tools.codegen")
@Introspected
public interface Entry : Titled {
    public val pages: Int
}
