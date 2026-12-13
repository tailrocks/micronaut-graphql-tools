package example;

import io.micronaut.context.annotation.Replaces;
import jakarta.inject.Singleton;

@Replaces(OriginalQuery.class)
@Singleton
public class ReplacementQuery extends OriginalQuery {
}
