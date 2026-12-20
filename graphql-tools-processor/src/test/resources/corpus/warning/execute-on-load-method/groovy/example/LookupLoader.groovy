package example

import io.micronaut.scheduling.annotation.ExecuteOn
import jakarta.inject.Singleton
import org.dataloader.MappedBatchLoader

import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionStage

@Singleton
class LookupLoader implements MappedBatchLoader<String, String> {

    @Override
    @ExecuteOn('io')
    CompletionStage<Map<String, String>> load(Set<String> keys) {
        return CompletableFuture.completedFuture([:])
    }

}
