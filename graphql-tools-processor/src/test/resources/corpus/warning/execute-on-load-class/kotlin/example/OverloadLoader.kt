package example

import io.micronaut.scheduling.annotation.ExecuteOn
import jakarta.inject.Singleton
import org.dataloader.BatchLoader
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionStage

@Singleton
open class OverloadLoader : BatchLoader<String, String> {

    override fun load(keys: List<String>): CompletionStage<List<String>> = CompletableFuture.completedFuture(keys)

    @ExecuteOn("io")
    open fun load(keys: Set<String>): String = keys.joinToString(",")

}
