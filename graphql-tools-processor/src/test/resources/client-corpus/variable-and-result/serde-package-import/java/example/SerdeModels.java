package example;

import io.micronaut.serde.annotation.Serdeable;
import io.micronaut.serde.config.naming.SnakeCaseStrategy;

public final class SerdeModels {

    private SerdeModels() {
    }

    @Serdeable(naming = SnakeCaseStrategy.class)
    public static class Book {
        public String bookTitle;
    }
}
