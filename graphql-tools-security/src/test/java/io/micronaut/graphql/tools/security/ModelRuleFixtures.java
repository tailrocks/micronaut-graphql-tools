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

import graphql.Scalars;
import graphql.schema.GraphQLScalarType;
import io.micronaut.context.annotation.Bean;
import io.micronaut.context.annotation.Factory;
import io.micronaut.context.annotation.Requires;
import io.micronaut.core.annotation.AccessorsStyle;
import io.micronaut.core.annotation.Introspected;
import io.micronaut.graphql.tools.annotation.GraphQLField;
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver;
import io.micronaut.graphql.tools.annotation.GraphQLType;
import io.micronaut.graphql.tools.annotation.GraphQLTypeResolver;
import io.micronaut.graphql.tools.mapping.GraphQLScalarMapping;
import io.micronaut.security.annotation.Secured;
import jakarta.annotation.security.RolesAllowed;
import jakarta.inject.Singleton;

/**
 * Model classes of {@code ModelRuleSpec} that need the Java compiler: a record, and classes compiled without the annotation
 * processor of Micronaut Security, which would map the {@code jakarta.annotation.security} annotations to {@code @Secured}.
 */
final class ModelRuleFixtures {

    private ModelRuleFixtures() {
    }

    @GraphQLType
    @Secured("MODEL")
    public record Rec(String comp, @Secured("MEMBER") String compOwn, @Secured({}) String compEmpty) {
        @GraphQLField
        public String method() {
            return "method";
        }
    }

    @Singleton
    @GraphQLRootResolver
    @Requires(property = "spec.name", value = "ModelRuleSpec")
    public static class RecordQueries {
        public Rec rec() {
            return new Rec("comp", "own", "empty");
        }
    }

    @Singleton
    @GraphQLTypeResolver(Rec.class)
    @Requires(property = "spec.name", value = "ModelRuleSpec")
    public static class RecordFields {
        public String resolved(Rec source) {
            return "resolved";
        }
    }

    @Secured("MODEL")
    public interface Marked {
    }

    // the rule of an interface of the record is a rule of its class
    @GraphQLType
    public record MarkedRecord(String comp) implements Marked {
    }

    // the override inherits the annotations of the contract member in Java, so the repeated rule of the class is not heard
    @Introspected
    @Secured("MODEL")
    public interface JavaContract {
        @Secured("MEMBER")
        String getProp();

        @GraphQLField
        @Secured("MEMBER")
        String method();
    }

    @GraphQLType(JavaContract.class)
    @Secured("MODEL")
    public static class JavaContractImpl implements JavaContract {
        @Override
        public String getProp() {
            return "prop";
        }

        @Override
        @GraphQLField
        public String method() {
            return "method";
        }
    }

    @Introspected
    public interface JavaRecordContract {
        String getProp();
    }

    // the rule is on a component
    @GraphQLType(JavaRecordContract.class)
    public record JavaRecordImpl(@Secured("MEMBER") String prop) implements JavaRecordContract {
        @Override
        public String getProp() {
            return prop;
        }
    }

    @Introspected
    public interface JavaGetterContract {
        String getProp();
    }

    // the rule is on a getter that the record declares itself: the introspection of a record does not list it
    @GraphQLType(JavaGetterContract.class)
    public record JavaGetterImpl(String value) implements JavaGetterContract {
        @Override
        @Secured("MEMBER")
        public String getProp() {
            return value;
        }
    }

    @Singleton
    @GraphQLRootResolver
    @Requires(property = "spec.name", value = "ModelRuleSpec")
    public static class JavaQueries {
        public MarkedRecord marked() {
            return new MarkedRecord("comp");
        }

        public JavaContract javaContract() {
            return new JavaContractImpl();
        }

        public JavaGetterContract unlisted() {
            return new JavaGetterImpl("prop");
        }
    }

    @Singleton
    @GraphQLRootResolver
    @Requires(property = "spec.name", value = "ModelRuleSpec.recordDiffers")
    public static class RecordDiffersQueries {
        public JavaRecordContract model() {
            return new JavaRecordImpl("prop");
        }
    }

    @Introspected
    @RolesAllowed("MODEL")
    public static class UnmappedSuperclass {
        public String getProp() {
            return "prop";
        }
    }

    @Introspected
    @RolesAllowed("MODEL")
    public interface UnmappedFace {
    }

    // the annotation is not inherited: only the introspection of the type above shows it. The property is declared here, so
    // that its own metadata does not hold it either
    @GraphQLType
    public static class BelowSuperclass extends UnmappedSuperclass {
        public String getOwn() {
            return "own";
        }
    }

    @GraphQLType
    public static class BelowFace implements UnmappedFace {
        public String getOwn() {
            return "own";
        }
    }

    // a rule of its own is the nearest one, so nothing of the types above is missing
    @GraphQLType
    @Secured("MODEL")
    public static class BelowWithRule extends UnmappedSuperclass implements UnmappedFace {
        public String getOwn() {
            return "own";
        }
    }

    @Secured("isAnonymous()")
    public interface OpenAbove {
    }

    // a rule that the class only inherits does not answer for the annotation of its superclass
    @GraphQLType
    public static class BelowOpen extends UnmappedSuperclass implements OpenAbove {
        public String getOwn() {
            return "own";
        }
    }

    @Singleton
    @GraphQLRootResolver
    @Requires(property = "spec.name", value = "ModelRuleSpec.belowOpen")
    public static class BelowOpenQueries {
        public BelowOpen model() {
            return new BelowOpen();
        }
    }

    @Introspected
    public interface BelowContract {
        String getOwn();
    }

    @GraphQLType(BelowContract.class)
    public static class BelowContractImpl extends UnmappedSuperclass implements BelowContract {
        @Override
        public String getOwn() {
            return "own";
        }
    }

    @Singleton
    @GraphQLRootResolver
    @Requires(property = "spec.name", value = "ModelRuleSpec.belowSuperclass")
    public static class BelowSuperclassQueries {
        public BelowSuperclass model() {
            return new BelowSuperclass();
        }
    }

    @Singleton
    @GraphQLRootResolver
    @Requires(property = "spec.name", value = "ModelRuleSpec.belowFace")
    public static class BelowFaceQueries {
        public BelowFace model() {
            return new BelowFace();
        }
    }

    @Singleton
    @GraphQLRootResolver
    @Requires(property = "spec.name", value = "ModelRuleSpec.belowWithRule")
    public static class BelowWithRuleQueries {
        public BelowWithRule model() {
            return new BelowWithRule();
        }
    }

    @Singleton
    @GraphQLRootResolver
    @Requires(property = "spec.name", value = "ModelRuleSpec.belowContract")
    public static class BelowContractQueries {
        public BelowContract model() {
            return new BelowContractImpl();
        }
    }

    // the same rule on the implementation and on the contract, on an accessor and on a component
    @Introspected
    public interface EqualAccessor {
        @GraphQLField
        @Secured("MEMBER")
        String prop();
    }

    @GraphQLType(EqualAccessor.class)
    public record EqualAccessorImpl(@Secured("MEMBER") String prop) implements EqualAccessor {
    }

    @Introspected
    public interface PlainAccessor {
        @GraphQLField
        String prop();
    }

    @GraphQLType(PlainAccessor.class)
    public record PlainAccessorImpl(String prop) implements PlainAccessor {
    }

    @Singleton
    @GraphQLRootResolver
    @Requires(property = "spec.name", value = "ModelRuleSpec")
    public static class AccessorQueries {
        public EqualAccessor equalAccessor() {
            return new EqualAccessorImpl("prop");
        }

        public PlainAccessor plainAccessor() {
            return new PlainAccessorImpl("prop");
        }
    }

    @GraphQLType
    @RolesAllowed("MODEL")
    public static class UnmappedModel {
        public String getProp() {
            return "prop";
        }
    }

    public static class UnmappedBase {
        @RolesAllowed("MEMBER")
        public String getProp() {
            return "prop";
        }
    }

    @GraphQLType
    @Secured("MODEL")
    public static class UnmappedInheritedMember extends UnmappedBase {
    }

    @Singleton
    @GraphQLRootResolver
    @Requires(property = "spec.name", value = "ModelRuleSpec.unmappedModel")
    public static class UnmappedModelQueries {
        public UnmappedModel model() {
            return new UnmappedModel();
        }
    }

    @Singleton
    @GraphQLRootResolver
    @Requires(property = "spec.name", value = "ModelRuleSpec.unmappedMember")
    public static class UnmappedMemberQueries {
        public UnmappedInheritedMember model() {
            return new UnmappedInheritedMember();
        }
    }

    @Introspected
    public interface UnmappedContract {
        String getProp();
    }

    @GraphQLType(UnmappedContract.class)
    @RolesAllowed("MODEL")
    public static class UnmappedContractImpl implements UnmappedContract {
        @Override
        public String getProp() {
            return "prop";
        }
    }

    @Singleton
    @GraphQLRootResolver
    @Requires(property = "spec.name", value = "ModelRuleSpec.unmappedContract")
    public static class UnmappedContractQueries {
        public UnmappedContract model() {
            return new UnmappedContractImpl();
        }
    }

    // a getter beside the accessor states a rule, and the accessor that runs is under the rule of the class
    @Introspected
    public interface MaskOpen {
        @GraphQLField
        String prop();
    }

    @GraphQLType(MaskOpen.class)
    @Secured("MEMBER")
    public static class MaskOpenImpl implements MaskOpen {
        @Override
        public String prop() {
            return "prop";
        }

        @Secured("isAnonymous()")
        public String getProp() {
            return "prop";
        }
    }

    @Singleton
    @GraphQLRootResolver
    @Requires(property = "spec.name", value = "ModelRuleSpec.maskOpen")
    public static class MaskOpenQueries {
        public MaskOpen model() {
            return new MaskOpenImpl();
        }
    }

    @Introspected
    public interface MaskRole {
        @GraphQLField
        @Secured("MODEL")
        String prop();
    }

    @GraphQLType(MaskRole.class)
    @Secured("MEMBER")
    public static class MaskRoleImpl implements MaskRole {
        @Override
        public String prop() {
            return "prop";
        }

        @Secured("MODEL")
        public String getProp() {
            return "prop";
        }
    }

    @Singleton
    @GraphQLRootResolver
    @Requires(property = "spec.name", value = "ModelRuleSpec.maskRole")
    public static class MaskRoleQueries {
        public MaskRole model() {
            return new MaskRoleImpl();
        }
    }

    @Introspected
    public interface MaskReverse {
        @GraphQLField
        @Secured("MEMBER")
        String prop();
    }

    @GraphQLType(MaskReverse.class)
    @Secured("isAnonymous()")
    public static class MaskReverseImpl implements MaskReverse {
        @Override
        public String prop() {
            return "prop";
        }

        @Secured("MEMBER")
        public String getProp() {
            return "prop";
        }
    }

    @Singleton
    @GraphQLRootResolver
    @Requires(property = "spec.name", value = "ModelRuleSpec.maskReverse")
    public static class MaskReverseQueries {
        public MaskReverse model() {
            return new MaskReverseImpl();
        }
    }

    // the rule of a property can be that of its setter, which serves no field
    @Introspected
    public interface SetterRule {
        String getProp();
    }

    @GraphQLType(SetterRule.class)
    @Secured("MEMBER")
    public static class SetterRuleImpl implements SetterRule {
        @Override
        public String getProp() {
            return "prop";
        }

        @Secured("isAnonymous()")
        public void setProp(String prop) {
        }
    }

    @Singleton
    @GraphQLRootResolver
    @Requires(property = "spec.name", value = "ModelRuleSpec.setterRule")
    public static class SetterRuleQueries {
        public SetterRule model() {
            return new SetterRuleImpl();
        }
    }

    // the property is read by the getter declared last, the contract calls the other one
    @Introspected
    public interface TwoGetters {
        boolean isProp();
    }

    @GraphQLType(TwoGetters.class)
    @Secured("MEMBER")
    public static class TwoGettersImpl implements TwoGetters {
        @Override
        public boolean isProp() {
            return true;
        }

        @Secured("isAnonymous()")
        public boolean getProp() {
            return true;
        }
    }

    @Singleton
    @GraphQLRootResolver
    @Requires(property = "spec.name", value = "ModelRuleSpec.twoGetters")
    public static class TwoGettersQueries {
        public TwoGetters model() {
            return new TwoGettersImpl();
        }
    }

    @Introspected
    public interface GenericArgument<T> {
        @GraphQLField
        String method(T arg);
    }

    @GraphQLType(GenericArgument.class)
    public static class GenericArgumentImpl implements GenericArgument<String> {
        @Override
        @GraphQLField
        @Secured("MEMBER")
        public String method(String arg) {
            return arg;
        }
    }

    @Singleton
    @GraphQLRootResolver
    @Requires(property = "spec.name", value = "ModelRuleSpec.genericArgument")
    public static class GenericArgumentQueries {
        public GenericArgument<String> model() {
            return new GenericArgumentImpl();
        }
    }

    @Factory
    @Requires(property = "spec.name", pattern = "ModelRuleSpec\\.(genericArgument|primitiveArgument)")
    public static class AnyScalar {
        @Bean
        @Singleton
        public GraphQLScalarMapping any() {
            GraphQLScalarType type = Scalars.GraphQLString.transform(builder -> builder.name("Any"));
            return GraphQLScalarMapping.builder(type).inputClasses(Object.class, String.class).outputClasses(Object.class).build();
        }
    }

    // the members state the rule of the contract again, and the class another one, which nothing would hear
    @Introspected
    public interface RestatedRecord {
        @GraphQLField
        @Secured("MEMBER")
        String prop();
    }

    @GraphQLType(RestatedRecord.class)
    @Secured("MODEL")
    public record RestatedRecordImpl(@Secured("MEMBER") String prop) implements RestatedRecord {
    }

    @Introspected
    public interface RestatedGetter {
        @Secured("MEMBER")
        String getProp();
    }

    @GraphQLType(RestatedGetter.class)
    @Secured("MODEL")
    public static class RestatedGetterImpl implements RestatedGetter {
        @Override
        @Secured("MEMBER")
        public String getProp() {
            return "prop";
        }
    }

    @Introspected
    public interface RestatedMethod {
        @GraphQLField
        @Secured("MEMBER")
        String method();
    }

    @GraphQLType(RestatedMethod.class)
    @Secured("MODEL")
    public static class RestatedMethodImpl implements RestatedMethod {
        @Override
        @GraphQLField
        @Secured("MEMBER")
        public String method() {
            return "prop";
        }
    }

    @Introspected
    public interface RestatedFluent {
        @GraphQLField
        @Secured("MEMBER")
        String prop();
    }

    @GraphQLType(RestatedFluent.class)
    @Secured("MODEL")
    @AccessorsStyle(readPrefixes = "")
    public static class RestatedFluentImpl implements RestatedFluent {
        @Override
        @Secured("MEMBER")
        public String prop() {
            return "prop";
        }
    }

    @Singleton
    @GraphQLRootResolver
    @Requires(property = "spec.name", value = "ModelRuleSpec.restatedRecord")
    public static class RestatedRecordQueries {
        public RestatedRecord model() {
            return new RestatedRecordImpl("prop");
        }
    }

    @Singleton
    @GraphQLRootResolver
    @Requires(property = "spec.name", value = "ModelRuleSpec.restatedGetter")
    public static class RestatedGetterQueries {
        public RestatedGetter model() {
            return new RestatedGetterImpl();
        }
    }

    @Singleton
    @GraphQLRootResolver
    @Requires(property = "spec.name", value = "ModelRuleSpec.restatedMethod")
    public static class RestatedMethodQueries {
        public RestatedMethod model() {
            return new RestatedMethodImpl();
        }
    }

    @Singleton
    @GraphQLRootResolver
    @Requires(property = "spec.name", value = "ModelRuleSpec.restatedFluent")
    public static class RestatedFluentQueries {
        public RestatedFluent model() {
            return new RestatedFluentImpl();
        }
    }

    // the contract states the rule on each member, and the implementation states the same once on its class
    @Introspected
    public interface OnceStated {
        @Secured("MEMBER")
        String getProp();

        @GraphQLField
        @Secured("MEMBER")
        String method();
    }

    @GraphQLType(OnceStated.class)
    @Secured("MEMBER")
    public static class OnceStatedImpl implements OnceStated {
        @Override
        public String getProp() {
            return "prop";
        }

        @Override
        @GraphQLField
        public String method() {
            return "method";
        }
    }

    @Introspected
    public interface OnceRecord {
        @GraphQLField
        @Secured("MEMBER")
        String prop();
    }

    @GraphQLType(OnceRecord.class)
    @Secured("MEMBER")
    public record OnceRecordImpl(String prop) implements OnceRecord {
    }

    @Singleton
    @GraphQLRootResolver
    @Requires(property = "spec.name", value = "ModelRuleSpec")
    public static class OnceQueries {
        public OnceStated onceStated() {
            return new OnceStatedImpl();
        }

        public OnceRecord onceRecord() {
            return new OnceRecordImpl("prop");
        }
    }

    // a primitive stands for a type variable of the contract as its wrapper type does
    @Introspected
    public interface PrimitiveArgument<T> {
        @GraphQLField
        String method(T arg);
    }

    @GraphQLType(PrimitiveArgument.class)
    public static class PrimitiveArgumentImpl implements PrimitiveArgument<Integer> {
        @Override
        public String method(Integer arg) {
            return "method";
        }

        @GraphQLField
        @Secured("MEMBER")
        public String method(int arg) {
            return "method";
        }
    }

    @Singleton
    @GraphQLRootResolver
    @Requires(property = "spec.name", value = "ModelRuleSpec.primitiveArgument")
    public static class PrimitiveArgumentQueries {
        public PrimitiveArgument<Integer> model() {
            return new PrimitiveArgumentImpl();
        }
    }

    // the rule of the implementation class comes from its superclass, also for a method that it lists
    @Introspected
    public interface FromSuperclass {
        @GraphQLField
        @Secured("MEMBER")
        String prop();
    }

    @Secured("MODEL")
    public static class RuledBase {
    }

    @GraphQLType(FromSuperclass.class)
    public static class FromSuperclassImpl extends RuledBase implements FromSuperclass {
        @Override
        @GraphQLField
        public String prop() {
            return "prop";
        }
    }

    @Singleton
    @GraphQLRootResolver
    @Requires(property = "spec.name", value = "ModelRuleSpec.fromSuperclass")
    public static class FromSuperclassQueries {
        public FromSuperclass model() {
            return new FromSuperclassImpl();
        }
    }
}
