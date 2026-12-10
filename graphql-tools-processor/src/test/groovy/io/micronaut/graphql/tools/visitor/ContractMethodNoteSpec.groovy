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
package io.micronaut.graphql.tools.visitor

import spock.lang.Specification

import javax.tools.Diagnostic

/**
 * A method of an interface contract that binds no field of the interface is reported as a note, at the method, under javac:
 * the build passes with it, also with {@code -Werror}, and a field that an {@code extend interface} adds to the interface binds it.
 */
class ContractMethodNoteSpec extends Specification {

    static final String SCHEMA = '''\
type Query {
  node: Node
}
interface Node {
  id: ID!
}
type User implements Node {
  id: ID!
  name: String!
}
'''

    static final String EXTENDED_SCHEMA = '''\
type Query {
  node: Node
}
interface Node {
  id: ID!
}
extend interface Node {
  name: String!
}
type User implements Node {
  id: ID!
  name: String!
}
'''

    def "a contract method that binds no field of its interface is one note, and the build passes with -Werror"() {
        when:
        def result = compilation(SCHEMA).compilerFlag('-Werror').compile()

        then:
        result.success
        result.errors.empty
        result.warnings.empty
        result.findingNotes.size() == 1
        result.findingNotes[0].startsWith('[unbound-resolver-method] example.NodeResolver#name(example.Node): ')
        result.findingNotes[0].contains('so this is a note and the startup decides')
    }

    def "the note of a contract method carries the source line of the method"() {
        when:
        def result = compilation(SCHEMA).compile()
        def note = result.diagnostics.find {
            it.kind == Diagnostic.Kind.NOTE && it.getMessage(Locale.ROOT).startsWith('[unbound-resolver-method]')
        }

        then:
        note != null
        note.source != null
        note.source.name.endsWith('/example/NodeResolver.java')
        note.lineNumber > 0
        note.source.getCharContent(true).toString().readLines()[(int) note.lineNumber - 1].contains('public String name(Node node)')
    }

    def "a field that an extend interface adds to the interface binds the contract method, so no note reports it"() {
        when:
        def result = compilation(EXTENDED_SCHEMA).compile()

        then:
        result.success
        result.errors.empty
        result.findingNotes.findAll { it.startsWith('[unbound-resolver-method]') }.empty
    }

    private static VisitorCompilation compilation(String schema) {
        return new VisitorCompilation()
                .schema('schema.graphqls', schema)
                .source('example.Node', '''\
package example;
import io.micronaut.graphql.tools.annotation.GraphQLType;
@GraphQLType
public interface Node {
    String getId();
}''')
                .source('example.User', '''\
package example;
public class User implements Node {
    public String getId() { return "7"; }
    public String getName() { return "ann"; }
}''')
                .source('example.NodeResolver', '''\
package example;
import jakarta.inject.Singleton;
import io.micronaut.graphql.tools.annotation.GraphQLTypeResolver;
@Singleton
@GraphQLTypeResolver(Node.class)
public class NodeResolver {
    public String name(Node node) { return "user-" + node.getId(); }
}''')
                .source('example.Query', '''\
package example;
import jakarta.inject.Singleton;
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver;
@Singleton
@GraphQLRootResolver
public class Query {
    public Node node() { return new User(); }
}''')
    }
}
