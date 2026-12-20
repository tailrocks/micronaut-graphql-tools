package example

import io.micronaut.scheduling.annotation.ExecuteOn
import jakarta.inject.Singleton
import org.dataloader.BatchLoaderEnvironment
import org.dataloader.MappedBatchLoaderWithContext

import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionStage

@Singleton
@ExecuteOn('io')
class TitleLoader implements MappedBatchLoaderWithContext<String, String> {

    @Override
    @ExecuteOn('io')
    CompletionStage<Map<String, String>> load(Set<String> keys, BatchLoaderEnvironment environment) {
        return CompletableFuture.completedFuture([:])
    }

}
