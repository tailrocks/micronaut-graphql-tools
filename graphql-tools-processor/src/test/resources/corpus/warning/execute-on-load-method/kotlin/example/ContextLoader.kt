package example

import io.micronaut.scheduling.annotation.ExecuteOn
import jakarta.inject.Singleton
import org.dataloader.BatchLoaderEnvironment
import org.dataloader.BatchLoaderWithContext
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionStage

@Singleton
open class ContextLoader : BatchLoaderWithContext<String, String> {

    @ExecuteOn("io")
    override fun load(keys: List<String>, environment: BatchLoaderEnvironment): CompletionStage<List<String>> =
        CompletableFuture.completedFuture(keys)

}
