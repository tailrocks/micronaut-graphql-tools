package example

import io.micronaut.scheduling.annotation.ExecuteOn
import jakarta.inject.Singleton
import org.dataloader.BatchLoaderEnvironment
import org.dataloader.MappedBatchLoaderWithContext
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionStage

@Singleton
@ExecuteOn("io")
open class TitleLoader : MappedBatchLoaderWithContext<String, String> {

    @ExecuteOn("io")
    override fun load(keys: Set<String>, environment: BatchLoaderEnvironment): CompletionStage<Map<String, String>> =
        CompletableFuture.completedFuture(emptyMap())

}
