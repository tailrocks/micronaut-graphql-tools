// Resolves every resolvable configuration of every project (and of every build script), so that one CI job downloads each
// dependency once and the other jobs read them from the seeded dependency cache (see the `dependency-cache` job of gradle.yml).
//
// The workflow passes this file with `-I`; nothing here runs unless it is passed on the command line:
//
//   ./gradlew -I .github/gradle/resolve-all-dependencies.init.gradle.kts resolveAllDependencies -PgraphqlJavaLeg=<leg>
//
// A configuration that cannot be resolved on its own (no matching variant, a deliberate conflict) is reported and skipped: the
// build and its checks are the place that fails on it. A failure of the download itself (HTTP 408, 429 or 5xx, a timeout, a dropped
// connection) is rethrown after the other configurations were tried, so that the Gradle output carries the "Could not GET ..." lines that
// .github/scripts/retry-on-download-failure.sh reads, and a partial result is never saved as the seed.

val downloadFailure = Regex(
    "Received status code (408|429|5[0-9][0-9])|" +
        "java\\.net\\.(SocketTimeoutException|ConnectException|UnknownHostException|NoRouteToHostException|SocketException)|" +
        "NoHttpResponseException|ConnectionClosedException|Read timed out|Connection reset"
)

allprojects {
    val owner = this
    tasks.register("resolveAllDependencies") {
        group = "ci"
        description = "Resolves every resolvable configuration of this project and of its build script (CI dependency seed)."
        notCompatibleWithConfigurationCache("resolves the configurations of the project at execution time")
        doLast {
            var firstDownloadFailure: Throwable? = null
            var resolved = 0
            var skipped = 0
            (owner.buildscript.configurations + owner.configurations)
                .filter { it.isCanBeResolved }
                .forEach { configuration ->
                    try {
                        configuration.resolve()
                        resolved++
                    } catch (e: Exception) {
                        if (downloadFailure.containsMatchIn(e.stackTraceToString())) {
                            if (firstDownloadFailure == null) firstDownloadFailure = e
                        } else {
                            skipped++
                            logger.warn("Skipped ${owner.path}:${configuration.name}: ${e.message?.lineSequence()?.firstOrNull()}")
                        }
                    }
                }
            logger.lifecycle("${owner.path}: resolved $resolved configurations, skipped $skipped")
            firstDownloadFailure?.let { throw it }
        }
    }
}
