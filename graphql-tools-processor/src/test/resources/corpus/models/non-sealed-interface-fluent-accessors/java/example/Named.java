package example;

import io.micronaut.core.annotation.AccessorsStyle;
import io.micronaut.core.annotation.Introspected;

@Introspected
@AccessorsStyle(readPrefixes = "")
public non-sealed interface Named extends Labelled {
    String name();
}
