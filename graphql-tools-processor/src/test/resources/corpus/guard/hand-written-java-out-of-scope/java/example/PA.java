package example;

import io.micronaut.core.annotation.Introspected;
import jakarta.annotation.security.RolesAllowed;

@Introspected
public interface PA {

    @RolesAllowed("ADMIN")
    Integer getX();

}
