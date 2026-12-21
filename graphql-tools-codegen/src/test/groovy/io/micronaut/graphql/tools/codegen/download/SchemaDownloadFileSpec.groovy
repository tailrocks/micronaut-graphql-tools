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
package io.micronaut.graphql.tools.codegen.download

import spock.lang.AutoCleanup
import spock.lang.Specification
import spock.lang.Requires
import spock.lang.TempDir

import java.nio.file.FileSystems
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.FileTime
import java.nio.file.attribute.PosixFilePermission
import java.nio.file.attribute.PosixFilePermissions
import java.nio.charset.StandardCharsets

/** The file that a download writes: created with its directories, rewritten only for a change, and never half written. */
class SchemaDownloadFileSpec extends Specification {

    @AutoCleanup FakeGraphQLServer server = new FakeGraphQLServer()

    @TempDir Path dir

    private SchemaDownloadRequest request() {
        SchemaDownloadRequest.of(server.url(), [:], null, null, null)
    }

    def "the file is created with its directories and holds the SDL"() {
        given:
        def file = dir.resolve('src/main/resources/graphql/remote.graphqls')

        when:
        def written = SchemaDownload.download(request(), file)

        then:
        written
        Files.readString(file, StandardCharsets.UTF_8) == SchemaDownload.fetch(request())
        Files.list(file.parent).map { it.fileName.toString() }.toList() == ['remote.graphqls']
    }

    def "a download of the same schema leaves the file and its modification time alone"() {
        given:
        def file = dir.resolve('remote.graphqls')
        SchemaDownload.download(request(), file)
        def old = FileTime.fromMillis(1_000_000_000_000L)
        Files.setLastModifiedTime(file, old)

        when:
        def written = SchemaDownload.download(request(), file)

        then:
        !written
        Files.getLastModifiedTime(file) == old
    }

    def "the same schema in another order of the server does not change the file"() {
        given:
        def file = dir.resolve('remote.graphqls')
        SchemaDownload.download(request(), file)
        def before = Files.readAllBytes(file)
        server.graphql(Schemas.BOOKS_REORDERED)

        when:
        def written = SchemaDownload.download(request(), file)

        then:
        !written
        Files.readAllBytes(file) == before
    }

    def "a changed schema rewrites the file"() {
        given:
        def file = dir.resolve('remote.graphqls')
        SchemaDownload.download(request(), file)
        server.graphql(Schemas.MINIMAL)

        when:
        def written = SchemaDownload.download(request(), file)

        then:
        written
        Schemas.withoutEngineDirectives(Files.readString(file)) == 'schema {\n  query: Query\n}\n\ntype Query {\n  hello: String\n}\n'
    }

    def "a failed download leaves the previous file as it was"() {
        given:
        def file = dir.resolve('remote.graphqls')
        Files.writeString(file, 'type Query { kept: String }\n')
        server.canned(500, 'down', 'text/plain')

        when:
        SchemaDownload.download(request(), file)

        then:
        thrown(SchemaDownloadException)
        Files.readString(file) == 'type Query { kept: String }\n'
        Files.list(dir).count() == 1
    }

    def "a file that cannot be replaced is reported with its path and leaves no temporary file"() {
        given:
        def blocked = dir.resolve('remote.graphqls')
        Files.createDirectories(blocked.resolve('inner'))

        when:
        SchemaDownload.download(request(), blocked)

        then:
        def e = thrown(SchemaDownloadException)
        e.message.startsWith("Cannot write the schema to ${blocked}")
        Files.list(dir).map { it.fileName.toString() }.toList() == ['remote.graphqls']
    }

    def "a relative path is resolved against the working directory of the caller"() {
        given:
        def relative = Path.of("build/schema-download-spec-${UUID.randomUUID()}/remote.graphqls")

        when:
        SchemaDownload.download(request(), relative)

        then:
        Files.isRegularFile(relative)

        cleanup:
        relative.toAbsolutePath().parent.toFile().deleteDir()
    }

    private static boolean posix() {
        FileSystems.default.supportedFileAttributeViews().contains('posix')
    }

    @Requires({ SchemaDownloadFileSpec.posix() })
    def "a new file has the mode of any file that Files.write creates, not the owner-only mode of a temporary file"() {
        given:
        def probe = dir.resolve('probe')
        Files.write(probe, [1] as byte[])
        def file = dir.resolve('remote.graphqls')

        when:
        SchemaDownload.download(request(), file)

        then:
        Files.getPosixFilePermissions(file) == Files.getPosixFilePermissions(probe)
    }

    @Requires({ SchemaDownloadFileSpec.posix() })
    def "the file that a changed schema replaces keeps its permissions"() {
        given:
        def file = dir.resolve('remote.graphqls')
        Files.writeString(file, 'type Query { old: Int }\n')
        def mode = PosixFilePermissions.fromString('rw-rw-r--')
        Files.setPosixFilePermissions(file, mode)

        when:
        def written = SchemaDownload.download(request(), file)

        then:
        written
        Files.getPosixFilePermissions(file) == mode

        when: 'a stricter mode is kept as well'
        Files.writeString(file, 'type Query { old: Int }\n')
        def strict = PosixFilePermissions.fromString('rw-------')
        Files.setPosixFilePermissions(file, strict)
        SchemaDownload.download(request(), file)

        then:
        Files.getPosixFilePermissions(file) == strict
    }

    @Requires({ SchemaDownloadFileSpec.posix() })
    def "a symbolic link is written through and stays a link"() {
        given:
        def real = Files.createDirectories(dir.resolve('real')).resolve('schema.graphqls')
        Files.writeString(real, 'type Query { old: Int }\n')
        def link = dir.resolve('remote.graphqls')
        Files.createSymbolicLink(link, real)

        when:
        def written = SchemaDownload.download(request(), link)

        then:
        written
        Files.isSymbolicLink(link)
        Files.readString(real, StandardCharsets.UTF_8) == SchemaDownload.fetch(request())
        Files.list(real.parent).count() == 1
    }

    @Requires({ SchemaDownloadFileSpec.posix() })
    def "a link to a file that does not exist yet creates that file, with its directories"() {
        given:
        def real = dir.resolve('elsewhere/deeper/schema.graphqls')
        def link = dir.resolve('remote.graphqls')
        Files.createSymbolicLink(link, real)

        when:
        SchemaDownload.download(request(), link)

        then:
        Files.isSymbolicLink(link)
        Files.readString(real, StandardCharsets.UTF_8) == SchemaDownload.fetch(request())
    }
}
