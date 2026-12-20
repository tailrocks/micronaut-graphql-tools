package com.example.model;

import graphql.execution.DataFetcherResult;
import io.micronaut.core.annotation.Introspected;
import java.time.Instant;
import java.util.List;
import javax.annotation.processing.Generated;
import org.jspecify.annotations.Nullable;

@Generated("io.micronaut.graphql.tools.codegen")
@Introspected
public record Book(
        String id,
        DataFetcherResult<String> title,
        DataFetcherResult<Integer> year,
        DataFetcherResult<@Nullable String> subtitle,
        DataFetcherResult<@Nullable Instant> added,
        List<DataFetcherResult<Review>> reviews,
        @Nullable List<DataFetcherResult<@Nullable String>> notes
) implements Node {
}
