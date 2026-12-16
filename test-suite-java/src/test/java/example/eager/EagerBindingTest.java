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
package example.eager;

import example.host.HostGraphQLFactory;
import graphql.schema.GraphQLSchema;
import io.micronaut.context.ApplicationContext;
import io.micronaut.context.exceptions.BeanInstantiationException;
import io.micronaut.graphql.tools.binding.BindingCode;
import io.micronaut.graphql.tools.exceptions.SchemaBindingException;
import io.micronaut.runtime.server.EmbeddedServer;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static example.support.BindingHarness.bindingFailure;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EagerBindingTest {

    private static final Map<String, Object> PORT = Map.of("micronaut.server.port", -1);

    @Test
    void aValidSchemaStartsTheServerWithTheSchemaAlreadyBound() {
        try (EmbeddedServer server = ApplicationContext.run(EmbeddedServer.class, PORT)) {
            assertNotNull(server.getApplicationContext().getBean(GraphQLSchema.class).getQueryType()
                    .getFieldDefinition("allBooks"));
        }
    }

    @Test
    void aBrokenBindingFailsTheServerStart() {
        BeanInstantiationException e = assertThrows(BeanInstantiationException.class,
                () -> ApplicationContext.run(EmbeddedServer.class, PORT, BrokenBindingFactory.ENVIRONMENT));

        String message = bindingFailure(e).getMessage();
        assertTrue(message.contains("Query.unbound"), message);
    }

    @Test
    void aBrokenBindingFailsTheServerStartWhenTheApplicationBuildsItsOwnGraphQL() {
        BeanInstantiationException e = assertThrows(BeanInstantiationException.class,
                () -> ApplicationContext.run(EmbeddedServer.class, PORT,
                        BrokenBindingFactory.ENVIRONMENT, HostGraphQLFactory.ENVIRONMENT));

        String message = bindingFailure(e).getMessage();
        assertTrue(message.contains("Query.unbound"), message);
    }

    @Test
    void aWrappedListReturnCannotBindToOneAbstractValue() {
        BeanInstantiationException e = assertThrows(BeanInstantiationException.class,
                () -> ApplicationContext.run(EmbeddedServer.class, contractPort("list-mismatch"),
                        ReturnTypeContractFactory.ENVIRONMENT));

        assertReturnTypeMismatch(e, "Query.listMismatch", "listMismatch");
    }

    @Test
    void aWrappedScalarReturnCannotBindToAnotherBuiltInScalar() {
        BeanInstantiationException e = assertThrows(BeanInstantiationException.class,
                () -> ApplicationContext.run(EmbeddedServer.class, contractPort("scalar-mismatch"),
                        ReturnTypeContractFactory.ENVIRONMENT));

        assertReturnTypeMismatch(e, "Query.scalarMismatch", "scalarMismatch");
    }

    @Test
    void aWrappedBuiltInScalarReturnBindsToItsMatchingSchemaType() {
        try (EmbeddedServer server = ApplicationContext.run(EmbeddedServer.class,
                contractPort("scalar-match"), ReturnTypeContractFactory.ENVIRONMENT)) {
            assertNotNull(server.getApplicationContext().getBean(GraphQLSchema.class).getQueryType()
                    .getFieldDefinition("scalarMatch"));
        }
    }

    @Test
    void aDomainObjectThatIsIterableStillBindsToASingleValuedField() {
        try (EmbeddedServer server = ApplicationContext.run(EmbeddedServer.class,
                contractPort("iterable-domain"), ReturnTypeContractFactory.ENVIRONMENT)) {
            assertNotNull(server.getApplicationContext().getBean(GraphQLSchema.class).getQueryType()
                    .getFieldDefinition("iterableDomain"));
        }
    }

    @Test
    void withEagerInitOffTheBrokenServerStartsAndTheBindingFailsOnFirstUse() {
        Map<String, Object> lazy = Map.of("micronaut.server.port", -1, "micronaut.graphql.tools.eager-init", false);
        try (EmbeddedServer server = ApplicationContext.run(EmbeddedServer.class, lazy,
                BrokenBindingFactory.ENVIRONMENT)) {
            assertThrows(BeanInstantiationException.class,
                    () -> server.getApplicationContext().getBean(GraphQLSchema.class));
        }
    }

    private static Map<String, Object> contractPort(String testCase) {
        return Map.of("micronaut.server.port", -1, ReturnTypeContractFactory.CASE_PROPERTY, testCase);
    }

    private static void assertReturnTypeMismatch(BeanInstantiationException exception, String coordinate, String method) {
        SchemaBindingException failure = bindingFailure(exception);
        assertEquals(BindingCode.INCORRECT_CLASS_MAPPING, failure.getCode());
        assertEquals(coordinate, failure.getCoordinate());
        assertTrue(failure.getMessage().contains("GraphQL coordinate: " + coordinate), failure.getMessage());
        assertTrue(failure.getMessage().contains("Mapped method: "), failure.getMessage());
        assertTrue(failure.getMessage().contains("Mapped method: " + method + "()"), failure.getMessage());
    }

}
