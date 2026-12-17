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
package io.micronaut.graphql.tools.mapping.typeclass;

import io.micronaut.context.annotation.Bean;
import io.micronaut.context.annotation.Factory;
import io.micronaut.context.annotation.Requires;
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver;
import io.micronaut.graphql.tools.annotation.GraphQLType;
import io.micronaut.graphql.tools.customizer.GraphQLSchemaMappingDictionaryCustomizer;
import jakarta.inject.Singleton;

import java.util.List;

/**
 * Types for the lookup of the contract of an object type that hand-written classes implement, where the Java type of the field is
 * not sealed: an introspected interface that is assignable to that type and declares the name with {@code @GraphQLType(name)}.
 * Each scenario has object type names of its own, because the candidates are read from every introspection of the test classpath.
 */
public final class DeclaredContractTypes {

    private DeclaredContractTypes() {
    }

    /** The declared type of the contract scenario. */
    public interface Node {
        String getTitle();
    }

    /** The contract of the object type {@code ContractAlpha}. */
    @GraphQLType(name = "ContractAlpha")
    public interface AlphaContract extends Node {
    }

    /** The hand-written class of the contract, with no annotation. */
    public static final class AlphaImpl implements AlphaContract {
        @Override
        public String getTitle() {
            return "alpha";
        }
    }

    /** The declared type of the precedence scenario. */
    public interface BetaNode {
        String getTitle();
    }

    /** A contract that declares the same name as the class. */
    @GraphQLType(name = "ContractBeta")
    public interface BetaContract extends BetaNode {
    }

    /** The class that declares the name: it wins over the contract. */
    @GraphQLType(name = "ContractBeta")
    public static final class BetaClass implements BetaContract {
        @Override
        public String getTitle() {
            return "beta";
        }

        /**
         * Declared by the class only, so the object type binds this field only when the class is selected.
         *
         * @return a value only the class has
         */
        public String getExtra() {
            return "only on the class";
        }
    }

    /** The declared type of the ambiguity scenario. */
    public interface GammaNode {
        String getTitle();
    }

    /** The first of two contracts that declare one name. */
    @GraphQLType(name = "ContractGamma")
    public interface GammaOne extends GammaNode {
    }

    /** The second of two contracts that declare one name. */
    @GraphQLType(name = "ContractGamma")
    public interface GammaTwo extends GammaNode {
    }

    /** Implements both contracts. */
    public static final class GammaImpl implements GammaOne, GammaTwo {
        @Override
        public String getTitle() {
            return "gamma";
        }
    }

    /** The declared type of the unrelated-contract scenario. */
    public interface DeltaNode {
        String getTitle();
    }

    /** Declares the name but cannot be an instance of the declared type. */
    @GraphQLType(name = "ContractDelta")
    public interface DeltaUnrelated {
        String getTitle();
    }

    /** The class of the object type, with no name and no annotation of a contract. */
    public static final class DeltaImpl implements DeltaNode {
        @Override
        public String getTitle() {
            return "delta";
        }
    }

    /** The declared type of the simple-name scenario. */
    public interface EpsilonNode {
        String getTitle();
    }

    /** An introspected interface that has the simple name of the object type and declares no name. */
    @GraphQLType
    public interface ContractEpsilon extends EpsilonNode {
    }

    /** The hand-written class of the contract. */
    public static final class EpsilonImpl implements ContractEpsilon {
        @Override
        public String getTitle() {
            return "epsilon";
        }
    }

    /** The declared type of the dictionary scenario. */
    public interface ZetaNode {
        String getTitle();
    }

    /** A contract that declares the name that the dictionary maps to another class. */
    @GraphQLType(name = "ContractZeta")
    public interface ZetaContract extends ZetaNode {
    }

    /** The class that the dictionary maps; it is not an instance of the contract. */
    @GraphQLType
    public static final class ZetaExplicit implements ZetaNode {
        @Override
        public String getTitle() {
            return "explicit";
        }
    }

    /** One root resolver for each scenario of {@code DeclaredContractSpec}. */
    public static final class Queries {
        private Queries() {
        }

        /** Returns the hand-written class of the contract. */
        @Singleton
        @GraphQLRootResolver
        @Requires(property = "spec.scenario", value = "contract-alpha")
        public static class Alpha {
            public List<Node> results() {
                return List.of(new AlphaImpl());
            }
        }

        /** Returns the class that declares the name. */
        @Singleton
        @GraphQLRootResolver
        @Requires(property = "spec.scenario", value = "contract-beta")
        public static class Beta {
            public List<BetaNode> results() {
                return List.of(new BetaClass());
            }
        }

        /** Returns an object of both contracts. */
        @Singleton
        @GraphQLRootResolver
        @Requires(property = "spec.scenario", value = "contract-gamma")
        public static class Gamma {
            public List<GammaNode> results() {
                return List.of(new GammaImpl());
            }
        }

        /** Returns the class of the object type. */
        @Singleton
        @GraphQLRootResolver
        @Requires(property = "spec.scenario", value = "contract-delta")
        public static class Delta {
            public List<DeltaNode> results() {
                return List.of(new DeltaImpl());
            }
        }

        /** Returns the class of the contract that declares no name. */
        @Singleton
        @GraphQLRootResolver
        @Requires(property = "spec.scenario", value = "contract-epsilon")
        public static class Epsilon {
            public List<EpsilonNode> results() {
                return List.of(new EpsilonImpl());
            }
        }

        /** Returns the class that the dictionary maps. */
        @Singleton
        @GraphQLRootResolver
        @Requires(property = "spec.scenario", value = "contract-zeta")
        public static class Zeta {
            public List<ZetaNode> results() {
                return List.of(new ZetaExplicit());
            }
        }

        /** Maps the object type of the dictionary scenario to a class. */
        @Factory
        @Requires(property = "spec.scenario", value = "contract-zeta")
        public static class ZetaDictionary {
            @Bean
            @Singleton
            GraphQLSchemaMappingDictionaryCustomizer dictionary() {
                return dictionary -> dictionary.registerType("ContractZeta", ZetaExplicit.class);
            }
        }
    }
}
