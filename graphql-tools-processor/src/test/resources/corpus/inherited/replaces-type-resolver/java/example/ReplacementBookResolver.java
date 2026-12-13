package example;

import io.micronaut.context.annotation.Replaces;
import jakarta.inject.Singleton;

@Replaces(OriginalBookResolver.class)
@Singleton
public class ReplacementBookResolver extends OriginalBookResolver {

    @Override
    public String summary(Book book) {
        return "replacement summary";
    }

}
