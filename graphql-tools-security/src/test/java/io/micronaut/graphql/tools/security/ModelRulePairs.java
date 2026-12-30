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
import io.micronaut.core.annotation.AccessorsStyle;
import io.micronaut.core.annotation.Introspected;
import io.micronaut.graphql.tools.annotation.GraphQLField;
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver;
import io.micronaut.graphql.tools.annotation.GraphQLType;
import io.micronaut.security.annotation.Secured;
import jakarta.inject.Singleton;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;

/**
 * The shapes of a contract member and of the member of an implementation that runs for it. In each pair only the
 * implementation has a rule, so the start of a schema that is bound to the contract fails.
 */
final class ModelRulePairs {

    private ModelRulePairs() {
    }

    @Retention(RetentionPolicy.RUNTIME)
    @Secured("MEMBER")
    public @interface MemberOnly {
    }

    @Introspected
    public interface AccessorComponent {
        @GraphQLField String prop();
    }

    @GraphQLType(AccessorComponent.class)
    public record AccessorComponentImpl(@Secured("MEMBER") String prop) implements AccessorComponent {
    }

    @Singleton
    @GraphQLRootResolver
    @Requires(property = "spec.name", value = "ModelRulePairs.AccessorComponent")
    public static class AccessorComponentQueries {
        public AccessorComponent model() {
            return new AccessorComponentImpl("v");
        }
    }

    @Introspected
    public interface AccessorExplicit {
        @GraphQLField String prop();
    }

    @GraphQLType(AccessorExplicit.class)
    public record AccessorExplicitImpl(String prop) implements AccessorExplicit {
        @Secured("MEMBER")
        public String prop() {
            return prop;
        }
    }

    @Singleton
    @GraphQLRootResolver
    @Requires(property = "spec.name", value = "ModelRulePairs.AccessorExplicit")
    public static class AccessorExplicitQueries {
        public AccessorExplicit model() {
            return new AccessorExplicitImpl("v");
        }
    }

    @Introspected
    public interface AccessorMethod {
        @GraphQLField String prop();
    }

    @GraphQLType(AccessorMethod.class)
    public static class AccessorMethodImpl implements AccessorMethod {
        @GraphQLField
        @Secured("MEMBER")
        public String prop() {
            return "v";
        }
    }

    @Singleton
    @GraphQLRootResolver
    @Requires(property = "spec.name", value = "ModelRulePairs.AccessorMethod")
    public static class AccessorMethodQueries {
        public AccessorMethod model() {
            return new AccessorMethodImpl();
        }
    }

    @Introspected
    public interface AccessorFluentClass {
        @GraphQLField String prop();
    }

    @GraphQLType(AccessorFluentClass.class)
    @AccessorsStyle(readPrefixes = "")
    public static class AccessorFluentClassImpl implements AccessorFluentClass {
        @Secured("MEMBER")
        public String prop() {
            return "v";
        }
    }

    @Singleton
    @GraphQLRootResolver
    @Requires(property = "spec.name", value = "ModelRulePairs.AccessorFluentClass")
    public static class AccessorFluentClassQueries {
        public AccessorFluentClass model() {
            return new AccessorFluentClassImpl();
        }
    }

    @Introspected
    public interface AccessorNamedComponent {
        @GraphQLField String prop();
    }

    @GraphQLType(AccessorNamedComponent.class)
    public record AccessorNamedComponentImpl(@Secured("MEMBER") @GraphQLField("other") String prop) implements AccessorNamedComponent {
    }

    @Singleton
    @GraphQLRootResolver
    @Requires(property = "spec.name", value = "ModelRulePairs.AccessorNamedComponent")
    public static class AccessorNamedComponentQueries {
        public AccessorNamedComponent model() {
            return new AccessorNamedComponentImpl("v");
        }
    }

    @Introspected
    public interface AccessorWeaker {
        @GraphQLField @Secured("MODEL") String prop();
    }

    @GraphQLType(AccessorWeaker.class)
    public record AccessorWeakerImpl(@Secured("MEMBER") String prop) implements AccessorWeaker {
    }

    @Singleton
    @GraphQLRootResolver
    @Requires(property = "spec.name", value = "ModelRulePairs.AccessorWeaker")
    public static class AccessorWeakerQueries {
        public AccessorWeaker model() {
            return new AccessorWeakerImpl("v");
        }
    }

    @Introspected
    public interface AccessorGetterBeside {
        @GraphQLField String prop();
    }

    @GraphQLType(AccessorGetterBeside.class)
    public static class AccessorGetterBesideImpl implements AccessorGetterBeside {
        public String prop() {
            return "v";
        }

        @Secured("MEMBER")
        public String getProp() {
            return "v";
        }
    }

    @Singleton
    @GraphQLRootResolver
    @Requires(property = "spec.name", value = "ModelRulePairs.AccessorGetterBeside")
    public static class AccessorGetterBesideQueries {
        public AccessorGetterBeside model() {
            return new AccessorGetterBesideImpl();
        }
    }

    @Introspected
    public interface OwnNameGetter {
        @GraphQLField String getProp();
    }

    @GraphQLType(OwnNameGetter.class)
    public static class OwnNameGetterImpl implements OwnNameGetter {
        @Secured("MEMBER")
        public String getProp() {
            return "v";
        }
    }

    @Singleton
    @GraphQLRootResolver
    @Requires(property = "spec.name", value = "ModelRulePairs.OwnNameGetter")
    public static class OwnNameGetterQueries {
        public OwnNameGetter model() {
            return new OwnNameGetterImpl();
        }
    }

    @Introspected
    public interface OwnNameComponent {
        @GraphQLField String getProp();
    }

    @GraphQLType(OwnNameComponent.class)
    public record OwnNameComponentImpl(@Secured("MEMBER") String getProp) implements OwnNameComponent {
    }

    @Singleton
    @GraphQLRootResolver
    @Requires(property = "spec.name", value = "ModelRulePairs.OwnNameComponent")
    public static class OwnNameComponentQueries {
        public OwnNameComponent model() {
            return new OwnNameComponentImpl("v");
        }
    }

    @Introspected
    public interface RenamedAccessorComponent {
        @GraphQLField("renamed") String prop();
    }

    @GraphQLType(RenamedAccessorComponent.class)
    public record RenamedAccessorComponentImpl(@Secured("MEMBER") String prop) implements RenamedAccessorComponent {
    }

    @Singleton
    @GraphQLRootResolver
    @Requires(property = "spec.name", value = "ModelRulePairs.RenamedAccessorComponent")
    public static class RenamedAccessorComponentQueries {
        public RenamedAccessorComponent model() {
            return new RenamedAccessorComponentImpl("v");
        }
    }

    @Introspected
    public interface RenamedGetterClass {
        @GraphQLField("renamed") String getProp();
    }

    @GraphQLType(RenamedGetterClass.class)
    public static class RenamedGetterClassImpl implements RenamedGetterClass {
        @Secured("MEMBER")
        public String getProp() {
            return "v";
        }
    }

    @Singleton
    @GraphQLRootResolver
    @Requires(property = "spec.name", value = "ModelRulePairs.RenamedGetterClass")
    public static class RenamedGetterClassQueries {
        public RenamedGetterClass model() {
            return new RenamedGetterClassImpl();
        }
    }

    @Introspected
    public interface RenamedGetterComponent {
        @GraphQLField("renamed") String getProp();
    }

    @GraphQLType(RenamedGetterComponent.class)
    public record RenamedGetterComponentImpl(@Secured("MEMBER") String getProp) implements RenamedGetterComponent {
    }

    @Singleton
    @GraphQLRootResolver
    @Requires(property = "spec.name", value = "ModelRulePairs.RenamedGetterComponent")
    public static class RenamedGetterComponentQueries {
        public RenamedGetterComponent model() {
            return new RenamedGetterComponentImpl("v");
        }
    }

    @Introspected
    public interface RenamedGetterListed {
        @GraphQLField("renamed") String getProp();
    }

    @GraphQLType(RenamedGetterListed.class)
    public record RenamedGetterListedImpl(String value) implements RenamedGetterListed {
        @Secured("MEMBER")
        @GraphQLField
        public String getProp() {
            return value;
        }
    }

    @Singleton
    @GraphQLRootResolver
    @Requires(property = "spec.name", value = "ModelRulePairs.RenamedGetterListed")
    public static class RenamedGetterListedQueries {
        public RenamedGetterListed model() {
            return new RenamedGetterListedImpl("v");
        }
    }

    @Introspected
    public interface GetterClass {
        String getProp();
    }

    @GraphQLType(GetterClass.class)
    public static class GetterClassImpl implements GetterClass {
        @Secured("MEMBER")
        public String getProp() {
            return "v";
        }
    }

    @Singleton
    @GraphQLRootResolver
    @Requires(property = "spec.name", value = "ModelRulePairs.GetterClass")
    public static class GetterClassQueries {
        public GetterClass model() {
            return new GetterClassImpl();
        }
    }

    @Introspected
    public interface GetterComponent {
        String getProp();
    }

    @GraphQLType(GetterComponent.class)
    public record GetterComponentImpl(@Secured("MEMBER") String getProp) implements GetterComponent {
    }

    @Singleton
    @GraphQLRootResolver
    @Requires(property = "spec.name", value = "ModelRulePairs.GetterComponent")
    public static class GetterComponentQueries {
        public GetterComponent model() {
            return new GetterComponentImpl("v");
        }
    }

    @Introspected
    public interface GetterListed {
        String getProp();
    }

    @GraphQLType(GetterListed.class)
    public record GetterListedImpl(String value) implements GetterListed {
        @Secured("MEMBER")
        @GraphQLField
        public String getProp() {
            return value;
        }
    }

    @Singleton
    @GraphQLRootResolver
    @Requires(property = "spec.name", value = "ModelRulePairs.GetterListed")
    public static class GetterListedQueries {
        public GetterListed model() {
            return new GetterListedImpl("v");
        }
    }

    @Introspected
    public interface GetterListedBesideComponent {
        String getProp();
    }

    @GraphQLType(GetterListedBesideComponent.class)
    public record GetterListedBesideComponentImpl(String prop) implements GetterListedBesideComponent {
        @Secured("MEMBER")
        @GraphQLField
        public String getProp() {
            return prop;
        }
    }

    @Singleton
    @GraphQLRootResolver
    @Requires(property = "spec.name", value = "ModelRulePairs.GetterListedBesideComponent")
    public static class GetterListedBesideComponentQueries {
        public GetterListedBesideComponent model() {
            return new GetterListedBesideComponentImpl("v");
        }
    }

    @Introspected
    public interface GetterComponentBesideListed {
        String getProp();
    }

    @GraphQLType(GetterComponentBesideListed.class)
    public record GetterComponentBesideListedImpl(@Secured("MEMBER") String prop) implements GetterComponentBesideListed {
        @GraphQLField
        public String getProp() {
            return prop;
        }
    }

    @Singleton
    @GraphQLRootResolver
    @Requires(property = "spec.name", value = "ModelRulePairs.GetterComponentBesideListed")
    public static class GetterComponentBesideListedQueries {
        public GetterComponentBesideListed model() {
            return new GetterComponentBesideListedImpl("v");
        }
    }

    @Introspected
    public interface BooleanClass {
        boolean isProp();
    }

    @GraphQLType(BooleanClass.class)
    public static class BooleanClassImpl implements BooleanClass {
        @Secured("MEMBER")
        public boolean isProp() {
            return true;
        }
    }

    @Singleton
    @GraphQLRootResolver
    @Requires(property = "spec.name", value = "ModelRulePairs.BooleanClass")
    public static class BooleanClassQueries {
        public BooleanClass model() {
            return new BooleanClassImpl();
        }
    }

    @Introspected
    public interface BooleanComponent {
        boolean isProp();
    }

    @GraphQLType(BooleanComponent.class)
    public record BooleanComponentImpl(@Secured("MEMBER") boolean isProp) implements BooleanComponent {
    }

    @Singleton
    @GraphQLRootResolver
    @Requires(property = "spec.name", value = "ModelRulePairs.BooleanComponent")
    public static class BooleanComponentQueries {
        public BooleanComponent model() {
            return new BooleanComponentImpl(true);
        }
    }

    @Introspected
    public interface BooleanListed {
        boolean isProp();
    }

    @GraphQLType(BooleanListed.class)
    public record BooleanListedImpl(boolean value) implements BooleanListed {
        @Secured("MEMBER")
        @GraphQLField
        public boolean isProp() {
            return value;
        }
    }

    @Singleton
    @GraphQLRootResolver
    @Requires(property = "spec.name", value = "ModelRulePairs.BooleanListed")
    public static class BooleanListedQueries {
        public BooleanListed model() {
            return new BooleanListedImpl(true);
        }
    }

    @Introspected
    @AccessorsStyle(readPrefixes = "")
    public interface FluentComponent {
        String prop();
    }

    @GraphQLType(FluentComponent.class)
    public record FluentComponentImpl(@Secured("MEMBER") String prop) implements FluentComponent {
    }

    @Singleton
    @GraphQLRootResolver
    @Requires(property = "spec.name", value = "ModelRulePairs.FluentComponent")
    public static class FluentComponentQueries {
        public FluentComponent model() {
            return new FluentComponentImpl("v");
        }
    }

    @Introspected
    @AccessorsStyle(readPrefixes = "")
    public interface FluentListed {
        String prop();
    }

    @GraphQLType(FluentListed.class)
    public static class FluentListedImpl implements FluentListed {
        @GraphQLField
        @Secured("MEMBER")
        public String prop() {
            return "v";
        }
    }

    @Singleton
    @GraphQLRootResolver
    @Requires(property = "spec.name", value = "ModelRulePairs.FluentListed")
    public static class FluentListedQueries {
        public FluentListed model() {
            return new FluentListedImpl();
        }
    }

    @Introspected
    @AccessorsStyle(readPrefixes = "fetch")
    public interface PrefixComponent {
        String fetchProp();
    }

    @GraphQLType(PrefixComponent.class)
    public record PrefixComponentImpl(@Secured("MEMBER") String fetchProp) implements PrefixComponent {
    }

    @Singleton
    @GraphQLRootResolver
    @Requires(property = "spec.name", value = "ModelRulePairs.PrefixComponent")
    public static class PrefixComponentQueries {
        public PrefixComponent model() {
            return new PrefixComponentImpl("v");
        }
    }

    @Introspected
    @AccessorsStyle(readPrefixes = "fetch")
    public interface PrefixListed {
        String fetchProp();
    }

    @GraphQLType(PrefixListed.class)
    public static class PrefixListedImpl implements PrefixListed {
        @GraphQLField
        @Secured("MEMBER")
        public String fetchProp() {
            return "v";
        }
    }

    @Singleton
    @GraphQLRootResolver
    @Requires(property = "spec.name", value = "ModelRulePairs.PrefixListed")
    public static class PrefixListedQueries {
        public PrefixListed model() {
            return new PrefixListedImpl();
        }
    }

    @Introspected
    public interface Arguments {
        @GraphQLField String prop(String key);
    }

    @GraphQLType(Arguments.class)
    public static class ArgumentsImpl implements Arguments {
        @GraphQLField
        @Secured("MEMBER")
        public String prop(String key) {
            return key;
        }
    }

    @Singleton
    @GraphQLRootResolver
    @Requires(property = "spec.name", value = "ModelRulePairs.Arguments")
    public static class ArgumentsQueries {
        public Arguments model() {
            return new ArgumentsImpl();
        }
    }

    @Introspected
    public interface OwnAnnotation {
        @GraphQLField String prop();
    }

    @GraphQLType(OwnAnnotation.class)
    public static class OwnAnnotationImpl implements OwnAnnotation {
        @GraphQLField
        @MemberOnly
        public String prop() {
            return "v";
        }
    }

    @Singleton
    @GraphQLRootResolver
    @Requires(property = "spec.name", value = "ModelRulePairs.OwnAnnotation")
    public static class OwnAnnotationQueries {
        public OwnAnnotation model() {
            return new OwnAnnotationImpl();
        }
    }
}
