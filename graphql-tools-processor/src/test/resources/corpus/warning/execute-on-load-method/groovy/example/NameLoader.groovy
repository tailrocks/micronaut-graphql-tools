package example

import io.micronaut.scheduling.annotation.ExecuteOn
import jakarta.inject.Singleton
import org.dataloader.BatchLoader

import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionStage

@Singleton
class NameLoader implements BatchLoader<String, String> {

    @Override
    @ExecuteOn('io')
    CompletionStage<List<String>> load(List<String> keys) {
        return CompletableFuture.completedFuture(keys)
    }

}
