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
package example.library

import io.micronaut.context.ApplicationContext
import io.micronaut.graphql.tools.manifest.BindingManifest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.nio.file.Path

// The startup binding manifest of the generated Kotlin contracts and models is the golden file. -Pmanifest.update rewrites it. The rows of the
// guard fixture (the secured root fields of #1219, implemented in the package example.guard) stay out of it: the golden file is compared with
// the manifests of the other languages, which build from the shared schema only.
class GeneratedManifestTest {

    @Test
    fun theStartupManifestOfTheGeneratedBindingMatchesTheGoldenFile() {
        val all = ApplicationContext.run().use { context ->
            val manifest = context.getBean(BindingManifest::class.java)
            System.getProperty("codegen.kotlin.manifest.output")?.let { manifest.write(Path.of(it)) }
            manifest.lines
        }
        assertFalse(all.any { it.startsWith("!") }, "a finding in the manifest: $all")
        val lines = all.filterNot { GUARD_FIXTURE in it }
        assertEquals(10, all.size - lines.size, "the rows of the guard fixture: $all")
        val actual = lines.joinToString("\n") + "\n"
        val update = System.getProperty("manifest.update")
        if (update != null) {
            Files.writeString(Path.of(update).resolve("binding-manifest.txt"), actual)
            return
        }
        val golden = GeneratedManifestTest::class.java.classLoader.getResourceAsStream(GOLDEN)
        assertNotNull(golden, "missing $GOLDEN")
        assertEquals(String(golden!!.readAllBytes(), Charsets.UTF_8), actual)
    }

    companion object {
        private const val GUARD_FIXTURE = " -> root ; example.guard."
        private const val GOLDEN = "manifest/binding-manifest.txt"
    }
}
