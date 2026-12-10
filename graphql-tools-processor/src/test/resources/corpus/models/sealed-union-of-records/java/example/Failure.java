package example;

import io.micronaut.core.annotation.AccessorsStyle;
import io.micronaut.core.annotation.Introspected;

@Introspected
@AccessorsStyle(readPrefixes = "")
public sealed interface Failure extends Payload permits Timeout, Denied {
    String reason();
}
