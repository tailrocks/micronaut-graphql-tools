package example;

import io.micronaut.scheduling.annotation.ExecuteOn;
import jakarta.inject.Singleton;

import java.util.List;

@Singleton
public class Report {

    @ExecuteOn("io")
    public List<String> load(List<String> keys) {
        return keys;
    }

}
