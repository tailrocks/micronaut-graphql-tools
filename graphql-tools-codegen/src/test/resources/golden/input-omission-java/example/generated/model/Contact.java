package example.generated.model;

import io.micronaut.core.annotation.Introspected;
import java.util.List;
import javax.annotation.processing.Generated;
import org.jspecify.annotations.Nullable;

@Generated("io.micronaut.graphql.tools.codegen")
@Introspected
public record Contact(
        String name,
        @Nullable String nickname,
        @Nullable Integer age,
        @Nullable Priority priority,
        int count,
        @Nullable List<String> tags,
        @Nullable Address address
) {
}
