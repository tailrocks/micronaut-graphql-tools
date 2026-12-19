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
package example.comments;

import graphql.GraphQL;
import graphql.schema.GraphQLSchema;
import graphql.schema.idl.RuntimeWiring;
import graphql.schema.idl.SchemaGenerator;
import io.micronaut.graphql.tools.binding.internal.schema.SchemaSources;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

// The runtime serves "#" comments as descriptions as graphql-java reads them, the default `raw` of
// micronaut.graphql.tools.schema.comment-descriptions (the TCK scenario comment-descriptions covers `trimmed`). The schema goes
// through the loader and the generator defaults that the runtime binder uses.
class CommentsAsDescriptionsTest {

    private static final String SDL = """
        type Query {
          # the hello
          hello(
            # arg
            n: Int
          ): String
          shelf: Shelf
        }
        # A shelf
        #
        # The shelf
        type Shelf {
          # dropped by the blank comment line
          #
          # the name
          name: String
          \"""sdl wins\"""
          # ignored
          tag: String
          level: Level
        }
        enum Level {
          # low one
          LOW
          \"""high sdl\"""
          # ignored
          HIGH
        }
        """;

    @Test
    @SuppressWarnings("unchecked")
    void introspectionServesTheCommentsAsDescriptionsWithNoConfiguration() {
        var registry = SchemaSources.load(List.of(new SchemaSources.Source("schema.graphqls", SDL))).registry();
        GraphQLSchema schema = new SchemaGenerator().makeExecutableSchema(registry, RuntimeWiring.MOCKED_WIRING);

        var graphQL = GraphQL.newGraphQL(schema).build();
        Map<String, Object> shelf = type(graphQL, "Shelf", "description fields { name description }");
        Map<String, Object> query = type(graphQL, "Query", "fields { name description args { name description } }");
        Map<String, Object> level = type(graphQL, "Level", "enumValues { name description }");

        assertEquals(" The shelf", shelf.get("description"));
        assertEquals(Map.of("name", " the name", "tag", "sdl wins", "level", ""), descriptions((List<Map<String, Object>>) shelf.get("fields")));
        Map<String, Object> hello = ((List<Map<String, Object>>) query.get("fields")).getFirst();
        assertEquals(" the hello", hello.get("description"));
        assertEquals(" arg", ((List<Map<String, Object>>) hello.get("args")).getFirst().get("description"));
        assertEquals(Map.of("LOW", " low one", "HIGH", "high sdl"),
                descriptions((List<Map<String, Object>>) level.get("enumValues")));
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> type(GraphQL graphQL, String name, String selection) {
        var result = graphQL.execute("{ __type(name: \"" + name + "\") { " + selection + " } }");
        assertTrue(result.getErrors().isEmpty(), result.getErrors().toString());
        return (Map<String, Object>) ((Map<String, Object>) result.getData()).get("__type");
    }

    private static Map<String, Object> descriptions(List<Map<String, Object>> items) {
        return items.stream().collect(Collectors.toMap(item -> (String) item.get("name"),
                item -> item.get("description") == null ? "" : item.get("description")));
    }

}
