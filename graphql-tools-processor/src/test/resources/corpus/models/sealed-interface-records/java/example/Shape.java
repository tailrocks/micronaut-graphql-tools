package example;

import io.micronaut.core.annotation.AccessorsStyle;
import io.micronaut.core.annotation.Introspected;

@Introspected
@AccessorsStyle(readPrefixes = "")
public sealed interface Shape permits Circle, Square {
    String name();
}
