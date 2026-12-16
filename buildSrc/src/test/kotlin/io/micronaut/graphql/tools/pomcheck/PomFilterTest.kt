package io.micronaut.graphql.tools.pomcheck

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class PomFilterTest {
    private val pom = """
        <?xml version="1.0" encoding="UTF-8"?>
        <project xmlns="http://maven.apache.org/POM/4.0.0">
          <modelVersion>4.0.0</modelVersion>
          <groupId>io.micronaut.graphql.tools</groupId>
          <artifactId>micronaut-graphql-tools-bom</artifactId>
          <version>2.0.0-SNAPSHOT</version>
          <packaging>pom</packaging>
          <dependencyManagement>
            <dependencies>
              <dependency>
                <groupId>io.micronaut.graphql.tools</groupId>
                <artifactId>micronaut-graphql-tools</artifactId>
                <version>2.0.0-SNAPSHOT</version>
              </dependency>
              <dependency>
                <groupId>com.graphql-java</groupId>
                <artifactId>graphql-java</artifactId>
                <version>25.0</version>
              </dependency>
              <dependency>
                <artifactId>no-group</artifactId>
                <version>1</version>
              </dependency>
            </dependencies>
          </dependencyManagement>
          <dependencies>
            <dependency>
              <groupId>io.micronaut.graphql.tools</groupId>
              <artifactId>unmanaged-own</artifactId>
              <version>2.0.0-SNAPSHOT</version>
            </dependency>
          </dependencies>
        </project>
    """.trimIndent()

    @Test
    fun `the dependencies of the project's own group are dropped`() {
        val filtered = PomFilter.withoutGroup(pom, "io.micronaut.graphql.tools")

        assertFalse(filtered.contains("<artifactId>micronaut-graphql-tools</artifactId>"))
    }

    @Test
    fun `the project's own coordinates and every other dependency stay`() {
        val filtered = PomFilter.withoutGroup(pom, "io.micronaut.graphql.tools")

        assertTrue(filtered.contains("<artifactId>micronaut-graphql-tools-bom</artifactId>"))
        assertTrue(filtered.contains("<artifactId>graphql-java</artifactId>"))
        assertTrue(filtered.contains("<artifactId>no-group</artifactId>"))
    }

    @Test
    fun `a group that no dependency has changes no dependency`() {
        val filtered = PomFilter.withoutGroup(pom, "org.example")

        assertTrue(filtered.contains("<artifactId>micronaut-graphql-tools</artifactId>"))
    }

    @Test
    fun `an own dependency outside dependencyManagement of a BOM stays, for the structure check`() {
        val filtered = PomFilter.withoutGroup(pom, "io.micronaut.graphql.tools")

        assertTrue(filtered.contains("<artifactId>unmanaged-own</artifactId>"))
    }

    @Test
    fun `every own dependency of a module POM is dropped`() {
        val module = """
            <project xmlns="http://maven.apache.org/POM/4.0.0">
              <groupId>io.micronaut.graphql.tools</groupId>
              <artifactId>micronaut-graphql-tools-binding</artifactId>
              <version>2.0.0-SNAPSHOT</version>
              <dependencies>
                <dependency><groupId>io.micronaut.graphql.tools</groupId><artifactId>micronaut-graphql-tools</artifactId></dependency>
                <dependency><groupId>com.graphql-java</groupId><artifactId>graphql-java</artifactId></dependency>
              </dependencies>
            </project>
        """.trimIndent()

        val filtered = PomFilter.withoutGroup(module, "io.micronaut.graphql.tools")

        assertFalse(filtered.contains("<artifactId>micronaut-graphql-tools</artifactId>"))
        assertTrue(filtered.contains("<artifactId>graphql-java</artifactId>"))
    }
}
