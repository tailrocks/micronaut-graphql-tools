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
package example.renamed;

import example.generated.renamed.model.CardPaymentGraph;
import example.generated.renamed.model.CardPaymentSettingsGraph;
import example.generated.renamed.model.PaymentResultGraph;
import example.generated.renamed.model.PaymentSettingsGraph;
import example.generated.renamed.model.WalletPaymentGraph;
import example.generated.renamed.model.WalletPaymentSettingsGraph;
import graphql.ExecutionResult;
import graphql.GraphQL;
import graphql.schema.GraphQLSchema;
import io.micronaut.context.ApplicationContext;
import io.micronaut.context.annotation.Requires;
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver;
import jakarta.inject.Singleton;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

// The generator writes @GraphQLType(name) on a model whose generated name differs from its schema name, so an interface and a union over
// such models bind with no dictionary entry. The models here are open interfaces with a type-name suffix (the generated type
// is a Java interface, not a sealed one); hand-written classes implement them and carry no annotation of their own.
class RenamedModelsBindingTest {

    private static ApplicationContext context;
    private static GraphQL graphQL;

    @BeforeAll
    static void start() {
        context = ApplicationContext.run(Map.of(
                "renamed-models.probe", "true",
                "micronaut.graphql.tools.schema.locations", "classpath:graphql/schema.graphqls,classpath:renamed-models/schema.graphqls,classpath:renamed-models/query.graphqls",
                "micronaut.graphql.tools.manifest.enabled", "false",
                "micronaut.graphql.tools.allow.inert-directives", "asInterface,open"));
        graphQL = GraphQL.newGraphQL(context.getBean(GraphQLSchema.class)).build();
    }

    @AfterAll
    static void stop() {
        context.close();
    }

    private static Map<String, Object> data(String query) {
        ExecutionResult result = graphQL.execute(query);
        assertTrue(result.getErrors().isEmpty(), result.getErrors().toString());
        return result.getData();
    }

    @Test
    void anInterfaceBindsItsHandWrittenImplementationsOfRenamedModelsWithNoDictionary() {
        assertEquals(Map.of("paymentSettings", List.of(
                        Map.of("__typename", "CardPaymentSettings", "publicKey", "pk"),
                        Map.of("__typename", "WalletPaymentSettings", "publicKey", "pk", "walletId", "w1"))),
                data("{ paymentSettings { __typename publicKey ... on WalletPaymentSettings { walletId } } }"));
    }

    @Test
    void aUnionBindsItsHandWrittenMembersOfRenamedModelsWithNoDictionary() {
        assertEquals(Map.of("paymentResults", List.of(
                        Map.of("__typename", "CardPayment", "last4", "4242"),
                        Map.of("__typename", "WalletPayment", "walletId", "w1"))),
                data("{ paymentResults { __typename ... on CardPayment { last4 } ... on WalletPayment { walletId } } }"));
    }

    static abstract class PaymentSettings implements PaymentSettingsGraph {
        @Override
        public String getPublicKey() {
            return "pk";
        }
    }

    static final class CardSettings extends PaymentSettings implements CardPaymentSettingsGraph {
    }

    static final class WalletSettings extends PaymentSettings implements WalletPaymentSettingsGraph {
        @Override
        public String getWalletId() {
            return "w1";
        }

        @Override
        public String getWalletUrl() {
            return null;
        }
    }

    @Singleton
    @Requires(property = "renamed-models.probe", value = "true")
    @GraphQLRootResolver
    static final class Queries {
        public List<PaymentSettingsGraph> paymentSettings() {
            return List.of(new CardSettings(), new WalletSettings());
        }

        public List<PaymentResultGraph> paymentResults() {
            return List.of(new CardPaymentGraph("4242"), new WalletPaymentGraph("w1"));
        }
    }
}
