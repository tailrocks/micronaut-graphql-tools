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
package io.micronaut.graphql.tools.config;

import io.micronaut.context.annotation.ConfigurationProperties;
import io.micronaut.core.annotation.Experimental;
import io.micronaut.core.convert.format.MapFormat;
import io.micronaut.core.naming.conventions.StringConvention;
import io.micronaut.core.util.ArgumentUtils;
import io.micronaut.http.HttpStatus;
import io.micronaut.scheduling.TaskExecutors;
import org.jspecify.annotations.Nullable;

import java.time.Duration;
import java.util.List;
import java.util.Map;

/**
 * Options of Micronaut GraphQL Tools, under {@value #PREFIX}.
 */
@ConfigurationProperties(GraphQLToolsConfiguration.PREFIX)
public class GraphQLToolsConfiguration {

    public static final String PREFIX = "micronaut.graphql.tools";

    /** The key of {@link #isEagerInit()}: {@value}. */
    public static final String EAGER_INIT = PREFIX + ".eager-init";

    /** The key of {@link SchemaConfiguration#getExpectedFiles()}: {@value}. */
    public static final String SCHEMA_EXPECTED_FILES = PREFIX + ".schema.expected-files";

    /** The key of {@link SchemaConfiguration#getMaxTokens()}: {@value}. */
    public static final String SCHEMA_MAX_TOKENS = PREFIX + ".schema.max-tokens";

    /** The key of {@link SchemaConfiguration#getCommentDescriptions()}: {@value}. */
    public static final String SCHEMA_COMMENT_DESCRIPTIONS = PREFIX + ".schema.comment-descriptions";

    /** The key of {@link ManifestConfiguration#isEnabled()}: {@value}. */
    public static final String MANIFEST_ENABLED = PREFIX + ".manifest.enabled";

    /** The key of {@link HttpConfiguration#isEnabled()}: {@value}. */
    public static final String HTTP_ENABLED = PREFIX + ".http.enabled";

    /** The key of {@link HttpConfiguration.GetConfiguration#isEnabled()}: {@value}. */
    public static final String HTTP_GET_ENABLED = PREFIX + ".http.get.enabled";

    /** The key of {@link HttpConfiguration#getExecutionTimeoutStatus()}: {@value}. */
    public static final String HTTP_EXECUTION_TIMEOUT_STATUS = PREFIX + ".http.execution-timeout-status";

    /** The key of {@link HttpConfiguration#getExecutionRejectedStatus()}: {@value}. */
    public static final String HTTP_EXECUTION_REJECTED_STATUS = PREFIX + ".http.execution-rejected-status";

    /** The key of {@link PersistedQueriesConfiguration#getMode()}: {@value}. */
    public static final String PERSISTED_QUERIES_MODE = PREFIX + ".persisted-queries.mode";

    /** The key of {@link PersistedQueriesConfiguration#getStoreSize()}: {@value}. */
    public static final String PERSISTED_QUERIES_STORE_SIZE = PREFIX + ".persisted-queries.store-size";

    /** The key of {@link PersistedQueriesConfiguration#getStoreMaxCharacters()}: {@value}. */
    public static final String PERSISTED_QUERIES_STORE_MAX_CHARACTERS = PREFIX + ".persisted-queries.store-max-characters";

    /** The key of {@link PersistedQueriesConfiguration#getMaxQueryLength()}: {@value}. */
    public static final String PERSISTED_QUERIES_MAX_QUERY_LENGTH = PREFIX + ".persisted-queries.max-query-length";

    /** The key of {@link PersistedQueriesConfiguration#getLocation()}: {@value}. */
    public static final String PERSISTED_QUERIES_LOCATION = PREFIX + ".persisted-queries.location";

    /** The key of {@link ExecutionConfiguration#getExecutor()}: {@value}. */
    public static final String EXECUTION_EXECUTOR = PREFIX + ".execution.executor";

    /** The key of {@link ExecutionConfiguration#getDataLoaderExecutor()}: {@value}. */
    public static final String EXECUTION_DATA_LOADER_EXECUTOR = PREFIX + ".execution.data-loader-executor";

    /**
     * The key of {@link ExecutionConfiguration#getDataLoaderDispatchFallback()}: {@value}.
     *
     * <p>Experimental: the setting may go when the oldest graphql-java that the line supports is 25.</p>
     */
    @Experimental
    public static final String EXECUTION_DATA_LOADER_DISPATCH_FALLBACK = PREFIX + ".execution.data-loader-dispatch-fallback";

    /**
     * The key of {@link ExecutionConfiguration#getDataLoaderDispatchFallbackPeriod()}: {@value}.
     *
     * <p>Experimental: the setting may go when the oldest graphql-java that the line supports is 25.</p>
     */
    @Experimental
    public static final String EXECUTION_DATA_LOADER_DISPATCH_FALLBACK_PERIOD = EXECUTION_DATA_LOADER_DISPATCH_FALLBACK + "-period";

    private Precedence precedence = Precedence.FAIL;
    private List<String> resolverDirectives = List.of();
    private boolean strict = true;
    private boolean resolverAccessorPrefixes;
    private @Nullable String typeClassConvention;
    private Map<String, CheckSeverity> checks = Map.of();
    private AllowConfiguration allow = new AllowConfiguration();
    private boolean eagerInit = true;
    private SchemaConfiguration schema = new SchemaConfiguration();
    private ManifestConfiguration manifest = new ManifestConfiguration();
    private HttpConfiguration http = new HttpConfiguration();
    private ExecutionConfiguration execution = new ExecutionConfiguration();
    private ErrorsConfiguration errors = new ErrorsConfiguration();
    private ProtectionConfiguration protection = new ProtectionConfiguration();
    private PersistedQueriesConfiguration persistedQueries = new PersistedQueriesConfiguration();
    private WsConfiguration graphqlWs = new WsConfiguration();

    /**
     * @return how a field is bound when both a member of its Java type (a property or a {@code @GraphQLField} method)
     * and a type resolver method can bind it
     */
    public Precedence getPrecedence() {
        return precedence;
    }

    /**
     * Sets how a field is bound when both a member of its Java type (a property or a {@code @GraphQLField} method) and
     * a type resolver method can bind it. Independent of {@link #isStrict()}.
     * Default: {@link Precedence#FAIL}.
     *
     * @param precedence the precedence
     */
    public void setPrecedence(Precedence precedence) {
        ArgumentUtils.requireNonNull("precedence", precedence);
        this.precedence = precedence;
    }

    /**
     * @return the names of the schema directives that mark a field as bound by a type resolver
     */
    public List<String> getResolverDirectives() {
        return resolverDirectives;
    }

    /**
     * Sets the names (without {@code @}) of the schema directives that mark a field as bound by a type resolver. A
     * field that carries one of them is bound by its type resolver method, whatever {@link #getPrecedence()} says,
     * and fails the startup when no type resolver method binds it. Every name must be a directive the schema declares.
     * Default: empty.
     *
     * @param resolverDirectives the directive names
     */
    public void setResolverDirectives(List<String> resolverDirectives) {
        ArgumentUtils.requireNonNull("resolverDirectives", resolverDirectives);
        this.resolverDirectives = List.copyOf(resolverDirectives);
    }

    /**
     * @return the shorthand for every check that has no {@code checks} entry
     */
    public boolean isStrict() {
        return strict;
    }

    /**
     * Sets the shorthand for the severity of every check that has no entry in {@link #getChecks()}: {@code true}
     * (the default) is every check at its default severity, {@code fail}; {@code false} is every check {@code warn}.
     * An explicit entry in {@link #getChecks()} wins. Default: {@code true}.
     *
     * @param strict whether the checks fail by default
     */
    public void setStrict(boolean strict) {
        this.strict = strict;
    }

    /**
     * @return whether a resolver method named {@code getX} or {@code isX} also binds the field {@code x}
     */
    public boolean isResolverAccessorPrefixes() {
        return resolverAccessorPrefixes;
    }

    /**
     * Sets whether a resolver method named {@code getX} or {@code isX} (followed by an upper-case letter) also binds
     * the field {@code x}, besides the field named like the method. It applies to the methods of root and type
     * resolvers that do not declare a coordinate with {@code @GraphQLSchemaCoordinate}, and it is decided once at
     * startup. A class where both {@code author} and {@code getAuthor} bind the field {@code author} fails the startup.
     * The compile-time checks read the processor option of the same name. Default: {@code false}.
     *
     * @param resolverAccessorPrefixes whether the prefixes are matched
     */
    public void setResolverAccessorPrefixes(boolean resolverAccessorPrefixes) {
        this.resolverAccessorPrefixes = resolverAccessorPrefixes;
    }

    /**
     * @return the naming convention that derives the class of an object type, or {@code null} for none
     */
    public @Nullable String getTypeClassConvention() {
        return typeClassConvention;
    }

    /**
     * Sets the naming convention that derives the class of an object type that a union or an interface needs and the
     * {@code SchemaMappingDictionary} does not name: the simple name of the class is the convention with {@code {Type}}
     * replaced by the name of the object type, for example {@code {Type}Graph} for {@code BookGraph}. The class must be
     * introspected, and a class that declares a name with {@code @GraphQLType(name)} is matched by that name only. It
     * is decided once at startup. The compile-time checks read the processor option {@code micronaut.graphql.tools.processor.type.class.convention}.
     * Default: none.
     *
     * @param typeClassConvention a pattern with {@code {Type}} exactly once, or {@code null}
     */
    public void setTypeClassConvention(@Nullable String typeClassConvention) {
        this.typeClassConvention = typeClassConvention;
    }

    /**
     * @return the severity of each check by its code, as written: {@code fail}, {@code warn} or {@code ignore}
     */
    public Map<String, CheckSeverity> getChecks() {
        return checks;
    }

    /**
     * Sets the severity of single checks, by their codes: {@code unbound-resolver-method},
     * {@code root-method-several-operations}, {@code unbound-enum-constant}, {@code unmapped-input-property},
     * {@code nullable-primitive}, {@code unreachable-type}, {@code unreachable-value-type},
     * {@code unused-dictionary-entry}, {@code interface-read-through-implementation} and {@code unwired-directive}, and
     * the check of the runtime {@code graphql-java-floor}, which warns at startup (its default) when the graphql-java on the classpath
     * is older than the floor that this line of the library is tested with.
     * {@code fail} fails the startup, {@code warn} logs the finding and goes on, {@code ignore} skips the check. An
     * unknown code or severity fails the startup. The entries win over {@link #isStrict()}. Default: empty.
     *
     * @param checks the severity of each check by its code
     */
    public void setChecks(Map<String, CheckSeverity> checks) {
        ArgumentUtils.requireNonNull("checks", checks);
        this.checks = Map.copyOf(checks);
    }

    /**
     * @return the findings, types and directives the checks accept, under {@value #PREFIX}.allow
     */
    public AllowConfiguration getAllow() {
        return allow;
    }

    /**
     * @param allow the findings, types and directives the checks accept
     */
    public void setAllow(AllowConfiguration allow) {
        ArgumentUtils.requireNonNull("allow", allow);
        this.allow = allow;
    }

    /**
     * @return whether the schema is bound when the application context starts
     */
    public boolean isEagerInit() {
        return eagerInit;
    }

    /**
     * Sets whether the schema is bound when the application context starts, so that a broken binding fails the
     * startup and the first request does no binding work. {@code false} binds it when the first bean that needs the
     * {@link graphql.schema.GraphQLSchema} is created, which is what tests that expect the binding to fail on a
     * lookup need. Default: {@code true}.
     *
     * @param eagerInit whether to bind at startup
     */
    public void setEagerInit(boolean eagerInit) {
        this.eagerInit = eagerInit;
    }

    /**
     * @return the options of the schema files, under {@value #PREFIX}.schema
     */
    public SchemaConfiguration getSchema() {
        return schema;
    }

    /**
     * @param schema the options of the schema files
     */
    public void setSchema(SchemaConfiguration schema) {
        ArgumentUtils.requireNonNull("schema", schema);
        this.schema = schema;
    }

    /**
     * @return the options of the binding manifest, under {@value #PREFIX}.manifest
     */
    public ManifestConfiguration getManifest() {
        return manifest;
    }

    /**
     * @param manifest the options of the binding manifest
     */
    public void setManifest(ManifestConfiguration manifest) {
        ArgumentUtils.requireNonNull("manifest", manifest);
        this.manifest = manifest;
    }

    /**
     * @return the options of the HTTP route, under {@value #PREFIX}.http
     */
    public HttpConfiguration getHttp() {
        return http;
    }

    /**
     * @param http the options of the HTTP route
     */
    public void setHttp(HttpConfiguration http) {
        ArgumentUtils.requireNonNull("http", http);
        this.http = http;
    }

    /**
     * @return the options of the execution of operations, under {@value #PREFIX}.execution
     */
    public ExecutionConfiguration getExecution() {
        return execution;
    }

    /**
     * @param execution the options of the execution of operations
     */
    public void setExecution(ExecutionConfiguration execution) {
        ArgumentUtils.requireNonNull("execution", execution);
        this.execution = execution;
    }

    /**
     * @return the options of error handling, under {@value #PREFIX}.errors
     */
    public ErrorsConfiguration getErrors() {
        return errors;
    }

    /**
     * @param errors the options of error handling
     */
    public void setErrors(ErrorsConfiguration errors) {
        ArgumentUtils.requireNonNull("errors", errors);
        this.errors = errors;
    }

    /**
     * @return the options that protect the server from expensive operations, under {@value #PREFIX}.protection
     */
    public ProtectionConfiguration getProtection() {
        return protection;
    }

    /**
     * @param protection the options that protect the server from expensive operations
     */
    public void setProtection(ProtectionConfiguration protection) {
        ArgumentUtils.requireNonNull("protection", protection);
        this.protection = protection;
    }

    /**
     * @return the options of the persisted queries, under {@value #PREFIX}.persisted-queries
     * @since 2.0.0
     */
    public PersistedQueriesConfiguration getPersistedQueries() {
        return persistedQueries;
    }

    /**
     * @param persistedQueries the options of the persisted queries
     * @since 2.0.0
     */
    public void setPersistedQueries(PersistedQueriesConfiguration persistedQueries) {
        ArgumentUtils.requireNonNull("persistedQueries", persistedQueries);
        this.persistedQueries = persistedQueries;
    }

    /**
     * @return the options of the {@code graphql-transport-ws} handler of the library, under {@value #PREFIX}.graphql-ws
     * @since 2.0.0
     */
    public WsConfiguration getGraphqlWs() {
        return graphqlWs;
    }

    /**
     * @param graphqlWs the options of the {@code graphql-transport-ws} handler of the library
     * @since 2.0.0
     */
    public void setGraphqlWs(WsConfiguration graphqlWs) {
        ArgumentUtils.requireNonNull("graphqlWs", graphqlWs);
        this.graphqlWs = graphqlWs;
    }

    /**
     * Options of the handling of the exceptions that resolvers throw, under
     * {@value GraphQLToolsConfiguration#PREFIX}{@code .errors}.
     */
    @ConfigurationProperties("errors")
    public static class ErrorsConfiguration {

        private boolean details;
        private boolean stackTraces;

        /**
         * @return whether the message of an exception without a mapper is sent to the client
         */
        public boolean isDetails() {
            return details;
        }

        /**
         * Sets whether the client sees the message and the class of an exception that has no
         * {@link io.micronaut.graphql.tools.error.GraphQLExceptionMapper} and is not a {@code GraphQLError}: the error
         * then has the message of the exception and the extension {@code exceptionClass}. Off, the client gets the generic
         * error {@code Internal server error} (code {@code INTERNAL_ERROR}) and the details stay in the log. Turn it
         * on in development and test environments only, for example in {@code application-dev.yml}. Default: {@code false}.
         *
         * @param details whether to send the details
         */
        public void setDetails(boolean details) {
            this.details = details;
        }

        /**
         * @return whether the log entry of an exception without a mapper has the stack trace
         */
        public boolean isStackTraces() {
            return stackTraces;
        }

        /**
         * Sets whether the one log entry of an exception without a mapper (logged at ERROR by
         * {@code io.micronaut.graphql.tools.internal.error.LibraryDataFetcherExceptionHandler}) has the stack trace.
         * Off, it has the path of the field and the exception as one line. Default: {@code false}.
         *
         * @param stackTraces whether to log the stack trace
         */
        public void setStackTraces(boolean stackTraces) {
            this.stackTraces = stackTraces;
        }

    }

    /**
     * Options that protect the server from expensive operations, under
     * {@value GraphQLToolsConfiguration#PREFIX}{@code .protection}. They apply to the {@code GraphQL} bean of the library;
     * an application that builds its own {@code GraphQL} sets its own limits.
     */
    @ConfigurationProperties("protection")
    public static class ProtectionConfiguration {

        /** The default of {@link #getDocumentCacheSize()}. */
        public static final int DEFAULT_DOCUMENT_CACHE_SIZE = 1000;

        /** The default of {@link #getMaxFragments()}. */
        public static final int DEFAULT_MAX_FRAGMENTS = 200;

        /** The default of {@link #getMaxTokens()}. */
        public static final int DEFAULT_MAX_TOKENS = 5000;

        private int documentCacheSize = DEFAULT_DOCUMENT_CACHE_SIZE;
        private int documentCacheMaxCharacters;
        private int maxFragments = DEFAULT_MAX_FRAGMENTS;
        private int maxTokens = DEFAULT_MAX_TOKENS;
        private int maxDepth;
        private int maxComplexity;
        private boolean maxDepthObserveOnly;
        private boolean maxComplexityObserveOnly;
        private boolean introspection = true;
        private FragmentCounting countFragments = FragmentCounting.EXPANDED;

        /**
         * @return the number of parsed and validated documents that are kept, {@code 0} for none
         */
        public int getDocumentCacheSize() {
            return documentCacheSize;
        }

        /**
         * Sets how many parsed and validated documents the library keeps, keyed by the text of the query. A query text
         * that is in the cache is neither parsed nor validated again; the least recently used document goes when the cache is
         * full, so the memory is bounded by this many documents. Variables and the operation name are not part of the key.
         * {@code 0} turns the cache off. Default: {@code 1000}.
         *
         * @param documentCacheSize the maximum number of documents
         */
        public void setDocumentCacheSize(int documentCacheSize) {
            if (documentCacheSize < 0) {
                throw new IllegalArgumentException(PREFIX + ".protection.document-cache-size must not be negative: " + documentCacheSize);
            }
            this.documentCacheSize = documentCacheSize;
        }

        /**
         * @return the most characters of query text that the document cache keeps, {@code 0} for no limit
         */
        public int getDocumentCacheMaxCharacters() {
            return documentCacheMaxCharacters;
        }

        /**
         * Bounds the cache of {@link #getDocumentCacheSize() document-cache-size} by the characters of the query texts too,
         * which follows the memory that it holds more closely than a number of documents does. A text that is longer than
         * the bound is not kept. With a bound, each document counts for at least the bound divided by the size, rounded up.
         * {@code 0} is no bound. Default: {@code 0}.
         *
         * @param documentCacheMaxCharacters the most characters
         */
        public void setDocumentCacheMaxCharacters(int documentCacheMaxCharacters) {
            if (documentCacheMaxCharacters < 0) {
                throw new IllegalArgumentException(PREFIX + ".protection.document-cache-max-characters must not be negative: " + documentCacheMaxCharacters);
            }
            this.documentCacheMaxCharacters = documentCacheMaxCharacters;
        }

        /**
         * @return the most fragment definitions that a document may have, {@code 0} for no limit
         */
        public int getMaxFragments() {
            return maxFragments;
        }

        /**
         * Sets the most fragment definitions that a document may have. A document with more, used by an operation or not, is
         * answered with a GraphQL error and none of its operations is run. {@code 0} means no limit. Default: {@code 200}.
         *
         * @param maxFragments the maximum number of fragment definitions
         */
        public void setMaxFragments(int maxFragments) {
            if (maxFragments < 0) {
                throw new IllegalArgumentException(PREFIX + ".protection.max-fragments must not be negative: " + maxFragments);
            }
            this.maxFragments = maxFragments;
        }

        /**
         * @return the most tokens that a document may have, {@code 0} for no limit of this library
         */
        public int getMaxTokens() {
            return maxTokens;
        }

        /**
         * Sets the most tokens that a document may have: a limit on the size of a document. A document with more is answered
         * with a GraphQL error and none of its operations is run. The limit of graphql-java (15,000 tokens unless the
         * application changed it) still holds, so a larger value changes nothing. Parser options that the application puts
         * into the {@code GraphQLContext} of a request are used instead of this limit. It does not apply to the schema files
         * (see {@code schema.max-tokens}). {@code 0} means no limit of this library. Default: {@code 5000}.
         *
         * @param maxTokens the maximum number of tokens
         */
        public void setMaxTokens(int maxTokens) {
            if (maxTokens < 0) {
                throw new IllegalArgumentException(PREFIX + ".protection.max-tokens must not be negative: " + maxTokens);
            }
            this.maxTokens = maxTokens;
        }

        /**
         * @return the deepest selection nesting that an operation may have, {@code 0} for no limit
         */
        public int getMaxDepth() {
            return maxDepth;
        }

        /**
         * Sets the deepest selection nesting that an operation may have. An operation over the limit is rejected before
         * any resolver runs, with a GraphQL error. Introspection queries nest deeply, so a low limit rejects them too.
         * {@code 0} means no limit. Default: {@code 0}.
         *
         * @param maxDepth the maximum depth
         */
        public void setMaxDepth(int maxDepth) {
            if (maxDepth < 0) {
                throw new IllegalArgumentException(PREFIX + ".protection.max-depth must not be negative: " + maxDepth);
            }
            this.maxDepth = maxDepth;
        }

        /**
         * @return the highest complexity that an operation may have, {@code 0} for no limit
         */
        public int getMaxComplexity() {
            return maxComplexity;
        }

        /**
         * Sets the highest complexity that an operation may have, where every field that the operation selects counts
         * {@code 1}. An operation over the limit is rejected before any resolver runs, with a GraphQL error. {@code 0} means
         * no limit. Default: {@code 0}.
         *
         * @param maxComplexity the maximum complexity
         */
        public void setMaxComplexity(int maxComplexity) {
            if (maxComplexity < 0) {
                throw new IllegalArgumentException(PREFIX + ".protection.max-complexity must not be negative: " + maxComplexity);
            }
            this.maxComplexity = maxComplexity;
        }

        /**
         * @return whether {@link #getMaxDepth()} only observes
         */
        public boolean isMaxDepthObserveOnly() {
            return maxDepthObserveOnly;
        }

        /**
         * Sets whether the depth limit only observes: an operation over {@link #getMaxDepth()} runs as if there were no limit,
         * and the library logs one line with the operation name, the measured depth and the limit, never the document. Use it
         * to choose a limit from real traffic. Has no effect while the limit is {@code 0}. Default: {@code false}.
         *
         * @param maxDepthObserveOnly {@code true} to log instead of reject
         */
        public void setMaxDepthObserveOnly(boolean maxDepthObserveOnly) {
            this.maxDepthObserveOnly = maxDepthObserveOnly;
        }

        /**
         * @return whether {@link #getMaxComplexity()} only observes
         */
        public boolean isMaxComplexityObserveOnly() {
            return maxComplexityObserveOnly;
        }

        /**
         * Sets whether the complexity limit only observes: an operation over {@link #getMaxComplexity()} runs as if there were
         * no limit, and the library logs one line with the operation name, the measured complexity and the limit, never the
         * document. Has no effect while the limit is {@code 0}. Default: {@code false}.
         *
         * @param maxComplexityObserveOnly {@code true} to log instead of reject
         */
        public void setMaxComplexityObserveOnly(boolean maxComplexityObserveOnly) {
            this.maxComplexityObserveOnly = maxComplexityObserveOnly;
        }

        /**
         * @return how the depth and complexity limits count a fragment that is spread more than once
         * @since 1.0.0
         */
        public FragmentCounting getCountFragments() {
            return countFragments;
        }

        /**
         * Sets how {@link #getMaxDepth()} and {@link #getMaxComplexity()} count a named fragment that an operation spreads more
         * than once. {@code expanded} counts every spread where it stands. {@code deduplicated} counts its definition once, at
         * the first spread, as graphql-java does and as this library did before 2.0.0. The numbers of the protection listeners follow the same setting. Default: {@code expanded}.
         *
         * @param countFragments the counting
         * @since 1.0.0
         */
        public void setCountFragments(FragmentCounting countFragments) {
            ArgumentUtils.requireNonNull("countFragments", countFragments);
            this.countFragments = countFragments;
        }

        /**
         * @return whether {@code __schema} and {@code __type} can be queried
         */
        public boolean isIntrospection() {
            return introspection;
        }

        /**
         * Sets whether clients can query {@code __schema} and {@code __type}. Off, such a query is rejected by validation
         * with a GraphQL error, and the schema is not listed to the client; {@code __typename} keeps working. Turning it
         * off replaces any field visibility that the application set on the schema. Default: {@code true}.
         *
         * @param introspection whether introspection is available
         */
        public void setIntrospection(boolean introspection) {
            this.introspection = introspection;
        }

    }

    /**
     * Options of the persisted queries, under {@value GraphQLToolsConfiguration#PREFIX}{@code .persisted-queries}.
     *
     * @since 2.0.0
     */
    @ConfigurationProperties("persisted-queries")
    public static class PersistedQueriesConfiguration {

        /** The default of {@link #getStoreSize()}. */
        public static final int DEFAULT_STORE_SIZE = 1000;

        /** The default of {@link #getStoreMaxCharacters()}: 4 Mi characters. */
        public static final int DEFAULT_STORE_MAX_CHARACTERS = 4_194_304;

        /** The default of {@link #getMaxQueryLength()}. */
        public static final int DEFAULT_MAX_QUERY_LENGTH = 65_536;

        private PersistedQueryMode mode = PersistedQueryMode.OFF;
        private int storeSize = DEFAULT_STORE_SIZE;
        private int storeMaxCharacters = DEFAULT_STORE_MAX_CHARACTERS;
        private int maxQueryLength = DEFAULT_MAX_QUERY_LENGTH;
        private @Nullable String location;

        /**
         * @return what the library does with a request that carries {@code extensions.persistedQuery}
         */
        public PersistedQueryMode getMode() {
            return mode;
        }

        /**
         * Sets what the library does with a persisted-query request. {@code off} reads no extension and adds nothing to the
         * request path. {@code apq} serves the automatic persisted queries of Apollo clients: a hash without text is answered
         * from the store or with {@code PERSISTED_QUERY_NOT_FOUND}, and a hash with its text is verified and stored.
         * {@code allow-list} runs only the queries that the store holds and never writes to it. Default: {@code off}.
         *
         * @param mode the mode
         */
        public void setMode(PersistedQueryMode mode) {
            ArgumentUtils.requireNonNull("mode", mode);
            this.mode = mode;
        }

        /**
         * @return the most queries that the default store learns, at least {@code 1}
         */
        public int getStoreSize() {
            return storeSize;
        }

        /**
         * Sets how many queries the default store keeps that it learned from requests ({@code apq} mode); the least recently
         * used one goes when it is full. The memory is bounded by this and by {@link #getStoreMaxCharacters()}, whichever is reached first,
         * so a client that registers many queries evicts the ones that were learned before. The entries of {@link #getLocation()} are
         * not counted and are never dropped: keep the queries that must stay in that file. An application store has its own limits.
         * Default: {@code 1000}.
         *
         * @param storeSize the maximum number of queries, at least {@code 1}
         */
        public void setStoreSize(int storeSize) {
            if (storeSize < 1) {
                throw new IllegalArgumentException(PERSISTED_QUERIES_STORE_SIZE + " must be at least 1: " + storeSize);
            }
            this.storeSize = storeSize;
        }

        /**
         * @return the most characters of query text that the default store learns, in all
         */
        public int getStoreMaxCharacters() {
            return storeMaxCharacters;
        }

        /**
         * Sets the most characters of query text that the default store keeps of the queries that clients registered, added up over
         * all of them, in {@code apq} mode. The least recently used queries go when a new one does not fit, so the heap that the store
         * takes is bounded however long the texts are. It must not be less than {@link #getMaxQueryLength()}, which the startup checks.
         * Default: {@code 4194304} (4 Mi characters, about 4 to 8 MB).
         *
         * @param storeMaxCharacters the budget, at least {@code 1}
         */
        public void setStoreMaxCharacters(int storeMaxCharacters) {
            if (storeMaxCharacters < 1) {
                throw new IllegalArgumentException(PERSISTED_QUERIES_STORE_MAX_CHARACTERS + " must be at least 1: " + storeMaxCharacters);
            }
            this.storeMaxCharacters = storeMaxCharacters;
        }

        /**
         * @return the longest query text that {@code apq} mode stores, in characters
         */
        public int getMaxQueryLength() {
            return maxQueryLength;
        }

        /**
         * Sets the longest query text, in characters, that {@code apq} mode stores. A client may send any text whose hash it
         * computed, so without a bound a few requests could fill the store with very long texts. A longer text still runs, but
         * the client has to send it every time. Default: {@code 65536}.
         *
         * @param maxQueryLength the length, at least {@code 1}
         */
        public void setMaxQueryLength(int maxQueryLength) {
            if (maxQueryLength < 1) {
                throw new IllegalArgumentException(PERSISTED_QUERIES_MAX_QUERY_LENGTH + " must be at least 1: " + maxQueryLength);
            }
            this.maxQueryLength = maxQueryLength;
        }

        /**
         * @return where the default store loads its queries from, or {@code null} for none
         */
        public @Nullable String getLocation() {
            return location;
        }

        /**
         * Sets the location of a JSON file that the default store reads at startup: one object of the SHA-256 hash (64 hexadecimal
         * digits) to the text of the query, for example {@code classpath:graphql/persisted-queries.json} or
         * {@code file:/etc/app/persisted-queries.json}. These entries are in the store for good, in {@code apq} mode as well as in
         * {@code allow-list} mode. A missing file, a malformed entry or an application {@link io.micronaut.graphql.tools.persisted.PersistedQueryStore}
         * bean (which holds its own queries) fails the startup. In a native image the file is a resource that the image must
         * include. Default: none.
         *
         * @param location the location of the file, or {@code null}
         */
        public void setLocation(@Nullable String location) {
            this.location = location == null || location.isBlank() ? null : location.trim();
        }

    }

    /**
     * Options of the schema files, under {@value GraphQLToolsConfiguration#PREFIX}{@code .schema}.
     */
    @ConfigurationProperties("schema")
    public static class SchemaConfiguration {

        /** The default of {@link #getLocations()}: every {@code .graphqls} file under {@code graphql} on the classpath. */
        public static final String DEFAULT_SCHEMA_LOCATION = "classpath:graphql/**/*.graphqls";

        private List<String> locations = List.of(DEFAULT_SCHEMA_LOCATION);
        private List<String> expectedFiles = List.of();
        private @Nullable Integer maxTokens;
        private CommentDescriptions commentDescriptions = CommentDescriptions.RAW;

        /**
         * @return where the schema files are read from when the application provides no {@code TypeDefinitionRegistry} bean
         */
        public List<String> getLocations() {
            return locations;
        }

        /**
         * Sets where the schema files are read from when the application provides no {@code TypeDefinitionRegistry} bean:
         * {@code classpath:} (the first classpath entry that holds the directory), {@code classpath*:} (every entry,
         * including dependency jars) or {@code file:}, followed by an Ant-style path with {@code *}, {@code **} and
         * {@code ?}. A file that holds only executable definitions (client operations) is skipped; a schema without a
         * {@code schema} block uses the types {@code Query}, {@code Mutation} and {@code Subscription} as its roots.
         * Default: {@code classpath:graphql/**}{@code /*.graphqls}.
         *
         * @param locations the locations
         */
        public void setLocations(List<String> locations) {
            ArgumentUtils.requireNonNull("locations", locations);
            this.locations = List.copyOf(locations);
        }

        /**
         * @return the classpath-relative names of the schema files that the locations must find, empty when none is required
         */
        public List<String> getExpectedFiles() {
            return expectedFiles;
        }

        /**
         * Sets the classpath-relative names of the schema files that {@code locations} must find, for example
         * {@code graphql/schema.graphqls}. When the list is not empty, the discovery compares it with the files it found and
         * fails the startup with one {@link io.micronaut.graphql.tools.exceptions.SchemaBindingException} of code
         * {@code schema-not-found} that names every expected file that is missing and every file found that is not expected.
         * A name uses forward slashes and no scheme or wildcard; a leading slash is ignored, and a file that two classpath
         * entries both hold counts once. A blank name, a scheme or a wildcard fails the startup. Nothing is compared when the
         * application provides a {@code TypeDefinitionRegistry} bean, because no file is read then. Default: empty, which
         * checks nothing.
         *
         * @param expectedFiles the names of the expected schema files
         */
        public void setExpectedFiles(List<String> expectedFiles) {
            ArgumentUtils.requireNonNull("expectedFiles", expectedFiles);
            this.expectedFiles = List.copyOf(expectedFiles);
        }

        /**
         * @return the most tokens that one schema file may have, or {@code null} for the default limit of the SDL parser of
         * graphql-java
         */
        public @Nullable Integer getMaxTokens() {
            return maxTokens;
        }

        /**
         * Sets the most tokens that one schema file read from {@code locations} may have. A file over the limit fails the
         * startup with a parse error that names this key. Set it to bound the size of a schema that comes from outside; graphql-java's default SDL limit is the largest {@code int}, so without it no file is refused. A value that is not
         * positive fails the startup. Unset, the limit is the default of the SDL parser of graphql-java. The compile-time
         * checks read the processor option {@code micronaut.graphql.tools.processor.schema.max.tokens}, and the code
         * generator the option {@code schemaMaxTokens}; set them to the same value.
         *
         * @param maxTokens the most tokens of one schema file, or {@code null} for the default
         */
        public void setMaxTokens(@Nullable Integer maxTokens) {
            if (maxTokens != null && maxTokens < 1) {
                throw new IllegalArgumentException(SCHEMA_MAX_TOKENS + " must be positive: " + maxTokens);
            }
            this.maxTokens = maxTokens;
        }

        /**
         * @return what the schema does with the {@code #} comment lines before a definition that has no {@code """}
         * description
         */
        public CommentDescriptions getCommentDescriptions() {
            return commentDescriptions;
        }

        /**
         * Sets what the schema does with the {@code #} comment lines before a definition that has no {@code """}
         * description: {@code raw} serves them as graphql-java reads them, {@code trimmed} as graphql-java-tools reads
         * them (see {@link CommentDescriptions#TRIMMED}), {@code none} serves no description from a comment. A {@code """}
         * description is never changed. It is decided once at startup and costs nothing per request. The code generator
         * option {@code commentsAsDescriptions} decides whether generated docs carry the comments. Default:
         * {@link CommentDescriptions#RAW}.
         *
         * @param commentDescriptions the policy
         */
        public void setCommentDescriptions(CommentDescriptions commentDescriptions) {
            ArgumentUtils.requireNonNull("commentDescriptions", commentDescriptions);
            this.commentDescriptions = commentDescriptions;
        }

    }

    /**
     * Options of the execution of operations, under {@value GraphQLToolsConfiguration#PREFIX}{@code .execution}.
     */
    @ConfigurationProperties("execution")
    public static class ExecutionConfiguration {

        /** The default of {@link #getExecutor()}: Micronaut's {@code blocking} executor. */
        public static final String DEFAULT_EXECUTOR = TaskExecutors.BLOCKING;

        /** The value of {@link #getExecutor()} that runs the operation on the thread that receives it. */
        public static final String NO_EXECUTOR = "none";

        private String executor = DEFAULT_EXECUTOR;
        private boolean dataLoaderStatistics;
        private boolean dataLoaderTiming;
        private @Nullable String dataLoaderExecutor;
        private @Nullable Duration dataLoaderDispatchFallback;
        private @Nullable Duration dataLoaderDispatchFallbackPeriod;
        private @Nullable Duration timeout;
        private @Nullable Duration fieldTimeout;
        private Map<String, Duration> fieldTimeouts = Map.of();
        private boolean lenientVariables;
        private boolean dataLoaderDispatchFallbackAfterResolvers;
        @Nullable
        private Duration responseTimeout;

        /**
         * @return whether a variable of another JSON type is read as its {@code Int}, {@code Float}, {@code Boolean} or
         * {@code String}
         */
        public boolean isLenientVariables() {
            return lenientVariables;
        }

        /**
         * Sets whether the values of variables are read loosely, as older servers did: a text is read as an {@code Int} (a
         * whole number), a {@code Float} or a {@code Boolean}, a number as a {@code Boolean} (false for 0), and any value as
         * a {@code String}, also in lists and input objects. Literals in a query and the schema are not affected, and a value
         * that cannot be read stays an error. A request in which a value is read this way is parsed and validated again.
         * Default: {@code false}.
         *
         * @param lenientVariables whether to read them loosely
         */
        public void setLenientVariables(boolean lenientVariables) {
            this.lenientVariables = lenientVariables;
        }

        /**
         * @return how long the answer may take once the root resolvers have returned, or {@code null} for no limit
         */
        @Nullable
        public Duration getResponseTimeout() {
            return responseTimeout;
        }

        /**
         * Sets how long the client waits for the answer once the root resolvers have returned, that is for the asynchronous
         * fields and the data loaders. After it the client gets the same {@code EXECUTION_TIMEOUT} answer as with
         * {@link #setTimeout execution.timeout}. A query then fetches no further field; a mutation goes on, so that all it
         * has to write is written. The time that a root resolver takes on the thread of the operation is not counted, so a
         * slow synchronous mutation is not cut. Default: none.
         *
         * @param responseTimeout the time, positive, or {@code null} for no limit
         */
        public void setResponseTimeout(@Nullable Duration responseTimeout) {
            if (responseTimeout != null && (responseTimeout.isZero() || responseTimeout.isNegative())) {
                throw new IllegalArgumentException(PREFIX + ".execution.response-timeout must be positive: " + responseTimeout);
            }
            this.responseTimeout = responseTimeout;
        }

        /**
         * @return how long an operation may take until its result is ready, or {@code null} for no limit
         */
        public @Nullable Duration getTimeout() {
            return timeout;
        }

        /**
         * Sets how long an operation may take, from the moment it arrives until graphql-java has its result. When the time
         * is up, the execution is marked cancelled, so that a later async field completes with an
         * {@link graphql.execution.AbortExecutionException}, and the client gets an error with the code
         * {@code EXECUTION_TIMEOUT} when the timeout is delivered: at once on a free operation executor, later when a saturated
         * one queues it (see the protection guide). Synchronous code that is running is not interrupted. A subscription is
         * covered until its stream is established, not for the events. The timer is scheduled only when this is set.
         * A duration such as {@code 5s}. Default: none.
         *
         * @param timeout the duration, which must be positive, or {@code null} for no limit
         */
        public void setTimeout(@Nullable Duration timeout) {
            if (timeout != null && (timeout.isNegative() || timeout.isZero())) {
                throw new IllegalArgumentException(PREFIX + ".execution.timeout must be positive: " + timeout);
            }
            this.timeout = timeout;
        }

        /**
         * @return how long a field may wait for its result, for every field that has no entry in
         *         {@link #getFieldTimeouts()}, or {@code null} for no default
         */
        public @Nullable Duration getFieldTimeout() {
            return fieldTimeout;
        }

        /**
         * Sets how long a field may wait for its result, for every field of a query or a mutation (root fields included;
         * not the fields of a subscription). When the time is up, the field is {@code null}, the response carries one
         * error with the code {@code FIELD_TIMEOUT} at the path of the field, and the rest of the operation goes on; a
         * non-null field sends its null to the nearest nullable parent, as any field error does. The timer bounds the
         * <em>wait</em>, not the work: it covers a field whose result is still pending (an asynchronous resolver, an
         * {@code @ExecuteOn} body, a batch loader), and a resolver that returns its value at once, or a plain property, is
         * not bounded and gets no timer. The resolver is not interrupted, it keeps running after the response, and its late
         * result is dropped: a mutation may still commit its write, so a retry can apply it twice. The failure is queued on
         * the operation's executor first, so a saturated executor can delay the answer (see the protection guide).
         * {@link #getTimeout() execution.timeout} remains the bound of the whole operation. Setting neither this nor
         * {@link #getFieldTimeouts()} installs nothing and starts no timer. A duration such as {@code 2s}. Default: none.
         *
         * @param fieldTimeout the duration, which must be positive, or {@code null} for no default
         */
        public void setFieldTimeout(@Nullable Duration fieldTimeout) {
            if (fieldTimeout != null && (fieldTimeout.isNegative() || fieldTimeout.isZero())) {
                throw new IllegalArgumentException(PREFIX + ".execution.field-timeout must be positive: " + fieldTimeout);
            }
            this.fieldTimeout = fieldTimeout;
        }

        /**
         * @return the timeout of single fields, by schema coordinate
         */
        public Map<String, Duration> getFieldTimeouts() {
            return fieldTimeouts;
        }

        /**
         * Sets the timeout of single fields, keyed by schema coordinate {@code Type.field}, for example the YAML entry
         * {@code field-timeouts: { Query.books: 2s }} or the property {@code field-timeouts[Query.books]=2s}. An exact coordinate
         * is matched exactly first. A key that is not an exact coordinate, such as the hyphenated, lowercased form that a
         * properties source delivers (Micronaut turns each capital letter and underscore into a hyphen), is matched to the schema
         * ignoring case, hyphens and underscores, and must match exactly one field; otherwise the startup fails. A key that two
         * fields match (for example {@code getURL} and {@code getUrl}) fails the startup and names both: write the exact
         * coordinate in a YAML file to tell them apart. A key cannot come from an environment variable, which cannot carry a dot
         * or the case. An entry wins
         * over {@link #getFieldTimeout()}, shorter or longer. The semantics are those of {@link #setFieldTimeout}: the
         * timer bounds the wait of a pending result, not the work. A coordinate that names no object or interface type
         * field of the schema, a root field of a subscription, or a duration that is not positive fails the startup.
         * Default: empty.
         *
         * @param fieldTimeouts the timeout of each field by its coordinate
         */
        public void setFieldTimeouts(@MapFormat(transformation = MapFormat.MapTransformation.FLAT, keyFormat = StringConvention.RAW) Map<String, Duration> fieldTimeouts) {
            ArgumentUtils.requireNonNull("fieldTimeouts", fieldTimeouts);
            fieldTimeouts.forEach((coordinate, duration) -> {
                if (duration == null || duration.isNegative() || duration.isZero()) {
                    throw new IllegalArgumentException(PREFIX + ".execution.field-timeouts[" + coordinate + "] must be positive: " + duration);
                }
            });
            this.fieldTimeouts = Map.copyOf(fieldTimeouts);
        }

        /**
         * @return whether the batches of each batch loader bean are counted
         */
        public boolean isDataLoaderStatistics() {
            return dataLoaderStatistics;
        }

        /**
         * Sets whether the library counts the batches that each batch loader bean dispatches in an execution and the keys
         * they load, which {@link io.micronaut.graphql.tools.execution.DataLoaderBatchStatistics} reports from the GraphQL
         * context and the Micrometer module turns into metrics. Counting adds two atomic increments to each batch, so the
         * default is off. Default: {@code false}.
         *
         * @param dataLoaderStatistics whether to collect statistics
         */
        public void setDataLoaderStatistics(boolean dataLoaderStatistics) {
            this.dataLoaderStatistics = dataLoaderStatistics;
        }

        /**
         * @return whether each batch of a batch loader bean is timed and traced
         */
        public boolean isDataLoaderTiming() {
            return dataLoaderTiming;
        }

        /**
         * Sets whether the library observes each batch that a batch loader bean runs: the Micrometer module records its
         * duration and the OpenTelemetry module gives it a span. Each observer is asked for one handle per loader at startup;
         * with the default no handle exists and a batch runs as it does without the feature. Default: {@code false}.
         *
         * @param dataLoaderTiming whether to observe the batches
         */
        public void setDataLoaderTiming(boolean dataLoaderTiming) {
            this.dataLoaderTiming = dataLoaderTiming;
        }

        /**
         * @return the executor that runs the batch function of a batch loader bean without {@code @ExecuteOn}, or {@code null}
         *         when such a loader runs inline
         */
        public @Nullable String getDataLoaderExecutor() {
            return dataLoaderExecutor;
        }

        /**
         * Sets the executor that runs the batch function of every batch loader bean that has no {@code @ExecuteOn} of its
         * own: an executor name that {@code @ExecuteOn} accepts ({@code io}, {@code virtual}, or an executor
         * configured under {@code micronaut.executors}), or {@code none} for no executor. The name is resolved once at startup; a
         * name that matches no executor bean, and {@code scheduled}, fail the startup with {@code unknown-executor}. A loader
         * with {@code @ExecuteOn} uses its own executor. Unset, or {@code none}, a loader without the annotation runs its
         * batch function inline, on the thread that dispatches the batch. Default: unset.
         *
         * @param dataLoaderExecutor the executor name, or {@code null} for none
         */
        public void setDataLoaderExecutor(@Nullable String dataLoaderExecutor) {
            this.dataLoaderExecutor = dataLoaderExecutor;
        }

        /**
         * Experimental: the setting may go when the oldest graphql-java that the line supports is 25.
         *
         * @return the delay before the first fallback dispatch of the loaders of an execution, or {@code null} when the
         *         fallback is off
         */
        @Experimental
        public @Nullable Duration getDataLoaderDispatchFallback() {
            return dataLoaderDispatchFallback;
        }

        /**
         * Turns on the dispatch fallback and sets the delay before its first dispatch. It is a stopgap for graphql-java
         * before 25, which dispatches the loaders of a level once and never dispatches a load that is queued afterwards,
         * for example from the continuation of an asynchronous resolver: that load waits until the operation timeout. When
         * this is set and an execution has loaders (a batch loader bean, or a loader that a contributor registered), the
         * library dispatches the registry of the execution after this delay and then every
         * {@link #getDataLoaderDispatchFallbackPeriod() period} until the result of the execution is complete, failed, timed
         * out or cancelled. Each dispatch runs on the executor of the operations, with the propagated context of the request
         * (on a virtual thread of its own when the executor is {@code none}), and only when some loader has a queued key. The
         * timer is the one of {@code execution.timeout}. It stops when the result is returned, so a subscription is covered
         * until its publisher is returned, not for the loads inside its events.
         * A dispatch also sends the loads that graphql-java would batch with later ones, so a delay shorter than the usual
         * resolver latency makes smaller batches. The graphql-java 25 strategies make this unnecessary and are the better
         * choice where they exist. A duration such as {@code 50ms}. Unset (the default) schedules nothing.
         *
         * <p>Experimental: the setting may go when the oldest graphql-java that the line supports is 25.</p>
         *
         * @param dataLoaderDispatchFallback the delay, which must be positive, or {@code null} for no fallback
         */
        @Experimental
        public void setDataLoaderDispatchFallback(@Nullable Duration dataLoaderDispatchFallback) {
            this.dataLoaderDispatchFallback = positive(EXECUTION_DATA_LOADER_DISPATCH_FALLBACK, dataLoaderDispatchFallback);
        }

        /**
         * Experimental: the setting may go when the oldest graphql-java that the line supports is 25.
         *
         * @return whether the fallback starts when the root resolvers have returned
         */
        @Experimental
        public boolean isDataLoaderDispatchFallbackAfterResolvers() {
            return dataLoaderDispatchFallbackAfterResolvers;
        }

        /**
         * Starts the delay of {@link #getDataLoaderDispatchFallback() data-loader-dispatch-fallback} when the root resolvers
         * have returned, and not at all for an operation that is complete by then, so that no dispatch runs beside a root
         * resolver that works on the thread of the operation. A root resolver that blocks on a load is then not helped.
         * Default: {@code false}.
         *
         * <p>Experimental: the setting may go when the oldest graphql-java that the line supports is 25.</p>
         *
         * @param dataLoaderDispatchFallbackAfterResolvers whether to start then
         */
        @Experimental
        public void setDataLoaderDispatchFallbackAfterResolvers(boolean dataLoaderDispatchFallbackAfterResolvers) {
            this.dataLoaderDispatchFallbackAfterResolvers = dataLoaderDispatchFallbackAfterResolvers;
        }

        /**
         * Experimental: the setting may go when the oldest graphql-java that the line supports is 25.
         *
         * @return the interval between two fallback dispatches, or {@code null} for the delay of the first one
         */
        @Experimental
        public @Nullable Duration getDataLoaderDispatchFallbackPeriod() {
            return dataLoaderDispatchFallbackPeriod;
        }

        /**
         * Sets the interval between two fallback dispatches. It applies only when
         * {@link #getDataLoaderDispatchFallback() data-loader-dispatch-fallback} is set. Default: the delay of that key.
         *
         * <p>Experimental: the setting may go when the oldest graphql-java that the line supports is 25.</p>
         *
         * @param dataLoaderDispatchFallbackPeriod the interval, which must be positive, or {@code null} for the delay
         */
        @Experimental
        public void setDataLoaderDispatchFallbackPeriod(@Nullable Duration dataLoaderDispatchFallbackPeriod) {
            this.dataLoaderDispatchFallbackPeriod = positive(EXECUTION_DATA_LOADER_DISPATCH_FALLBACK_PERIOD, dataLoaderDispatchFallbackPeriod);
        }

        private static @Nullable Duration positive(String key, @Nullable Duration duration) {
            if (duration != null && (duration.isNegative() || duration.isZero())) {
                throw new IllegalArgumentException(key + " must be positive: " + duration);
            }
            return duration;
        }

        /**
         * @return the executor that runs every operation: an executor bean name or {@code none}
         */
        public String getExecutor() {
            return executor;
        }

        /**
         * Sets the executor that runs every operation. The operation hops to it once, after the
         * {@code GraphQLExecutionInputCustomizer} has answered and before graphql-java parses the query, so parsing,
         * validation and every synchronous resolver run on it. The customizer does not: it runs on the subscribing
         * thread, which is the HTTP event loop for an HTTP request, so it must not block. {@code blocking} (Micronaut's blocking executor, which runs on virtual threads) is the
         * default; {@code none} runs the operation on the thread that receives it,
         * which is the Netty event loop over HTTP and WebSocket; {@code io}, {@code virtual} or the
         * name of an executor configured under {@code micronaut.executors} choose that executor. {@code scheduled} is
         * rejected. An unknown name fails the startup with {@code unknown-executor}. Default: {@code blocking}.
         *
         * @param executor the executor bean name, or {@code none}
         */
        public void setExecutor(String executor) {
            ArgumentUtils.requireNonNull("executor", executor);
            this.executor = executor.strip();
        }

    }

    /**
     * Options of the library's {@code graphql-transport-ws} handler that the transport of {@code micronaut-graphql} does
     * not have, under {@value GraphQLToolsConfiguration#PREFIX}{@code .graphql-ws}. The switch, the path and the
     * initialisation timeout stay under {@code graphql.graphql-ws}. The bound of the pending events of a subscription
     * ({@link #getMaxPendingEvents()}) also covers the subscriptions that the deprecated Apollo endpoint serves.
     *
     * @since 2.0.0
     */
    @ConfigurationProperties("graphql-ws")
    public static class WsConfiguration {

        /** The default of {@link #getPongTimeout()}: {@code 10s}. */
        public static final Duration DEFAULT_PONG_TIMEOUT = Duration.ofSeconds(10);

        /** The default of {@link #getMaxOperations()}: {@code 100}. */
        public static final int DEFAULT_MAX_OPERATIONS = 100;

        /** The default of {@link #getMaxUnsentCharacters()}: {@code 4194304}. */
        public static final int DEFAULT_MAX_UNSENT_CHARACTERS = 4 * 1024 * 1024;

        /** The default of {@link #getUnsentTimeout()}: {@code 30s}. */
        public static final Duration DEFAULT_UNSENT_TIMEOUT = Duration.ofSeconds(30);

        /** The longest {@link #getPingInterval()} and {@link #getPongTimeout()}: one day, far above any proxy timeout. */
        private static final Duration LONGEST = Duration.ofDays(1);

        private @Nullable Duration pingInterval;
        private Duration pongTimeout = DEFAULT_PONG_TIMEOUT;
        private int maxOperations = DEFAULT_MAX_OPERATIONS;
        private int maxUnsentCharacters = DEFAULT_MAX_UNSENT_CHARACTERS;
        private Duration unsentTimeout = DEFAULT_UNSENT_TIMEOUT;
        private int maxPendingEvents;
        private OverflowPolicy overflowPolicy = OverflowPolicy.ERROR;
        private boolean subscriptionsOnly;

        /**
         * @return whether a WebSocket serves subscriptions only
         */
        public boolean isSubscriptionsOnly() {
            return subscriptionsOnly;
        }

        /**
         * Sets whether a query or a mutation over a WebSocket, of either sub-protocol, is refused before a resolver runs, so
         * that they are served over HTTP only, where filters, limits and metrics of requests apply. Default: {@code false}.
         *
         * @param subscriptionsOnly whether to refuse them
         */
        public void setSubscriptionsOnly(boolean subscriptionsOnly) {
            this.subscriptionsOnly = subscriptionsOnly;
        }

        /**
         * @return how often the server sends a {@code ping} to an acknowledged connection, or {@code null} for never
         */
        public @Nullable Duration getPingInterval() {
            return pingInterval;
        }

        /**
         * Sets how often the server sends a {@code ping} message to a connection that it has acknowledged. A browser cannot send
         * a WebSocket ping frame, and a proxy or a load balancer with a read timeout closes a connection that stays quiet, so
         * a server that streams rarely keeps the connection open with this. The first ping follows the
         * {@code connection_ack} after one interval. Unset or zero sends none, and then no timer runs for a connection after
         * its acknowledgement. A duration with a unit, such as {@code 30s}; zero is written {@code 0s}, because a bare
         * {@code 0} does not convert and leaves the key unset. Default: none.
         *
         * @param pingInterval the duration: {@code null} or zero for no ping, otherwise at least one millisecond (the
         *                     scheduler counts milliseconds) and at most one day
         * @since 2.0.0
         */
        public void setPingInterval(@Nullable Duration pingInterval) {
            if (pingInterval != null && !pingInterval.isZero()
                    && (pingInterval.compareTo(Duration.ofMillis(1)) < 0 || pingInterval.compareTo(LONGEST) > 0)) {
                throw new IllegalArgumentException(PREFIX + ".graphql-ws.ping-interval must be zero or between 1ms and 1d: " + pingInterval);
            }
            this.pingInterval = pingInterval;
        }

        /**
         * @return how long a connection may stay silent after a ping of the server before the server closes it
         */
        public Duration getPongTimeout() {
            return pongTimeout;
        }

        /**
         * Sets how long the server waits, after it sent a {@code ping}, for any message of the client (a {@code pong} is the
         * expected one, and every other message counts as a sign of life too). When none arrives, the server closes the
         * connection with the code {@code 4408} and the reason {@code Pong timeout.}. It has an effect only with
         * {@link #getPingInterval() ping-interval}. The server checks at its ticks, so choose a timeout well above the longest
         * pause of the server (a garbage collection, for example): a tick after a long pause can close a client whose pong is
         * still unread. A duration such as {@code 10s}. Default: {@code 10s}.
         *
         * @param pongTimeout the duration, which must be positive and at most one day
         * @since 2.0.0
         */
        public void setPongTimeout(Duration pongTimeout) {
            ArgumentUtils.requireNonNull("pongTimeout", pongTimeout);
            if (pongTimeout.isNegative() || pongTimeout.isZero() || pongTimeout.compareTo(LONGEST) > 0) {
                throw new IllegalArgumentException(PREFIX + ".graphql-ws.pong-timeout must be positive and at most 1d: " + pongTimeout);
            }
            this.pongTimeout = pongTimeout;
        }

        /**
         * @return the most operations that one connection may run at the same time, {@code 0} for no limit
         */
        public int getMaxOperations() {
            return maxOperations;
        }

        /**
         * Sets the most operations that one WebSocket connection, of either sub-protocol, may run at the same time: a
         * subscription that has not ended and a query or a mutation that has not answered all count. A {@code subscribe} or
         * {@code start} that would exceed it is answered with an {@code error} message whose error has the code
         * {@code TOO_MANY_OPERATIONS}; the connection stays open and the id of the rejected operation is not in use, so the
         * client may send it again once an operation of the connection ended. A {@code subscribe} with an id that is
         * already running still closes the connection with {@code 4409}, also at the limit. {@code 0} means no limit.
         * Default: {@code 100}.
         *
         * @param maxOperations the limit, which must not be negative
         * @since 2.0.0
         */
        public void setMaxOperations(int maxOperations) {
            if (maxOperations < 0) {
                throw new IllegalArgumentException(PREFIX + ".graphql-ws.max-operations must not be negative: " + maxOperations);
            }
            this.maxOperations = maxOperations;
        }

        /**
         * @return how many characters of answers may wait to be written to one connection, {@code 0} for no limit
         */
        public int getMaxUnsentCharacters() {
            return maxUnsentCharacters;
        }

        /**
         * Sets how many characters of answers may wait to be written to one connection, which happens when its client does
         * not read them. Above it no further message of the client is read. The connection is closed with {@code 1008} when
         * the answers stay above it for {@code unsent-timeout}, or at once when more than one answer waits and together
         * they are four times as long. One long answer alone never closes a connection at once. {@code 0} removes the limit.
         * Default: {@code 4194304}.
         *
         * @param maxUnsentCharacters the bound of the unwritten answers
         */
        public void setMaxUnsentCharacters(int maxUnsentCharacters) {
            if (maxUnsentCharacters < 0) {
                throw new IllegalArgumentException(PREFIX + ".graphql-ws.max-unsent-characters must not be negative: " + maxUnsentCharacters);
            }
            this.maxUnsentCharacters = maxUnsentCharacters;
        }

        /**
         * @return how long the unwritten answers may stay above {@link #getMaxUnsentCharacters()}
         */
        public Duration getUnsentTimeout() {
            return unsentTimeout;
        }

        /**
         * Sets how long the unwritten answers of a connection may stay above {@code max-unsent-characters} before it is
         * closed. Default: {@code 30s}.
         *
         * @param unsentTimeout a positive duration
         */
        public void setUnsentTimeout(Duration unsentTimeout) {
            if (unsentTimeout.isZero() || unsentTimeout.isNegative()) {
                throw new IllegalArgumentException(PREFIX + ".graphql-ws.unsent-timeout must be positive: " + unsentTimeout);
            }
            this.unsentTimeout = unsentTimeout;
        }

        /**
         * @return the most events that the library holds for one subscription while the client has not read them, {@code 0}
         * for no bound
         */
        public int getMaxPendingEvents() {
            return maxPendingEvents;
        }

        /**
         * Sets the most events that the library holds for one subscription of a WebSocket connection while the client has not
         * read them. The bound sits between the source that the resolver returns and the hop to the executor of the
         * operation; the pipeline after it keeps a few events of its own (a queue of 256 at the hop and a handful at the
         * writer), which this number does not count. Past the bound {@link #getOverflowPolicy()} decides.
         *
         * <p>With a bound, the source is asked for all the events it has and the library holds the ones the client has not
         * read, so a source that can produce faster than the client reads (a cold stream of many rows) reaches the bound by
         * design: set it for hot sources, such as an event feed. It covers the subscriptions of the deprecated Apollo
         * endpoint too. {@code 0} means no bound, and the stream then takes the demand of the client as it always did.
         * Default: {@code 0}.</p>
         *
         * @param maxPendingEvents the bound, which must not be negative
         * @since 2.0.0
         */
        public void setMaxPendingEvents(int maxPendingEvents) {
            if (maxPendingEvents < 0) {
                throw new IllegalArgumentException(PREFIX + ".graphql-ws.max-pending-events must not be negative: " + maxPendingEvents);
            }
            this.maxPendingEvents = maxPendingEvents;
        }

        /**
         * @return what happens to an event that finds {@link #getMaxPendingEvents()} events waiting
         */
        public OverflowPolicy getOverflowPolicy() {
            return overflowPolicy;
        }

        /**
         * Sets what happens to an event that finds {@link #getMaxPendingEvents()} events waiting for the client:
         * {@code error} (the default) ends that subscription with an {@code error} message whose error has the code
         * {@code SUBSCRIPTION_OVERFLOW} after the events that were held, and cancels its source at once, and {@code drop-latest} drops the new event and keeps the
         * subscription. It has an effect only with a bound. Default: {@code error}.
         *
         * @param overflowPolicy the policy
         * @since 2.0.0
         */
        public void setOverflowPolicy(OverflowPolicy overflowPolicy) {
            ArgumentUtils.requireNonNull("overflowPolicy", overflowPolicy);
            this.overflowPolicy = overflowPolicy;
        }

        /**
         * What happens to an event of a subscription when the bound of its pending events is reached.
         *
         * @since 2.0.0
         */
        public enum OverflowPolicy {

            /** End the subscription with an {@code error} message and cancel its source. */
            ERROR,

            /** Drop the new event and keep the subscription. */
            DROP_LATEST

        }

    }

    /**
     * Options of the library's HTTP route, under {@value GraphQLToolsConfiguration#PREFIX}{@code .http}.
     */
    @ConfigurationProperties("http")
    public static class HttpConfiguration {

        private boolean enabled = true;
        private GetConfiguration get = new GetConfiguration();
        private boolean cancelOnDisconnect = true;
        private boolean csrfProtection;
        private boolean checkIdleTimeout;
        private @Nullable Integer executionTimeoutStatus;
        private @Nullable Integer executionRejectedStatus;

        /**
         * @return whether the library serves the GraphQL route at {@code graphql.path}
         */
        public boolean isEnabled() {
            return enabled;
        }

        /**
         * Sets whether the library registers its controllers at {@code graphql.path}: the route of the transport and the
         * multipart route of the upload module. {@code false} leaves the path to the application, which can call the
         * {@link io.micronaut.configuration.graphql.GraphQLInvocation} bean from its own controller; the invocation, the
         * schema and the WebSocket endpoints stay, and {@code graphql.enabled} remains the switch of the whole transport.
         * Default: {@code true}.
         *
         * @param enabled whether the library serves the route
         */
        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        /**
         * @return the options of {@code GET} at the route, under {@value GraphQLToolsConfiguration#PREFIX}{@code .http.get}
         */
        public GetConfiguration getGet() {
            return get;
        }

        /**
         * @param get the options of {@code GET} at the route
         */
        public void setGet(GetConfiguration get) {
            ArgumentUtils.requireNonNull("get", get);
            this.get = get;
        }

        /**
         * @return whether an HTTP operation is cancelled when its client leaves
         */
        public boolean isCancelOnDisconnect() {
            return cancelOnDisconnect;
        }

        /**
         * Sets whether an HTTP operation is cancelled when the library notices that its client closed the connection, after
         * which no further resolver method starts. {@code false} carries every operation to its end, so that the later
         * fields of a mutation still write; {@code execution.timeout} still applies. WebSocket operations are not affected:
         * a client stops them with a message or by closing the connection. Default: {@code true}.
         *
         * @param cancelOnDisconnect whether to cancel
         */
        public void setCancelOnDisconnect(boolean cancelOnDisconnect) {
            this.cancelOnDisconnect = cancelOnDisconnect;
        }

        /**
         * @return whether requests that a page of another site can send without a preflight are refused
         */
        public boolean isCsrfProtection() {
            return csrfProtection;
        }

        /**
         * Sets whether the HTTP routes refuse what a page of another site can send, with the cookies of the user, without a
         * preflight. The library's route answers a {@code POST} whose content type is neither {@code application/json} nor
         * {@code application/graphql} with {@code 415}; the multipart route of the upload module answers an upload from an
         * origin that is neither the server's own nor listed by name in {@code micronaut.server.cors} with {@code 403}.
         * WebSocket connections are not covered. Default: {@code false}.
         *
         * @param csrfProtection whether to refuse them
         */
        public void setCsrfProtection(boolean csrfProtection) {
            this.csrfProtection = csrfProtection;
        }

        /**
         * @return whether the start checks the idle timeout of the server
         */
        public boolean isCheckIdleTimeout() {
            return checkIdleTimeout;
        }

        /**
         * Sets whether the startup fails when {@code micronaut.server.idle-timeout} is not above
         * {@link ExecutionConfiguration#getTimeout() execution.timeout}: the server would close the connection of an
         * operation that still runs, without an answer. Nothing is checked without {@code execution.timeout}.
         * Default: {@code false}.
         *
         * @param checkIdleTimeout whether to check
         */
        public void setCheckIdleTimeout(boolean checkIdleTimeout) {
            this.checkIdleTimeout = checkIdleTimeout;
        }

        /**
         * @return the HTTP status of an operation that timed out, or {@code null} for {@code 200}
         */
        public @Nullable Integer getExecutionTimeoutStatus() {
            return executionTimeoutStatus;
        }

        /**
         * Sets the HTTP status of the response to an operation that did not finish within
         * {@link ExecutionConfiguration#getTimeout() execution.timeout}: the response has one error with the code
         * {@code EXECUTION_TIMEOUT} and no {@code data} entry. {@code 504} is the status of a gateway that gives up
         * waiting, and {@code 503} is the one a client backs off on. Set only for an operation that produced no
         * data: an operation that finishes, also with field errors, keeps {@code 200}. A status that something else
         * set on the response, such as an execution input customizer, is kept. It applies to HTTP only; a WebSocket
         * operation has no status. A value other than a {@code 4xx} or {@code 5xx} status that
         * {@link HttpStatus} names fails the startup. Default: none, the response has the status {@code 200} and
         * {@code data} of {@code null}.
         *
         * @param executionTimeoutStatus the status, or {@code null} for {@code 200}
         */
        public void setExecutionTimeoutStatus(@Nullable Integer executionTimeoutStatus) {
            this.executionTimeoutStatus = failureStatus(HTTP_EXECUTION_TIMEOUT_STATUS, executionTimeoutStatus);
        }

        /**
         * @return the HTTP status of an operation that the executor rejected, or {@code null} for {@code 200}
         */
        public @Nullable Integer getExecutionRejectedStatus() {
            return executionRejectedStatus;
        }

        /**
         * Sets the HTTP status of the response to an operation that the executor of the operations rejected, for example
         * a bounded pool that is full: the response has one error with the code {@code EXECUTION_REJECTED} and no
         * {@code data} entry. {@code 503} is the status that a load balancer or a client backs off on. The rules are those
         * of {@link #setExecutionTimeoutStatus}. Default: none, the response has the status {@code 200} and {@code data}
         * of {@code null}.
         *
         * @param executionRejectedStatus the status, or {@code null} for {@code 200}
         */
        public void setExecutionRejectedStatus(@Nullable Integer executionRejectedStatus) {
            this.executionRejectedStatus = failureStatus(HTTP_EXECUTION_REJECTED_STATUS, executionRejectedStatus);
        }

        private static @Nullable Integer failureStatus(String key, @Nullable Integer code) {
            if (code == null) {
                return null;
            }
            if (code < 400 || code > 599) {
                throw new IllegalArgumentException(key + " must be a 4xx or 5xx HTTP status: " + code);
            }
            try {
                HttpStatus.valueOf(code);
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException(key + " must be an HTTP status that io.micronaut.http.HttpStatus names: " + code, e);
            }
            return code;
        }

        /**
         * Options of {@code GET} at the library's HTTP route, under
         * {@value GraphQLToolsConfiguration#PREFIX}{@code .http.get}.
         */
        @ConfigurationProperties("get")
        public static class GetConfiguration {

            private boolean enabled = true;

            /**
             * @return whether the route at {@code graphql.path} answers {@code GET}
             */
            public boolean isEnabled() {
                return enabled;
            }

            /**
             * Sets whether the library's route at {@code graphql.path} serves {@code GET}. {@code false} answers every
             * {@code GET} that reaches the route with {@code 405} and {@code Allow: POST} before anything of it runs, with the
             * error body of a mutation over {@code GET} and the code {@code METHOD_NOT_ALLOWED}; {@code POST} and the WebSocket endpoints are
             * not affected. It has no effect when {@link HttpConfiguration#isEnabled()} is {@code false}.
             * Default: {@code true}.
             *
             * @param enabled whether the route answers {@code GET}
             */
            public void setEnabled(boolean enabled) {
                this.enabled = enabled;
            }

        }

    }

    /**
     * Options of the binding manifest, under {@value GraphQLToolsConfiguration#PREFIX}{@code .manifest}.
     */
    @ConfigurationProperties("manifest")
    public static class ManifestConfiguration {

        private boolean enabled;
        private @Nullable String path;

        /**
         * @return whether the binding manifest is recorded while the schema is bound
         */
        public boolean isEnabled() {
            return enabled;
        }

        /**
         * Sets whether the binding manifest is recorded while the schema is bound, so that the
         * {@link io.micronaut.graphql.tools.manifest.BindingManifest} bean can be read. It is also written at startup
         * when {@link #getPath()} is set; without a path nothing is written or logged.
         * Default: {@code false}: nothing is recorded, the bean cannot be created. The checks run the same either way: the manifest only lists what they find.
         *
         * @param enabled whether to record and write it
         */
        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        /**
         * @return the file the binding manifest is written to at startup, or {@code null} or blank to write none
         */
        public @Nullable String getPath() {
            return path;
        }

        /**
         * Sets the file the binding manifest is written to at startup; its directories are created. Default: none,
         * nothing is written. It has an effect only with {@link #isEnabled()}.
         *
         * @param path the file, or {@code null} or blank to write none
         */
        public void setPath(@Nullable String path) {
            this.path = path;
        }

    }

    /**
     * What the checks accept, under {@value GraphQLToolsConfiguration#PREFIX}.allow. Every entry is validated at
     * startup; an entry that no longer applies fails it, except one of the inert directives that is declared and no longer
     * applied.
     */
    @ConfigurationProperties("allow")
    public static class AllowConfiguration {

        private List<String> unreachable = List.of();
        private List<String> inertDirectives = List.of();
        private List<String> schemaCustomizerDirectives = List.of();
        private List<String> findings = List.of();

        /**
         * @return the names of unreachable types that the checks accept
         */
        public List<String> getUnreachable() {
            return unreachable;
        }

        /**
         * Sets the names of unreachable types that the checks accept: an object, interface or union type, or an enum,
         * input or scalar type. An unreachable type keeps graphql-java's default data fetchers, and the types its
         * fields use are accepted with it. Every name must be an unreachable type of the schema; any other name fails
         * the startup. Default: empty.
         *
         * @param unreachable the type names
         */
        public void setUnreachable(List<String> unreachable) {
            ArgumentUtils.requireNonNull("unreachable", unreachable);
            this.unreachable = List.copyOf(unreachable);
        }

        /**
         * @return the directives the schema may apply without a wiring, because they have no effect at runtime
         */
        public List<String> getInertDirectives() {
            return inertDirectives;
        }

        /**
         * Sets the directives the schema may apply without a wiring, because they have no effect at runtime (names
         * without {@code @}; an entry with {@code *} is a pattern, such as {@code link*}, and must match a declared
         * directive that lacks a wiring). Every name must be a directive the schema declares and that has no wiring;
         * any other name fails the startup. Default: empty.
         *
         * @param inertDirectives the directive names
         */
        public void setInertDirectives(List<String> inertDirectives) {
            ArgumentUtils.requireNonNull("inertDirectives", inertDirectives);
            this.inertDirectives = List.copyOf(inertDirectives);
        }

        /**
         * @return the directives that a {@link io.micronaut.graphql.tools.customizer.GraphQLSchemaCustomizer} handles where graphql-java calls no wiring
         */
        public List<String> getSchemaCustomizerDirectives() {
            return schemaCustomizerDirectives;
        }

        /**
         * Sets the directives (names without {@code @}) that a {@link io.micronaut.graphql.tools.customizer.GraphQLSchemaCustomizer} handles on the schema
         * definition and on the arguments of directive definitions. graphql-java calls no
         * {@link graphql.schema.idl.SchemaDirectiveWiring} there, so a wiring does not count for those places: a
         * directive applied there needs an entry in this list or in {@link #getInertDirectives()}. Every name must be
         * a directive the schema declares, that is not built in and that is applied on one of those places. Default:
         * empty.
         *
         * @param schemaCustomizerDirectives the directive names
         */
        public void setSchemaCustomizerDirectives(List<String> schemaCustomizerDirectives) {
            ArgumentUtils.requireNonNull("schemaCustomizerDirectives", schemaCustomizerDirectives);
            this.schemaCustomizerDirectives = List.copyOf(schemaCustomizerDirectives);
        }

        /**
         * @return the manifest lines of findings that the checks accept
         */
        public List<String> getFindings() {
            return findings;
        }

        /**
         * Sets the findings that the checks accept, as lines of the binding manifest, exactly as they are written
         * there: {@code !unbound-resolver-method example.Query#helper(java.lang.String)}. A listed finding neither
         * fails the startup nor is logged, and it does not appear in the manifest. Every entry must be a {@code !}
         * line of a check that is not {@code ignore} and must match a finding of this startup; any other entry fails
         * the startup. Default: empty.
         *
         * @param findings the manifest lines
         */
        public void setFindings(List<String> findings) {
            ArgumentUtils.requireNonNull("findings", findings);
            this.findings = List.copyOf(findings);
        }

    }

    /**
     * How a field is bound when both a member of its Java type (a property or a {@code @GraphQLField} method) and a
     * type resolver method (of the type or of one of its interfaces) can bind it. The rule is the same for object and
     * interface fields. A field that carries a directive listed in {@link #getResolverDirectives()}, or whose type
     * resolver method declares its coordinate with {@code @GraphQLSchemaCoordinate}, is always bound by the type
     * resolver method, and a member marked {@code @GraphQLIgnore} binds nothing.
     */
    public enum Precedence {

        /**
         * Fail the startup with a {@link io.micronaut.graphql.tools.exceptions.SchemaBindingException} of code
         * {@code precedence-ambiguity}, naming the field and both members. {@code strict} does not relax it.
         */
        FAIL,

        /**
         * Bind the member of the Java type; the type resolver method is not called. This was the only behaviour before
         * the option existed.
         */
        PROPERTY_FIRST,

        /**
         * Bind the type resolver method; the member of the Java type is not read.
         */
        RESOLVER_FIRST

    }

}
