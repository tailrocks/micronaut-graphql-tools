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
//
// The constraints also lift a core module that the library does not use (for example micronaut-http-client-jdk) when the application has it:
// the intent is one core version for the whole application. They are on `api`, so both published variants carry them: a consumer's compile
// classpath resolves one core version as well as its runtime classpath. The published POM carries none of them: Maven 3 ignores the
// dependencyManagement of a dependency, but Maven 4 may apply it transitively, and a pin at the floor would pull a consumer's newer core
// back to it (#1505). A Maven consumer sets `micronaut.core.version` instead.
plugins {
    `java-library`
}

val coreFloor = versionCatalogs.named("libs").findVersion("micronaut-core-floor").get().requiredVersion
val core = versionCatalogs.named("mn")

val coreModules = core.libraryAliases
    .map { core.findLibrary(it).get().get() }
    .filter { it.group == "io.micronaut" && !it.name.endsWith("-bom") }
    .distinctBy { it.name }
    .sortedBy { it.name }
    .map { it.name }

dependencies {
    constraints {
        coreModules.forEach { name ->
            add("api", "io.micronaut:$name") {
                version { require(coreFloor) }
                because("the Micronaut core modules must resolve to one version, at the floor of the core line or newer (#1630)")
            }
        }
    }
}

// Removes the constraints of this plugin from the generated POM, and the dependencyManagement element when nothing else is left in it.
pluginManager.withPlugin("maven-publish") {
    val added = coreModules.toSet()
    extensions.getByType<PublishingExtension>().publications.withType<MavenPublication>().configureEach {
        pom.withXml {
            val managed = asElement().getElementsByTagName("dependencyManagement").item(0)
            val list = (managed as org.w3c.dom.Element?)?.getElementsByTagName("dependencies")?.item(0)
            if (list != null) {
                fun org.w3c.dom.Element.text(tag: String) = getElementsByTagName(tag).item(0)?.textContent
                val entries = (0 until list.childNodes.length).map { list.childNodes.item(it) }.filterIsInstance<org.w3c.dom.Element>()
                entries.filter { it.text("groupId") == "io.micronaut" && it.text("artifactId") in added }.forEach { entry ->
                    entry.previousSibling?.takeIf { it.nodeType == org.w3c.dom.Node.TEXT_NODE && it.textContent.isBlank() }?.let(list::removeChild)
                    list.removeChild(entry)
                }
                if (!list.hasChildNodes() || (0 until list.childNodes.length).none { list.childNodes.item(it) is org.w3c.dom.Element }) {
                    managed!!.parentNode.removeChild(managed)
                }
            }
        }
    }
}
