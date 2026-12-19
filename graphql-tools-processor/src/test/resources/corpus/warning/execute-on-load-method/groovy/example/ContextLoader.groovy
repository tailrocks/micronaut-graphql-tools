package example

import io.micronaut.scheduling.annotation.ExecuteOn
import jakarta.inject.Singleton
import org.dataloader.BatchLoaderEnvironment
import org.dataloader.BatchLoaderWithContext

import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionStage

@Singleton
class ContextLoader implements BatchLoaderWithContext<String, String> {

    @Override
    @ExecuteOn('io')
    CompletionStage<List<String>> load(List<String> keys, BatchLoaderEnvironment environment) {
        return CompletableFuture.completedFuture(keys)
    }

}
