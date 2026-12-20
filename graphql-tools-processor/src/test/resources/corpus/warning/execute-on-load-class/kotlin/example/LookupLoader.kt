package example

import io.micronaut.scheduling.annotation.ExecuteOn
import jakarta.inject.Singleton
import org.dataloader.MappedBatchLoader
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionStage

@Singleton
open class LookupLoader : MappedBatchLoader<String, String> {

    override fun load(keys: Set<String>): CompletionStage<Map<String, String>> = CompletableFuture.completedFuture(emptyMap())

    @ExecuteOn("io")
    open fun load(key: String): String = key

}
