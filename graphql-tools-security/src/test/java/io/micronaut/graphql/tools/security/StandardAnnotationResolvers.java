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
package io.micronaut.graphql.tools.security;

import io.micronaut.context.annotation.Requires;
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver;
import io.micronaut.security.annotation.Secured;
import io.micronaut.security.rules.SecurityRule;
import jakarta.annotation.security.DenyAll;
import jakarta.annotation.security.PermitAll;
import jakarta.annotation.security.RolesAllowed;
import jakarta.inject.Singleton;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;

/**
 * Resolvers compiled by the annotation processor of Micronaut without the one of Micronaut Security, which would map the
 * {@code jakarta.annotation.security} annotations to {@code @Secured}.
 */
final class StandardAnnotationResolvers {

    private StandardAnnotationResolvers() {
    }

    @Singleton
    @GraphQLRootResolver
    @Requires(property = "spec.name", value = "SecurityOptionsSpec.rolesAllowed")
    public static class RolesAllowedResolver {
        @RolesAllowed("ROLE_ADMIN")
        public String gated() {
            return "gated";
        }
    }

    @Secured(SecurityRule.IS_ANONYMOUS)
    @Singleton
    @GraphQLRootResolver
    @Requires(property = "spec.name", value = "SecurityOptionsSpec.classSecured")
    public static class ClassSecuredResolver {
        @RolesAllowed("ROLE_ADMIN")
        public String gated() {
            return "gated";
        }
    }

    @RolesAllowed("ROLE_ADMIN")
    @Singleton
    @GraphQLRootResolver
    @Requires(property = "spec.name", value = "SecurityOptionsSpec.classRoles")
    public static class ClassRolesResolver {
        public String gated() {
            return "gated";
        }
    }

    @Singleton
    @GraphQLRootResolver
    @Requires(property = "spec.name", value = "SecurityOptionsSpec.denyAll")
    public static class DenyAllResolver {
        @DenyAll
        public String gated() {
            return "gated";
        }
    }

    @Singleton
    @GraphQLRootResolver
    @Requires(property = "spec.name", value = "SecurityOptionsSpec.permitAll")
    public static class PermitAllResolver {
        @PermitAll
        public String gated() {
            return "gated";
        }
    }

    @Singleton
    @GraphQLRootResolver
    @Requires(property = "spec.name", value = "SecurityOptionsSpec.both")
    public static class BothResolver {
        @Secured("ROLE_ADMIN")
        @RolesAllowed("ROLE_ADMIN")
        public String gated() {
            return "gated";
        }
    }

    @DenyAll
    @Singleton
    @GraphQLRootResolver
    @Requires(property = "spec.name", value = "SecurityOptionsSpec.classDenyAll")
    public static class ClassDenyAllResolver {
        public String gated() {
            return "gated";
        }
    }

    @Secured("ROLE_ADMIN")
    @Singleton
    @GraphQLRootResolver
    @Requires(property = "spec.name", value = "SecurityOptionsSpec.permitAllInSecured")
    public static class PermitAllInSecuredResolver {
        @PermitAll
        public String gated() {
            return "gated";
        }
    }

    @Retention(RetentionPolicy.RUNTIME)
    @RolesAllowed("ROLE_ADMIN")
    @interface AdminOnly {
    }

    @Singleton
    @GraphQLRootResolver
    @Requires(property = "spec.name", value = "SecurityOptionsSpec.ownRolesAllowed")
    public static class OwnRolesAllowedResolver {
        @AdminOnly
        public String gated() {
            return "gated";
        }
    }

    @AdminOnly
    @Singleton
    @GraphQLRootResolver
    @Requires(property = "spec.name", value = "SecurityOptionsSpec.ownClassRolesAllowed")
    public static class OwnClassRolesResolver {
        public String gated() {
            return "gated";
        }
    }

    @Secured(SecurityRule.IS_ANONYMOUS)
    @Singleton
    @GraphQLRootResolver
    @Requires(property = "spec.name", value = "SecurityOptionsSpec.ownRolesAllowedInSecured")
    public static class OwnRolesAllowedInSecuredResolver {
        @AdminOnly
        public String gated() {
            return "gated";
        }
    }
}
