/*
 * Copyright 2021-2026 original authors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.micronaut.graphql.tools.gradle

import org.gradle.testkit.runner.TaskOutcome
import spock.lang.Unroll

import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * The input of the generation task that carries the dependencies: only the type mappings file of each one, so the jar of a project
 * dependency is not built and a change of a dependency without a change of its mappings file keeps the task up to date.
 */
class DependencyMappingsTransformFunctionalSpec extends PluginFunctionalSpec {

    static final String MAPPINGS = 'META-INF/micronaut-graphql-tools/type-mappings.properties'
    static final String SCHEMA_WITH_MAPPED_TYPES = 'type Query {\n  pet: Pet\n  price: Money\n}\nscalar Money\n'
    static final String RESOURCE = 'build/generated/resources/graphqlTools/main/' + MAPPINGS
    static final String CONFIGURATION_CACHE = '--configuration-cache'

    private void module(String name, String version, Map<String, String> entries) {
        def dir = project.resolve("repo/org/lib/$name/$version")
        Files.createDirectories(dir)
        Files.writeString(dir.resolve("$name-${version}.pom"), """<project xmlns="http://maven.apache.org/POM/4.0.0">
            <modelVersion>4.0.0</modelVersion><groupId>org.lib</groupId><artifactId>$name</artifactId><version>$version</version>
        </project>""")
        new ZipOutputStream(Files.newOutputStream(dir.resolve("$name-${version}.jar"))).withCloseable { zip ->
            entries.each { path, text ->
                zip.putNextEntry(new ZipEntry(path))
                zip.write(text.getBytes('UTF-8'))
                zip.closeEntry()
            }
        }
    }

    private void twoProjects(boolean groovyDsl = false) {
        settings()
        write('settings.gradle.kts', Files.readString(project.resolve('settings.gradle.kts')) + 'include("lib")\n')
        write('lib/build.gradle.kts', 'plugins { `java-library` }\n')
        write('lib/src/main/resources/' + MAPPINGS, 'Pet=org.lib.Pet\nMoney=org.lib.Money\n')
        schema(SCHEMA_WITH_MAPPED_TYPES)
        if (groovyDsl) {
            write('build.gradle', """
                plugins {
                    id 'java'
                    id 'io.micronaut.graphql.tools'
                }
                repositories {
                    exclusiveContent { forRepository { maven { url = uri('${repository()}') } }; filter { includeGroup("io.micronaut.graphql.tools") } }
                    mavenCentral()
                }
                graphqlTools {
                    addRuntimeDependency = false
                    codegen { packageName = 'example' }
                }
                dependencies { implementation project(':lib') }
            """.stripIndent())
        } else {
            write('build.gradle.kts', kotlinBuild() + '\ndependencies { implementation(project(":lib")) }\n')
        }
    }

    private void withExternalModules() {
        twoProjects()
        module('types', '1.0', [(MAPPINGS): 'Pet=org.lib.Pet\nMoney=org.lib.Money\n'])
        module('other', '1.0', ['org/lib/Other.txt': 'one'])
        module('other', '1.1', ['org/lib/Other.txt': 'two'])
        write('lib/src/main/resources/' + MAPPINGS, 'Gadget=org.lib.Gadget\n')
        write('build.gradle.kts', kotlinBuild() + '''
            repositories { maven { url = uri("repo") } }
            val otherVersion = providers.gradleProperty("otherVersion").orElse("1.0")
            dependencies {
                implementation(project(":lib"))
                implementation("org.lib:types:1.0")
                implementation(otherVersion.map { "org.lib:other:$it" })
            }
        ''')
    }

    @Unroll
    def "the dry run of the generation and of the compilation has no jar task of a project dependency on Gradle #gradle in the #dsl DSL"() {
        given:
        twoProjects(dsl == 'Groovy')

        when:
        def generate = build(gradle, 'generateGraphQL', '--dry-run')
        def compile = build(gradle, 'compileJava', '--dry-run')
        def run = build(gradle, 'generateGraphQL')

        then:
        !generate.output.contains(':lib:jar')
        !compile.output.contains(':lib:jar')
        generate.output.contains(':lib:processResources')
        run.task(':generateGraphQL').outcome == TaskOutcome.SUCCESS
        run.task(':lib:jar') == null
        Files.readString(project.resolve(RESOURCE)).contains('Money=org.lib.Money')

        where:
        [gradle, dsl] << [GRADLE_VERSIONS, ['Kotlin', 'Groovy']].combinations()
    }

    @Unroll
    def "an unrelated dependency keeps the task up to date and a change of a mappings file reruns it on Gradle #gradle"() {
        given:
        withExternalModules()

        expect:
        build(gradle, 'generateGraphQL').task(':generateGraphQL').outcome == TaskOutcome.SUCCESS

        when:
        def other = build(gradle, 'generateGraphQL', '-PotherVersion=1.1')

        then:
        other.task(':generateGraphQL').outcome == TaskOutcome.UP_TO_DATE

        when:
        build(gradle, 'clean')
        def cached = build(gradle, 'generateGraphQL', '-PotherVersion=1.1')

        then:
        cached.task(':generateGraphQL').outcome == TaskOutcome.FROM_CACHE

        when:
        write('lib/src/main/resources/' + MAPPINGS, 'Gadget=org.other.Gadget\n')
        def own = build(gradle, 'generateGraphQL')

        then:
        own.task(':generateGraphQL').outcome == TaskOutcome.SUCCESS

        when:
        module('types', '1.0', [(MAPPINGS): 'Pet=org.lib.Pet\nMoney=org.changed.Money\n'])
        def external = build(gradle, 'generateGraphQL')

        then:
        external.task(':generateGraphQL').outcome == TaskOutcome.SUCCESS
        Files.readString(project.resolve(RESOURCE)).contains('Money=org.changed.Money')

        where:
        gradle << GRADLE_VERSIONS
    }

    @Unroll
    def "the configuration cache stores the entry and reuses it on Gradle #gradle"() {
        given:
        withExternalModules()

        when:
        def first = build(gradle, 'generateGraphQL', CONFIGURATION_CACHE)
        def second = build(gradle, 'generateGraphQL', CONFIGURATION_CACHE)

        then:
        first.output.contains('Configuration cache entry stored')
        second.output.contains('Reusing configuration cache')
        second.task(':generateGraphQL').outcome == TaskOutcome.UP_TO_DATE

        when:
        write('lib/src/main/resources/' + MAPPINGS, 'Gadget=org.other.Gadget\n')
        def changed = build(gradle, 'generateGraphQL', CONFIGURATION_CACHE)

        then:
        changed.task(':generateGraphQL').outcome == TaskOutcome.SUCCESS

        where:
        gradle << GRADLE_VERSIONS
    }

    @Unroll
    def "a runtime-only project dependency is not read on Gradle #gradle"() {
        given:
        twoProjects()
        write('settings.gradle.kts', Files.readString(project.resolve('settings.gradle.kts')) + 'include("rt")\n')
        write('rt/build.gradle.kts', 'plugins { `java-library` }\n')
        write('rt/src/main/resources/' + MAPPINGS, 'Pet=org.runtime.Pet\n')
        write('lib/build.gradle.kts', 'plugins { `java-library` }\ndependencies { runtimeOnly(project(":rt")) }\n')
        write('lib/src/main/resources/' + MAPPINGS, 'Money=org.lib.Money\n')
        write('build.gradle.kts', kotlinBuild('codegen { packageName = "example"; typeMappings.put("Pet", "org.app.Pet") }')
                + '\ndependencies { implementation(project(":lib")) }\n')

        when:
        def result = build(gradle, 'generateGraphQL')

        then:
        result.task(':generateGraphQL').outcome == TaskOutcome.SUCCESS
        result.task(':rt:processResources') == null
        !Files.readString(project.resolve(RESOURCE)).contains('org.runtime.Pet')

        where:
        gradle << GRADLE_VERSIONS
    }

    @Unroll
    def "with typeMappingsFromDependencies off no dependency task runs on Gradle #gradle"() {
        given:
        twoProjects()
        write('build.gradle.kts', kotlinBuild('codegen { packageName = "example"; typeMappingsFromDependencies = false; typeMappings.put("Pet", "a.Pet"); scalars { register("Money") { type = "a.Money" } } }')
                + '\ndependencies { implementation(project(":lib")) }\n')

        when:
        def result = build(gradle, 'generateGraphQL')

        then:
        result.task(':generateGraphQL').outcome == TaskOutcome.SUCCESS
        result.task(':lib:processResources') == null
        result.task(':lib:jar') == null

        where:
        gradle << GRADLE_VERSIONS
    }

    @Unroll
    def "an unresolvable dependency fails the generation as an unresolvable class path does on Gradle #gradle"() {
        given:
        twoProjects()
        // The module exists nowhere, so Maven Central cannot add to the outcome: it is closed to the group, because a rate-limited answer
        // (HTTP 429 instead of 404) would otherwise replace the "Could not find" message that this scenario asserts.
        write('build.gradle.kts', kotlinBuild() + '''
            repositories {
                maven { url = uri("repo") }
                withType<MavenArtifactRepository>().configureEach { if (url.scheme != "file") content { excludeGroup("org.lib") } }
            }
            dependencies {
                implementation(project(":lib"))
                implementation("org.lib:missing:1.0")
            }
        ''')

        when:
        def result = buildAndFail(gradle, 'generateGraphQL')

        then:
        result.task(':generateGraphQL') == null || result.task(':generateGraphQL').outcome == TaskOutcome.FAILED
        result.output.contains("for configuration ':graphqlToolsDependencyClasspath'")
        result.output.contains('Could not find org.lib:missing:1.0')

        where:
        gradle << GRADLE_VERSIONS
    }

    @Unroll
    def "a project dependency without a resources variant fails the generation and names the project on Gradle #gradle"() {
        given:
        twoProjects()
        write('lib/build.gradle.kts', '''
            plugins { base }
            val jarFile = tasks.register<Jar>("jar") { archiveBaseName.set("lib") }
            configurations.consumable("apiElements") {
                attributes {
                    attribute(Usage.USAGE_ATTRIBUTE, objects.named(Usage.JAVA_API))
                    attribute(Category.CATEGORY_ATTRIBUTE, objects.named(Category.LIBRARY))
                    attribute(LibraryElements.LIBRARY_ELEMENTS_ATTRIBUTE, objects.named(LibraryElements.JAR))
                }
                outgoing.artifact(jarFile)
            }
        ''')

        when:
        def result = buildAndFail(gradle, 'generateGraphQL')

        then:
        result.output.contains(':lib')
        result.output.contains("graphqlToolsDependencyResources")

        where:
        gradle << GRADLE_VERSIONS
    }

    @Unroll
    def "a duplicate mapping names the components in a stable order on Gradle #gradle"() {
        given:
        twoProjects()
        write('settings.gradle.kts', Files.readString(project.resolve('settings.gradle.kts')) + 'include("beta", "alpha")\n')
        write('alpha/build.gradle.kts', 'plugins { `java-library` }\n')
        write('beta/build.gradle.kts', 'plugins { `java-library` }\n')
        write('alpha/src/main/resources/' + MAPPINGS, 'Pet=org.alpha.Pet\n')
        write('beta/src/main/resources/' + MAPPINGS, 'Pet=org.beta.Pet\n')
        module('zed', '1.0', [(MAPPINGS): 'Money=org.zed.Money\n'])
        module('abc', '2.0', [(MAPPINGS): 'Money=org.abc.Money\n'])
        write('lib/src/main/resources/' + MAPPINGS, 'Other=org.lib.Other\n')
        write('build.gradle.kts', kotlinBuild() + '''
            repositories { maven { url = uri("repo") } }
            dependencies {
                implementation(project(":lib"))
                implementation(project(":beta"))
                implementation(project(":alpha"))
                implementation("org.lib:zed:1.0")
                implementation("org.lib:abc:2.0")
            }
        ''')

        when:
        def result = build(gradle, 'generateGraphQL')
        def mappings = Files.readString(project.resolve(RESOURCE))
        def projects = (result.output =~ /The dependencies (\S+) and (\S+) map 'Pet'/)
        def modules = (result.output =~ /The dependencies (\S+) and (\S+) map 'Money'/)

        then:
        projects.find()
        projects.group(1).endsWith('dependency-mappings/project-alpha')
        projects.group(2).endsWith('dependency-mappings/project-beta')
        modules.find()
        modules.group(1).endsWith('dependency-mappings/org.lib-abc-2.0')
        modules.group(2).endsWith('dependency-mappings/org.lib-zed-1.0')
        !result.output.contains('/transforms/')
        mappings.contains('Money=org.abc.Money')

        where:
        gradle << GRADLE_VERSIONS
    }

    @Unroll
    def "a project reached only through a compileOnlyApi of another project is still read, without its jar, on Gradle #gradle"() {
        given:
        twoProjects()
        write('settings.gradle.kts', Files.readString(project.resolve('settings.gradle.kts')) + 'include("types")\n')
        write('types/build.gradle.kts', 'plugins { `java-library` }\n')
        write('types/src/main/resources/' + MAPPINGS, 'Pet=org.types.Pet\nMoney=org.types.Money\n')
        write('lib/build.gradle.kts', 'plugins { `java-library` }\ndependencies { compileOnlyApi(project(":types")) }\n')
        write('lib/src/main/resources/' + MAPPINGS, 'Gadget=org.lib.Gadget\n')

        when:
        def dryRun = build(gradle, 'generateGraphQL', '--dry-run')
        def result = build(gradle, 'generateGraphQL', CONFIGURATION_CACHE)
        def reused = build(gradle, 'generateGraphQL', CONFIGURATION_CACHE)

        then:
        !dryRun.output.contains(':types:jar')
        result.task(':generateGraphQL').outcome == TaskOutcome.SUCCESS
        result.task(':types:jar') == null
        Files.readString(project.resolve(RESOURCE)).contains('Money=org.types.Money')
        reused.output.contains('Reusing configuration cache')
        reused.task(':generateGraphQL').outcome == TaskOutcome.UP_TO_DATE

        where:
        gradle << GRADLE_VERSIONS
    }

    @Unroll
    def "swapping a dependency for one with the same mappings file but another position in the order reruns the task on Gradle #gradle"() {
        given:
        twoProjects()
        module('aaa', '1.0', [(MAPPINGS): 'Pet=org.swap.Pet\n', 'org/lib/Marker.txt': 'aaa'])
        module('zzz', '1.0', [(MAPPINGS): 'Pet=org.swap.Pet\n', 'org/lib/Marker.txt': 'zzz'])
        module('mid', '1.0', [(MAPPINGS): 'Pet=org.mid.Pet\n'])
        write('lib/src/main/resources/' + MAPPINGS, 'Money=org.lib.Money\n')
        write('build.gradle.kts', kotlinBuild() + '''
            repositories { maven { url = uri("repo") } }
            val swapped = providers.gradleProperty("swapped").orElse("aaa")
            dependencies {
                implementation(project(":lib"))
                implementation("org.lib:mid:1.0")
                implementation(swapped.map { "org.lib:$it:1.0" })
            }
        ''')

        when:
        def first = build(gradle, 'generateGraphQL')

        then:
        first.task(':generateGraphQL').outcome == TaskOutcome.SUCCESS
        first.output.contains('dependency-mappings/org.lib-aaa-1.0')

        when:
        def second = build(gradle, 'generateGraphQL', '-Pswapped=zzz')

        then:
        second.task(':generateGraphQL').outcome == TaskOutcome.SUCCESS
        second.output.contains('dependency-mappings/org.lib-mid-1.0')

        where:
        gradle << GRADLE_VERSIONS
    }

    @Unroll
    def "a java-platform project in the compile-time graph does not fail the generation on Gradle #gradle"() {
        given:
        twoProjects()
        write('settings.gradle.kts', Files.readString(project.resolve('settings.gradle.kts')) + 'include("bom")\n')
        write('bom/build.gradle.kts', 'plugins { `java-platform` }\n')
        write('build.gradle.kts', kotlinBuild() + '''
            dependencies {
                implementation(platform(project(":bom")))
                implementation(project(":lib"))
            }
        ''')

        when:
        def result = build(gradle, 'generateGraphQL')

        then:
        result.task(':generateGraphQL').outcome == TaskOutcome.SUCCESS
        Files.readString(project.resolve(RESOURCE)).contains('Money=org.lib.Money')

        where:
        gradle << GRADLE_VERSIONS
    }

    @Unroll
    def "an unresolvable runtime-only dependency of a project dependency does not fail the generation on Gradle #gradle"() {
        given:
        twoProjects()
        write('lib/build.gradle.kts', 'plugins { `java-library` }\ndependencies { runtimeOnly("org.lib:missing:1.0") }\n')
        write('build.gradle.kts', kotlinBuild() + '''
            repositories { maven { url = uri("repo") } }
            dependencies { implementation(project(":lib")) }
        ''')

        when:
        def result = build(gradle, 'generateGraphQL')

        then:
        result.task(':generateGraphQL').outcome == TaskOutcome.SUCCESS
        Files.readString(project.resolve(RESOURCE)).contains('Money=org.lib.Money')

        where:
        gradle << GRADLE_VERSIONS
    }

    @Unroll
    def "only the resources of the feature variant that the project dependency selects are read on Gradle #gradle"() {
        given:
        twoProjects()
        write('lib/build.gradle.kts', '''
            plugins { `java-library` }
            group = "org.feature"
            java {
                registerFeature("extra") { usingSourceSet(sourceSets.create("extra")) }
            }
        ''')
        write('lib/src/main/resources/' + MAPPINGS, 'Pet=org.main.Pet\n')
        write('lib/src/extra/resources/' + MAPPINGS, 'Money=org.extra.Money\n')
        write('build.gradle.kts', kotlinBuild('codegen { packageName = "example"; typeMappings.put("Pet", "org.app.Pet") }') + '''
            dependencies {
                implementation(project(":lib")) { capabilities { requireCapability("org.feature:lib-extra") } }
            }
        ''')

        when:
        def result = build(gradle, 'generateGraphQL')

        then:
        result.task(':generateGraphQL').outcome == TaskOutcome.SUCCESS
        result.task(':lib:processExtraResources') != null
        result.task(':lib:processResources') == null
        Files.readString(project.resolve(RESOURCE)).contains('Money=org.extra.Money')

        where:
        gradle << GRADLE_VERSIONS
    }

    @Unroll
    def "a project of an included build is still read on Gradle #gradle"() {
        given:
        twoProjects()
        write('settings.gradle.kts', Files.readString(project.resolve('settings.gradle.kts')) + 'includeBuild("inc")\n')
        write('inc/settings.gradle.kts', 'rootProject.name = "inc"\n')
        write('inc/build.gradle.kts', 'plugins { `java-library` }\ngroup = "org.inc"\nversion = "1.0"\n')
        write('inc/src/main/resources/' + MAPPINGS, 'Pet=org.inc.Pet\nMoney=org.inc.Money\n')
        write('build.gradle.kts', kotlinBuild() + '\ndependencies { implementation("org.inc:inc:1.0") }\n')

        when:
        def result = build(gradle, 'generateGraphQL')

        then:
        result.task(':generateGraphQL').outcome == TaskOutcome.SUCCESS
        Files.readString(project.resolve(RESOURCE)).contains('Money=org.inc.Money')

        where:
        gradle << GRADLE_VERSIONS
    }

    @Unroll
    def "dependencies with the same mappings file keep their component names and the order of precedence on Gradle #gradle"() {
        given:
        twoProjects()
        write('settings.gradle.kts', Files.readString(project.resolve('settings.gradle.kts')) + 'include("middle", "alpha", "beta")\n')
        ['middle': 'org.middle.Pet', 'alpha': 'org.same.Pet', 'beta': 'org.same.Pet'].each { name, type ->
            write("$name/build.gradle.kts", 'plugins { `java-library` }\n')
            write("$name/src/main/resources/" + MAPPINGS, "Pet=$type\n")
        }
        write('lib/src/main/resources/' + MAPPINGS, 'Money=org.lib.Money\n')
        write('build.gradle.kts', kotlinBuild() + '''
            val withBeta = providers.gradleProperty("withBeta").isPresent
            dependencies {
                implementation(project(":lib"))
                implementation(project(":middle"))
                implementation(project(":alpha"))
                if (withBeta) {
                    implementation(project(":beta"))
                }
            }
        ''')

        when:
        def first = build(gradle, 'generateGraphQL')

        then:
        first.output.contains('dependency-mappings/project-alpha')
        first.output.contains('dependency-mappings/project-middle')

        when:
        def second = build(gradle, 'generateGraphQL', '-PwithBeta=true')

        then:
        second.task(':generateGraphQL').outcome == TaskOutcome.SUCCESS
        second.output.contains('dependency-mappings/project-alpha')
        second.output.contains('dependency-mappings/project-middle')
        !second.output.contains('dependency-mappings/main')

        where:
        gradle << GRADLE_VERSIONS
    }
}
