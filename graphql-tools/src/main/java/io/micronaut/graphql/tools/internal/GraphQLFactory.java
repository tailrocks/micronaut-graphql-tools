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
package io.micronaut.graphql.tools.internal;

import graphql.GraphQL;
import graphql.GraphqlErrorBuilder;
import graphql.execution.DataFetcherResult;
import graphql.execution.preparsed.NoOpPreparsedDocumentProvider;
import graphql.execution.preparsed.PreparsedDocumentProvider;
import graphql.execution.instrumentation.ChainedInstrumentation;
import graphql.execution.instrumentation.Instrumentation;
import graphql.introspection.IntrospectionDisabledError;
import graphql.schema.DataFetcher;
import graphql.schema.FieldCoordinates;
import graphql.schema.GraphQLSchema;
import graphql.schema.visibility.NoIntrospectionGraphqlFieldVisibility;
import io.micronaut.context.annotation.Factory;
import io.micronaut.context.annotation.Primary;
import io.micronaut.context.annotation.Requires;
import io.micronaut.core.annotation.Internal;
import io.micronaut.graphql.tools.manifest.BindingManifest;
import io.micronaut.graphql.tools.customizer.GraphQLBuilderCustomizer;
import io.micronaut.graphql.tools.customizer.GraphQLDocumentProviderDecorator;
import io.micronaut.graphql.tools.config.FragmentCounting;
import io.micronaut.graphql.tools.config.GraphQLToolsConfiguration;
import io.micronaut.graphql.tools.execution.GraphQLProtectionListener;
import io.micronaut.graphql.tools.internal.execution.timeout.FieldTimeoutInstrumentation;
import io.micronaut.graphql.tools.internal.execution.timeout.StopFetchingAfterTimeout;
import io.micronaut.graphql.tools.internal.ws.SubscriptionsOnly;
import io.micronaut.graphql.tools.internal.execution.timeout.TimeoutScheduler;
import io.micronaut.graphql.tools.internal.protection.DocumentTokenLimit;
import io.micronaut.graphql.tools.internal.protection.DecoratedDocumentProvider;
import io.micronaut.graphql.tools.internal.protection.DocumentCache;
import io.micronaut.graphql.tools.internal.protection.EnforcedLimits;
import io.micronaut.graphql.tools.internal.protection.ExpandedLimits;
import io.micronaut.graphql.tools.internal.protection.FragmentDefinitionLimit;
import io.micronaut.graphql.tools.internal.protection.GetMutationGuard;
import io.micronaut.graphql.tools.internal.protection.ObserveOnlyLimits;
import io.micronaut.graphql.tools.internal.protection.ProtectionListeners;
import io.micronaut.graphql.tools.internal.error.LibraryDataFetcherExceptionHandler;
import io.micronaut.graphql.tools.internal.manifest.BindingManifestHolder;
import jakarta.inject.Singleton;
import java.util.ArrayList;
import java.util.List;

/**
 * Creates the {@link GraphQLSchema} bound from the application's {@code TypeDefinitionRegistry} and the
 * {@link GraphQL} bean that runs it. Each of them steps aside when the application provides an unqualified or
 * {@code @Primary} bean of that type: an application that builds its own {@code GraphQL} (instrumentation, execution
 * strategies, transport) consumes the library's {@code GraphQLSchema} bean, and an application that provides its own
 * {@code GraphQLSchema} gets no binding from the library at all. A bean with a qualifier (for example
 * {@code @Named("admin")}) does not make them step aside; the library's beans are {@code @Primary}, so an unqualified
 * injection point still gets them.
 *
 * <p>The selection is the library's own ({@code LibraryBeanSelection}) and not {@code @Secondary} with
 * {@code @Requires(missingBeans)}, because {@code missingBeans} counts a qualified bean: with one
 * {@code @Named("admin")} schema the library's schema would disappear and every unqualified injection point would get the
 * admin schema, and with {@code @EachProperty} or {@code @EachBean} beans the first injection would fail with a
 * {@code NonUniqueBeanException}. Revisit when Micronaut's {@code missingBeans} can ignore qualified beans. The
 * {@code GraphQLInvocation} needs no such rule and uses {@code @Secondary}.</p>
 *
 * <p>The {@code GraphQL} bean installs the application's {@code Instrumentation} beans and, after them, those of the limits,
 * the protection listeners and the field timeout below: none when there is no bean, no limit, no listener and no field
 * timeout, the instrumentation itself when there is one, and a {@code ChainedInstrumentation} in that order when there are
 * several. The
 * {@code GraphQLBuilderCustomizer} beans run after that. The one bean that the library adds itself is
 * {@code ObserverInstrumentation}, which exists when a module contributes a {@code RequestObserver} bean (the metrics and
 * the tracing modules do), however many observers there are.</p>
 *
 * <p>The bean also applies the {@code protection} settings: the parsed-document cache, the limit on fragment definitions and
 * the depth and complexity limits (an instrumentation each, and a measurement for the {@code GraphQLProtectionListener} beans
 * when there is one), the introspection switch and, only when a field timeout is configured, the field timeout instrumentation.
 * The {@code GraphQLDocumentProviderDecorator} beans run in front of the document cache (or, with the cache off, a lookup that
 * parses every time), the lowest order first, before the customizers run; with no cache and no decorator the builder keeps its own provider.</p>
 *
 * @author Alexey Zhokhov
 */
@Internal
@Factory
public final class GraphQLFactory {

    // the message and the classification of graphql-java's own refusal
    private static final IntrospectionDisabledError INTROSPECTION_DISABLED = new IntrospectionDisabledError(null);

    private static final DataFetcher<Object> REFUSED_INTROSPECTION = environment -> DataFetcherResult.newResult()
            .error(GraphqlErrorBuilder.newError(environment)
                    .message(INTROSPECTION_DISABLED.getMessage())
                    .errorType(INTROSPECTION_DISABLED.getErrorType())
                    .build())
            .build();

    /**
     * Binds the application's type definitions and model metadata into the library schema.
     *
     * @param schemaBinder binds the type definitions and model metadata
     * @return the bound schema
     */
    @Singleton
    @Primary
    @Requires(condition = LibraryBeanSelection.NoCompetingSchema.class)
    public GraphQLSchema graphQLSchema(SchemaBinder schemaBinder) {
        return schemaBinder.bind();
    }

    /**
     * Creates the GraphQL executor with the configured instrumentation and execution protections.
     *
     * @param graphQLSchema the schema to execute
     * @param graphQLBuilderCustomizers the customizers to apply to the builder
     * @param documentProviderDecorators the decorators of the document provider, in bean order
     * @param exceptionHandler the data fetcher exception handler
     * @param instrumentations the application instrumentations to run during GraphQL execution
     * @param configuration the configuration, including execution protections
     * @param timeoutScheduler the scheduler of the field timeout timers, used only when a field timeout is configured
     * @param protectionListeners the listeners of the depth and complexity measurement, in bean order
     * @return the configured GraphQL executor
     */
    @Singleton
    @Primary
    @Requires(condition = LibraryBeanSelection.NoCompetingGraphQL.class)
    public GraphQL graphQL(GraphQLSchema graphQLSchema, List<GraphQLBuilderCustomizer> graphQLBuilderCustomizers,
                           List<GraphQLDocumentProviderDecorator> documentProviderDecorators,
                           LibraryDataFetcherExceptionHandler exceptionHandler, List<Instrumentation> instrumentations,
                           GraphQLToolsConfiguration configuration, TimeoutScheduler timeoutScheduler,
                           List<GraphQLProtectionListener> protectionListeners) {
        GraphQLToolsConfiguration.ProtectionConfiguration protection = configuration.getProtection();
        if (!protection.isIntrospection()) {
            graphQLSchema = withoutIntrospection(graphQLSchema);
        }
        GraphQL.Builder builder = GraphQL.newGraphQL(graphQLSchema)
                .defaultDataFetcherExceptionHandler(exceptionHandler);
        boolean cached = protection.getDocumentCacheSize() > 0;
        boolean decorated = !documentProviderDecorators.isEmpty();
        if (cached || decorated) {
            PreparsedDocumentProvider documents = cached ? new DocumentCache(protection.getDocumentCacheSize(), protection.getDocumentCacheMaxCharacters())
                    : NoOpPreparsedDocumentProvider.INSTANCE;
            builder.preparsedDocumentProvider(decorated ? new DecoratedDocumentProvider(documentProviderDecorators, documents) : documents);
        }
        List<Instrumentation> chain = new ArrayList<>(instrumentations);
        FragmentDefinitionLimit fragmentLimit = protection.getMaxFragments() > 0
                ? new FragmentDefinitionLimit(protection.getMaxFragments()) : null;
        if (fragmentLimit != null) {
            chain.add(fragmentLimit);
        }
        addLimits(chain, protection, protectionListeners);
        FieldTimeoutInstrumentation fieldTimeouts = FieldTimeoutInstrumentation.create(graphQLSchema, configuration.getExecution(), timeoutScheduler);
        if (fieldTimeouts != null) {
            chain.add(fieldTimeouts);
        }
        if (configuration.getExecution().getTimeout() != null || configuration.getExecution().getResponseTimeout() != null) {
            chain.add(new StopFetchingAfterTimeout());
        }
        if (configuration.getGraphqlWs().isSubscriptionsOnly()) {
            chain.add(new SubscriptionsOnly());
        }
        if (chain.size() == 1) {
            builder.instrumentation(chain.get(0));
        } else if (!chain.isEmpty()) {
            builder.instrumentation(new ChainedInstrumentation(chain));
        }
        graphQLBuilderCustomizers.forEach(customizer -> customizer.customize(builder));
        GraphQL graphQL = builder.build();
        PreparsedDocumentProvider provider = graphQL.getPreparsedDocumentProvider();
        int maxTokens = protection.getMaxTokens();
        if (fragmentLimit == null && maxTokens == 0 && provider instanceof GetMutationGuard) {
            return graphQL;
        }
        // the limits are answered around whichever provider the customizers left
        if (maxTokens > 0) {
            provider = new DocumentTokenLimit(maxTokens, provider);
        }
        PreparsedDocumentProvider guarded = new GetMutationGuard(fragmentLimit == null ? provider : fragmentLimit.answering(provider));
        return graphQL.transform(transformed -> transformed.preparsedDocumentProvider(guarded));
    }

    // The visibility hides the fields of the introspection types, so a selection of them fails validation. A selection of only
    // __typename below __schema or __type stays valid, so the two fields are also refused when they are fetched, at any depth:
    // graphql-java has a refusal of its own, which on some of its lines covers only the top level of an operation.
    private static GraphQLSchema withoutIntrospection(GraphQLSchema bound) {
        return bound.transform(schema -> schema.codeRegistry(bound.getCodeRegistry().transform(registry -> registry
                .fieldVisibility(NoIntrospectionGraphqlFieldVisibility.NO_INTROSPECTION_FIELD_VISIBILITY)
                .systemDataFetcher(FieldCoordinates.systemCoordinates("__schema"), REFUSED_INTROSPECTION)
                .systemDataFetcher(FieldCoordinates.systemCoordinates("__type"), REFUSED_INTROSPECTION))));
    }

    private static void addLimits(List<Instrumentation> chain, GraphQLToolsConfiguration.ProtectionConfiguration protection,
                                  List<GraphQLProtectionListener> listeners) {
        // without a listener bean nothing is measured beyond what the limits measure
        ProtectionListeners notify = listeners.isEmpty() ? null : new ProtectionListeners(listeners);
        if (protection.getCountFragments() == FragmentCounting.EXPANDED) {
            if (notify != null || protection.getMaxDepth() > 0 || protection.getMaxComplexity() > 0) {
                chain.add(ExpandedLimits.create(protection, notify));
            }
            return;
        }
        if (notify != null) {
            chain.add(notify.measuring(protection));
        }
        if (protection.getMaxDepth() > 0) {
            chain.add(protection.isMaxDepthObserveOnly() ? ObserveOnlyLimits.depth(protection.getMaxDepth())
                    : EnforcedLimits.depth(protection.getMaxDepth()));
        }
        if (protection.getMaxComplexity() > 0) {
            chain.add(protection.isMaxComplexityObserveOnly() ? ObserveOnlyLimits.complexity(protection.getMaxComplexity())
                    : EnforcedLimits.complexity(protection.getMaxComplexity()));
        }
    }

    /**
     * @param graphQLSchema         the library's schema, so that the schema is bound first
     * @param bindingManifestHolder the manifest recorded while the schema was bound
     * @return what the schema is bound to
     */
    @Singleton
    public BindingManifest bindingManifest(GraphQLSchema graphQLSchema, BindingManifestHolder bindingManifestHolder) {
        return bindingManifestHolder.get();
    }

}
