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
package io.micronaut.graphql.tools.maven

import org.apache.maven.plugin.MojoExecutionException
import org.apache.maven.plugin.logging.SystemStreamLog
import org.apache.maven.plugin.testing.MojoRule
import org.junit.Rule
import spock.lang.AutoCleanup
import spock.lang.Specification
import spock.lang.TempDir

import javax.xml.parsers.DocumentBuilderFactory
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.nio.file.attribute.FileTime

/**
 * The download-schema goal: the binding of a pom configuration to its parameters through the hand-written descriptor, the file that
 * it writes from a local endpoint, and the failures, which keep the previous file and show no header value.
 */
class DownloadSchemaMojoSpec extends Specification {

    static final Path SOURCES = Paths.get(System.getProperty('plugin.sources'))

    @Rule
    MojoRule rule = new MojoRule()

    @TempDir
    Path dir

    @AutoCleanup FakeSchemaServer server = new FakeSchemaServer()

    private DownloadSchemaMojo configured(String configuration) {
        Files.writeString(dir.resolve('pom.xml'), """<?xml version="1.0" encoding="UTF-8"?>
<project xmlns="http://maven.apache.org/POM/4.0.0">
  <modelVersion>4.0.0</modelVersion>
  <groupId>example</groupId>
  <artifactId>app</artifactId>
  <version>1.0</version>
  <properties>
    <api.token>token-from-a-property</api.token>
  </properties>
  <build>
    <plugins>
      <plugin>
        <groupId>io.micronaut.graphql.tools</groupId>
        <artifactId>micronaut-graphql-tools-maven-plugin</artifactId>
        <version>${System.getProperty('plugin.version')}</version>
        <configuration>
          ${configuration}
        </configuration>
      </plugin>
    </plugins>
  </build>
</project>
""")
        def project = rule.readMavenProject(dir.toFile())
        def mojo = (DownloadSchemaMojo) rule.lookupConfiguredMojo(project, 'download-schema')
        mojo.setLog(new SystemStreamLog())
        mojo
    }

    private Path defaultFile() {
        dir.resolve('src/main/resources/graphql/remote-schema.graphqls')
    }

    def "a configuration that sets only the endpoint has the defaults of every other parameter"() {
        when:
        def mojo = configured("<endpoint>${server.url()}</endpoint>")

        then:
        mojo.@endpoint == server.url()
        mojo.@outputFile == defaultFile().toFile()
        mojo.@connectTimeout == 'PT10S'
        mojo.@readTimeout == 'PT30S'
        mojo.@maxResponseBytes == '16777216'
        !mojo.@skip
        mojo.@headers == null
    }

    def "the goal writes the SDL of the endpoint to the default file, with the headers of the pom and its properties"() {
        given:
        def mojo = configured("""
            <endpoint>${server.url()}</endpoint>
            <headers>
              <Authorization>Bearer \${api.token}</Authorization>
              <X-Client>build</X-Client>
            </headers>
        """)

        when:
        mojo.execute()

        then:
        def sdl = Files.readString(defaultFile())
        sdl.contains('type Book {\n  author: Author!\n  id: ID!\n  title: String!\n}')
        sdl.endsWith('}\n')
        server.requests.size() == 1
        server.requests[0].authorization == 'Bearer token-from-a-property'
        server.requests[0]['x-client'] == 'build'
    }

    def "an unchanged schema leaves the file alone"() {
        given:
        def mojo = configured("<endpoint>${server.url()}</endpoint>")
        mojo.execute()
        def old = FileTime.fromMillis(1_000_000_000_000L)
        Files.setLastModifiedTime(defaultFile(), old)

        when:
        mojo.execute()

        then:
        Files.getLastModifiedTime(defaultFile()) == old
        server.requests.size() == 2
    }

    def "the output file, the timeouts, the limit of the response and skip come from the configuration"() {
        given:
        def mojo = configured("""
            <endpoint>${server.url()}</endpoint>
            <outputFile>\${project.basedir}/remote/other.graphqls</outputFile>
            <connectTimeout>PT5S</connectTimeout>
            <readTimeout>PT20S</readTimeout>
            <maxResponseBytes>1048576</maxResponseBytes>
        """)

        expect:
        mojo.@outputFile == dir.resolve('remote/other.graphqls').toFile()
        mojo.@connectTimeout == 'PT5S'
        mojo.@readTimeout == 'PT20S'
        mojo.@maxResponseBytes == '1048576'

        when:
        mojo.execute()

        then:
        Files.isRegularFile(dir.resolve('remote/other.graphqls'))
        !Files.exists(defaultFile())
    }

    def "a response over the limit of the configuration fails the goal with the limit, keeps the previous file and shows no body"() {
        given:
        Files.createDirectories(defaultFile().parent)
        Files.writeString(defaultFile(), 'type Query { kept: String }\n')
        server.canned(200, '{"data":"BODYMARKER' + 'x' * 2000 + '"}')
        def mojo = configured("""
            <endpoint>${server.url()}</endpoint>
            <headers><Authorization>Bearer failing-token-3d8e</Authorization></headers>
            <maxResponseBytes>1000</maxResponseBytes>
        """)

        when:
        mojo.execute()

        then:
        def e = thrown(MojoExecutionException)
        e.message == "The GraphQL endpoint ${server.shown()} sent more than 1000 bytes (maxResponseBytes), so the download stops. Raise maxResponseBytes only if the schema is that large."
        Files.readString(defaultFile()) == 'type Query { kept: String }\n'
    }

    def "skip makes no request and writes no file"() {
        given:
        def mojo = configured("<endpoint>${server.url()}</endpoint><skip>true</skip>")

        when:
        mojo.execute()

        then:
        server.requests.empty
        !Files.exists(defaultFile())
    }

    def "a failed download throws with the reason, keeps the previous file and shows no header value"() {
        given:
        Files.createDirectories(defaultFile().parent)
        Files.writeString(defaultFile(), 'type Query { kept: String }\n')
        server.canned(500, 'upstream exploded')
        def mojo = configured("""
            <endpoint>${server.url()}</endpoint>
            <headers><Authorization>Bearer failing-token-3d8e</Authorization></headers>
        """)

        when:
        mojo.execute()

        then:
        def e = thrown(MojoExecutionException)
        e.message == "The GraphQL endpoint ${server.shown()} answered with HTTP status 500 (content type application/json; the response body is omitted because the request carried credentials)"
        !e.message.contains('upstream exploded')
        !e.message.contains('failing-token')
        Files.readString(defaultFile()) == 'type Query { kept: String }\n'
    }

    def "the exception of a server that echoes the headers has no secret in its message or in the stack trace, causes included"() {
        given:
        server.echoing(401)
        def mojo = configured("""
            <endpoint>${server.url()}</endpoint>
            <headers><Authorization>Bearer echoed-token-3d8e</Authorization></headers>
        """)

        when:
        mojo.execute()

        then:
        def e = thrown(MojoExecutionException)
        e.cause == null
        e.message.contains('HTTP status 401')
        e.message.contains('the response body is omitted because the request carried credentials')
        !e.message.contains('rejected')
        def trace = new StringWriter()
        e.printStackTrace(new PrintWriter(trace))
        !trace.toString().contains('echoed-token')
    }

    def "the exception for an endpoint with a credential in its path shows no path in its message or in its causes, also when the server echoes it"() {
        given:
        server.echoingPath(status)
        def mojo = configured("<endpoint>${server.url('/v1/cap-t0k3n-9f8e7d/graphql')}</endpoint>")

        when:
        mojo.execute()

        then:
        def e = thrown(MojoExecutionException)
        e.message == "The GraphQL endpoint ${server.shown()} answered with HTTP status ${status} (content type application/json; the response body is omitted because the request carried credentials)"
        e.cause == null
        def trace = new StringWriter()
        e.printStackTrace(new PrintWriter(trace))
        !['cap-t0k3n', '/v1/', '/graphql'].any { trace.toString().contains(it) }

        where:
        status << [404, 500]
    }

    def "an unreachable endpoint with a credential in its path shows no path in its message or in its causes"() {
        given:
        def url = server.url('/v1/cap-t0k3n-9f8e7d/graphql')
        def shown = server.shown()
        server.close()
        def mojo = configured("<endpoint>${url}</endpoint><connectTimeout>PT2S</connectTimeout>")

        when:
        mojo.execute()

        then:
        def e = thrown(MojoExecutionException)
        e.message.startsWith("Cannot reach the GraphQL endpoint ${shown}: ")
        def chain = []
        for (Throwable t = e; t != null; t = t.cause) {
            chain << t
        }
        chain.every { t -> !['cap-t0k3n', '/v1/', '/graphql'].any { (t.message ?: '').contains(it) } }
        def trace = new StringWriter()
        e.printStackTrace(new PrintWriter(trace))
        !['cap-t0k3n', '/v1/', '/graphql'].any { trace.toString().contains(it) }
    }

    def "a server with introspection turned off is reported as such"() {
        given:
        server.graphql(FakeSchemaServer.SDL, false)
        def mojo = configured("<endpoint>${server.url()}</endpoint>")

        when:
        mojo.execute()

        then:
        def e = thrown(MojoExecutionException)
        e.message.contains('the server seems to have introspection disabled')
    }

    def "a missing endpoint and a bad setting fail with a message of their own"() {
        when:
        configured(configuration).execute()

        then:
        def e = thrown(MojoExecutionException)
        e.message.contains(expected)

        where:
        configuration                                                       | expected
        ''                                                                  | 'The endpoint is not set'
        '<endpoint>ftp://example.com/graphql</endpoint>'                    | 'absolute http or https URL'
        '<endpoint>http://localhost/g</endpoint><connectTimeout>10s</connectTimeout>' | "The parameter connectTimeout is '10s', which is not an ISO-8601 duration such as PT10S."
        '<endpoint>http://localhost/g</endpoint><readTimeout>PT0S</readTimeout>' | 'The readTimeout must be positive, but it is PT0S'
        '<endpoint>http://localhost/g</endpoint><maxResponseBytes>16m</maxResponseBytes>' | "The parameter maxResponseBytes is '16m', which is not a whole number of bytes such as 16777216."
        '<endpoint>http://localhost/g</endpoint><maxResponseBytes>0</maxResponseBytes>' | 'The maxResponseBytes must be positive, but it is 0.'
        '<endpoint>http://localhost/g</endpoint><maxResponseBytes>-1</maxResponseBytes>' | 'The maxResponseBytes must be positive, but it is -1.'
        '<endpoint>http://localhost/g</endpoint><maxResponseBytes>268435457</maxResponseBytes>' | 'The maxResponseBytes must be at most 268435456, but it is 268435457.'
        '<endpoint>http://localhost/g</endpoint><headers><Host>x</Host></headers>' | 'The header Host is set by the HTTP client'
    }

    def "the descriptor has no phase, requires the network, and names the parameters and properties of the mojo"() {
        given:
        def root = DocumentBuilderFactory.newInstance().newDocumentBuilder()
                .parse(getClass().getResourceAsStream('/META-INF/maven/plugin.xml')).documentElement
        def mojos = root.getElementsByTagName('mojo')
        def descriptor = (0..<mojos.length).collect { mojos.item(it) }.find { mojo ->
            mojo.getElementsByTagName('goal').item(0).textContent == 'download-schema'
        }
        def declared = descriptor.getElementsByTagName('parameter')
        def names = (0..<declared.length).collect { declared.item(it).getElementsByTagName('name').item(0).textContent }
        def configuration = descriptor.getElementsByTagName('configuration').item(0).childNodes
        def entries = (0..<configuration.length).collect { configuration.item(it) }
                .findAll { it.nodeType == org.w3c.dom.Node.ELEMENT_NODE }
                .collectEntries { [(it.nodeName): [default: it.hasAttribute('default-value') ? it.getAttribute('default-value') : null,
                                                   expression: it.textContent]] }
        def source = Files.readString(SOURCES.resolve('java/io/micronaut/graphql/tools/maven/DownloadSchemaMojo.java'))
        def fields = [:]
        (source =~ /(?s)@Parameter(?:\((.*?)\))?\n    private (\S+(?:<[^>]*>)?) (\w+);/).each { all, annotation, type, name ->
            def property = (annotation =~ /property = PROPERTY \+ "([^"]+)"/)
            def defaultValue = (annotation =~ /defaultValue = "([^"]*)"/)
            fields[name] = [property: property ? 'micronaut.graphql.tools.schema.download.' + property[0][1] : null,
                            default : defaultValue ? defaultValue[0][1] : null]
        }

        expect:
        descriptor.getElementsByTagName('phase').length == 0
        descriptor.getElementsByTagName('requiresOnline').item(0).textContent == 'true'
        descriptor.getElementsByTagName('implementation').item(0).textContent == DownloadSchemaMojo.name
        names.toSet() == fields.keySet()
        entries.keySet() == fields.keySet()
        fields.every { name, field ->
            entries[name].default == field.default && entries[name].expression == (field.property ? '${' + field.property + '}' : '')
        }
    }
}
