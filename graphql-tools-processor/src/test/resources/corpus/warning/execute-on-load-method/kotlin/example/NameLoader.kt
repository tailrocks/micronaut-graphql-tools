package example

import io.micronaut.scheduling.annotation.ExecuteOn
import jakarta.inject.Singleton
import org.dataloader.BatchLoader
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionStage

@Singleton
open class NameLoader : BatchLoader<String, String> {

    @ExecuteOn("io")
    override fun load(keys: List<String>): CompletionStage<List<String>> = CompletableFuture.completedFuture(keys)

}
