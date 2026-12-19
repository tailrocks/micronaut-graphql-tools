package example

import io.micronaut.scheduling.annotation.ExecuteOn
import jakarta.inject.Singleton
import org.dataloader.BatchLoader

import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionStage

@Singleton
class OverloadLoader implements BatchLoader<String, String> {

    @Override
    CompletionStage<List<String>> load(List<String> keys) {
        return CompletableFuture.completedFuture(keys)
    }

    @ExecuteOn('io')
    String load(Set<String> keys) {
        return keys.join(',')
    }

}
