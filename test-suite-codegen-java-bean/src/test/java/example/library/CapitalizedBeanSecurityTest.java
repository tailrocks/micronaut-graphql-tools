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
package example.library;

import example.generated.probe.model.DeepImpl;
import example.generated.probe.model.GuardedImpl;
import example.generated.probe.model.NameProbeInput;
import example.generated.probe.model.SecretProbe;
import example.generated.probe.model.TwoInterfacesImpl;
import graphql.ExecutionInput;
import graphql.ExecutionResult;
import graphql.GraphQL;
import graphql.schema.GraphQLSchema;
import io.micronaut.context.ApplicationContext;
import io.micronaut.context.annotation.Requires;
import io.micronaut.core.beans.BeanIntrospection;
import io.micronaut.core.type.Argument;
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver;
import jakarta.inject.Singleton;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

// An anonymous request for a protected field whose SDL name starts with a capital letter is denied, over the models that the code
// generator wrote with modelStyle BEAN and the mapping of the admin directive to the Secured annotation.
class CapitalizedBeanSecurityTest {

    private static ApplicationContext context;
    private static GraphQL graphQL;

    @BeforeAll
    static void start() {
        context = ApplicationContext.run(Map.of(
                "capitalized-bean.probe", "true",
                "micronaut.graphql.tools.schema.locations", "classpath:graphql/schema.graphqls,classpath:capitalized-bean/schema.graphqls,classpath:capitalized-bean/query.graphqls",
                "micronaut.graphql.tools.strict", "false",
                "micronaut.graphql.tools.manifest.enabled", "false",
                "micronaut.graphql.tools.allow.inert-directives", "admin"));
        graphQL = GraphQL.newGraphQL(context.getBean(GraphQLSchema.class)).build();
    }

    @AfterAll
    static void stop() {
        context.close();
    }

    private static ExecutionResult run(String query) {
        return graphQL.execute(ExecutionInput.newExecutionInput(query).build());
    }

    private static void assertDenied(String query, String root, String code) {
        ExecutionResult result = run(query);
        assertEquals(1, result.getErrors().size(), result.getErrors().toString());
        assertEquals(code, result.getErrors().get(0).getExtensions().get("code"), result.getErrors().toString());
        Map<String, Object> data = result.getData();
        assertTrue(data == null || data.get(root) == null || !((Map<?, ?>) data.get(root)).containsValue("hidden"), String.valueOf(data));
    }

    @Test
    void anAnonymousRequestForAProtectedCapitalizedFieldIsDenied() {
        assertDenied("{ secretProbe { Secret } }", "secretProbe", "UNAUTHENTICATED");
    }

    @Test
    void anAnonymousRequestForProtectedAllCapitalAndMixedCaseFieldsIsDenied() {
        for (String field : new String[] {"URL", "ALL_CAPS", "nAME", "secret2"}) {
            assertDenied("{ secretProbe { " + field + " } }", "secretProbe", "UNAUTHENTICATED");
        }
    }

    @Test
    void aFieldGuardedOnlyThroughAnInterfaceIsDeniedToAnAnonymousRequest() {
        assertDenied("{ guardedImpl { Secret } }", "guardedImpl", "UNAUTHENTICATED");
        assertDenied("{ twoInterfacesImpl { Hidden } }", "twoInterfacesImpl", "UNAUTHENTICATED");
        assertDenied("{ deepImpl { Deep } }", "deepImpl", "UNAUTHENTICATED");
    }

    @Test
    void anUnprotectedCapitalizedFieldIsServedToAnAnonymousRequest() {
        ExecutionResult result = run("{ secretProbe { Plain } guardedImpl { Open } }");
        assertTrue(result.getErrors().isEmpty(), result.getErrors().toString());
        assertEquals(Map.of("secretProbe", Map.of("Plain", "open"), "guardedImpl", Map.of("Open", "open")), result.getData());
    }

    // the runtime gives a field to the constructor, and calls no setter, when the argument has the name of the property
    @Test
    void anInputFieldWhosePropertyNameDiffersFromItsSchemaNameBindsThroughTheConstructor() {
        BeanIntrospection<NameProbeInput> introspection = BeanIntrospection.getIntrospection(NameProbeInput.class);
        assertEquals(List.of("title", "AB"), Arrays.stream(introspection.getConstructorArguments()).map(Argument::getName).toList());
        assertEquals(List.of("AB", "title"), introspection.getBeanProperties().stream().map(it -> it.getName()).sorted().toList());

        ExecutionResult result = run("{ echoNames(input: {Title: \"t\", aB: \"b\"}) }");
        assertTrue(result.getErrors().isEmpty(), result.getErrors().toString());
        assertEquals(Map.of("echoNames", "t b"), result.getData());
    }

    @Singleton
    @Requires(property = "capitalized-bean.probe", value = "true")
    @GraphQLRootResolver
    static final class Echo {
        public String echoNames(NameProbeInput input) {
            return input.getTitle() + " " + input.getAB();
        }
    }

    @Singleton
    @Requires(property = "capitalized-bean.probe", value = "true")
    @GraphQLRootResolver
    static final class Secrets {
        public SecretProbe secretProbe() {
            SecretProbe probe = new SecretProbe();
            probe.setSecret("hidden");
            probe.setURL("hidden");
            probe.setALL_CAPS("hidden");
            probe.setNAME("hidden");
            probe.setSecret2("hidden");
            probe.setPlain("open");
            return probe;
        }
    }

    @Singleton
    @Requires(property = "capitalized-bean.probe", value = "true")
    @GraphQLRootResolver
    static final class Guarded {
        public GuardedImpl guardedImpl() {
            GuardedImpl impl = new GuardedImpl();
            impl.setSecret("hidden");
            impl.setOpen("open");
            return impl;
        }
    }

    @Singleton
    @Requires(property = "capitalized-bean.probe", value = "true")
    @GraphQLRootResolver
    static final class Twice {
        public TwoInterfacesImpl twoInterfacesImpl() {
            TwoInterfacesImpl impl = new TwoInterfacesImpl();
            impl.setHidden("hidden");
            return impl;
        }
    }

    @Singleton
    @Requires(property = "capitalized-bean.probe", value = "true")
    @GraphQLRootResolver
    static final class Deep {
        public DeepImpl deepImpl() {
            DeepImpl impl = new DeepImpl();
            impl.setDeep("hidden");
            return impl;
        }
    }
}
