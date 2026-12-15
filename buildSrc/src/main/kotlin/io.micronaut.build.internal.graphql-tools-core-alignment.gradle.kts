// Keeps every Micronaut core module of a consuming Gradle application on one version (#1630). The core modules are released together, and a
// module that is raised past its siblings fails at run time: an application on the 5.2.10 platform (core 5.2.30) that adds the library has
// micronaut-inject at the floor (5.3.0, a direct requirement) while micronaut-http-server, -router and -http-netty stay at 5.2.30, and every GET
// route answers 500 with a NullPointerException in RequestLifecycle.fulfillArguments.
//
// What this publishes is one dependency constraint for each `io.micronaut` module of the core BOM, at the floor (`micronaut-core-floor`). A
// constraint adds no dependency and applies only to a module that is in the consumer's graph, so Gradle raises the core modules of the
// application together, and the version of a consumer that is newer wins. It is not the core BOM as a platform dependency, which #1505 removed:
// that carries 100+ constraints, 50+ of them third-party (Netty, Kotlin, Groovy, Jackson, Reactor, SnakeYAML), and raised those too.
// The modules come from the `mn` catalog (the core BOM of this build), so a module that Micronaut adds is covered without an edit here.
plugins {
    java
}

val coreFloor = versionCatalogs.named("libs").findVersion("micronaut-core-floor").get().requiredVersion
val core = versionCatalogs.named("mn")

dependencies {
    constraints {
        core.libraryAliases
            .map { core.findLibrary(it).get().get() }
            .filter { it.group == "io.micronaut" && !it.name.endsWith("-bom") }
            .distinctBy { it.name }
            .sortedBy { it.name }
            .forEach { module ->
                add("implementation", "io.micronaut:${module.name}") {
                    version { require(coreFloor) }
                    because("the Micronaut core modules must resolve to one version, at the floor of the core line or newer (#1630)")
                }
            }
    }
}
