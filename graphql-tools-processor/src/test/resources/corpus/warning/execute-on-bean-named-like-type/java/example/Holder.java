package example;

import io.micronaut.scheduling.annotation.ExecuteOn;
import jakarta.inject.Singleton;

@Singleton
public class Holder {

    @ExecuteOn("io")
    public String getName() {
        return "name";
    }

}
