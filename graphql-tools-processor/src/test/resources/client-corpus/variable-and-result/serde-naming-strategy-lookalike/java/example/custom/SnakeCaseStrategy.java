package example.custom;

import io.micronaut.core.annotation.AnnotatedElement;
import io.micronaut.serde.config.naming.PropertyNamingStrategy;

public final class SnakeCaseStrategy implements PropertyNamingStrategy {

    @Override
    public String translate(AnnotatedElement element) {
        return element.getName();
    }
}
