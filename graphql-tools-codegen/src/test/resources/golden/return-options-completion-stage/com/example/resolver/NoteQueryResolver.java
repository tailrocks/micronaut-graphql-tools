package com.example.resolver;

import io.micronaut.graphql.tools.resolver.QueryResolver;
import java.util.concurrent.CompletionStage;
import javax.annotation.processing.Generated;
import org.jspecify.annotations.Nullable;

/**
 * The resolver contract of the field Query.note.
 */
@Generated("io.micronaut.graphql.tools.codegen")
public interface NoteQueryResolver extends QueryResolver {
    CompletionStage<@Nullable String> note();
}
