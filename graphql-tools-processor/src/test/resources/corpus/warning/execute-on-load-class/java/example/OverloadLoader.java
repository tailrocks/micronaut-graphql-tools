package example;

import io.micronaut.scheduling.annotation.ExecuteOn;
import jakarta.inject.Singleton;
import org.dataloader.BatchLoader;

import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

@Singleton
public class OverloadLoader implements BatchLoader<String, String> {

    @Override
    public CompletionStage<List<String>> load(List<String> keys) {
        return CompletableFuture.completedFuture(keys);
    }

    @ExecuteOn("io")
    public String load(Set<String> keys) {
        return String.join(",", keys);
    }

}
