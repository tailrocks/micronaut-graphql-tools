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
package io.micronaut.graphql.tools.architecture

import com.tngtech.archunit.base.DescribedPredicate
import com.tngtech.archunit.core.domain.JavaClass
import com.tngtech.archunit.core.domain.JavaClasses
import com.tngtech.archunit.core.domain.JavaCodeUnit
import com.tngtech.archunit.core.domain.JavaField
import com.tngtech.archunit.core.domain.JavaMember
import com.tngtech.archunit.core.domain.JavaMethod
import com.tngtech.archunit.core.domain.JavaModifier
import com.tngtech.archunit.core.domain.JavaCodeUnitAccess
import com.tngtech.archunit.core.importer.ClassFileImporter
import com.tngtech.archunit.core.importer.ImportOption
import com.tngtech.archunit.lang.ArchCondition
import com.tngtech.archunit.lang.ConditionEvents
import com.tngtech.archunit.lang.SimpleConditionEvent
import spock.lang.Shared
import spock.lang.Specification

import java.nio.file.Paths

import static com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAPackage
import static com.tngtech.archunit.core.domain.JavaClass.Predicates.resideOutsideOfPackages
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses

/**
 * The bytecode of every published module that runs in an application (all but the build-tool modules: the processor, the code generator and the Gradle and Maven plugins) obeys five rules:
 * no reflection outside a short allowlist, no Jackson, no internal type in the signature of the public API, no dependency of a public package on an internal one, and one name for an extension point (the
 * `GraphQL` prefix). The accessor rule (one accessor style in the public types of every public package) covers every published module, build tools included. The rules
 * keep the library free of reflective reads, so its native image needs one reflection entry (the HTTP request body, see NativeReflectConfigSpec), and the public API free of types that can change in any release. A module that adds a rule of its own keeps it in a spec of that module.
 */
class ArchitectureRulesSpec extends Specification {

    static final String ROOT = 'io.micronaut.graphql.tools'
    static final String INTERNAL = 'io.micronaut.core.annotation.Internal'

    /** The modules that run in the compiler or the build, not in an application: they read classes by reflection and implement the internal SPI of the binding module. */
    static final List<String> BUILD_TOOL_PACKAGES = ['visitor', 'codegen', 'gradle', 'maven'].collect { "${ROOT}.${it}..".toString() }

    /** One class of each build-tool module: the shared rules must not read it. */
    static final List<String> BUILD_TOOL_CLASSES = ['io.micronaut.graphql.tools.visitor.GraphQLToolsVisitor', 'io.micronaut.graphql.tools.codegen.ModelInterfaces',
                                                    'io.micronaut.graphql.tools.gradle.CompileTimeWiring', 'io.micronaut.graphql.tools.maven.GenerateMojo']

    /**
     * One class of each module that runs in an application, so that the rules below cannot pass over an empty or a partial import.
     * The build-tool modules are in {@link #BUILD_TOOL_PACKAGES}.
     */
    static final Map<String, List<String>> RUNTIME_MODULE_CLASSES = [
            'library'      : ['io.micronaut.graphql.tools.internal.GraphQLFactory'],
            'binding'      : ['io.micronaut.graphql.tools.binding.BindingCode'],
            'client'       : ['io.micronaut.graphql.tools.client.GraphQLRequest', 'io.micronaut.graphql.tools.client.internal.serde.GraphQLCodec'],
            'security'     : ['io.micronaut.graphql.tools.security.GraphQLSecurity', 'io.micronaut.graphql.tools.security.internal.SecuredFieldDecorator'],
            'upload'       : ['io.micronaut.graphql.tools.upload.GraphQLUpload', 'io.micronaut.graphql.tools.upload.internal.GraphQLMultipartController'],
            'micrometer'   : ['io.micronaut.graphql.tools.micrometer.GraphQLMetrics', 'io.micronaut.graphql.tools.micrometer.internal.MicrometerObserver',
                              'io.micronaut.graphql.tools.micrometer.internal.MicrometerClientObserver'],
            'opentelemetry': ['io.micronaut.graphql.tools.opentelemetry.internal.RequestSpanObserver', 'io.micronaut.graphql.tools.opentelemetry.internal.FieldSpanDecorator',
                              'io.micronaut.graphql.tools.opentelemetry.internal.ClientSpanAttributesExtractor'],
            'scalars'      : ['io.micronaut.graphql.tools.scalars.StandardScalar', 'io.micronaut.graphql.tools.scalars.internal.StandardScalarsFactory'],
            'testing'      : ['io.micronaut.graphql.tools.testing.GraphQLTester', 'io.micronaut.graphql.tools.testing.internal.TestContextContributor'],
            'client-testing': ['io.micronaut.graphql.tools.client.testing.GraphQLStubServer', 'io.micronaut.graphql.tools.client.testing.GraphQLFixtures',
                               'io.micronaut.graphql.tools.client.testing.junit.GraphQLStubExtension'],
    ]

    /**
     * A class that still reads reflectively needs an entry here: the exact accesses it may make (owner.member), the reason and
     * the issue that removes it. Any other reflective access in that class fails the rule, and the list may only shrink: an
     * access that no longer happens fails the spec, so delete it with the fix.
     */
    static final Map<String, Map<String, Object>> REFLECTION_ALLOWLIST = [:]

    /** The members of java.lang.Class that look up user classes, members or annotations at run time. */
    static final Set<String> REFLECTIVE_CLASS_METHODS = [
            'forName', 'newInstance', 'getMethod', 'getMethods', 'getDeclaredMethod', 'getDeclaredMethods',
            'getField', 'getFields', 'getDeclaredField', 'getDeclaredFields', 'getConstructor', 'getConstructors',
            'getDeclaredConstructor', 'getDeclaredConstructors', 'getAnnotation', 'getAnnotations', 'isAnnotationPresent', 'getDeclaredAnnotation',
            'getDeclaredAnnotations', 'getAnnotationsByType', 'getDeclaredAnnotationsByType', 'getEnumConstants',
            'getRecordComponents', 'getClasses', 'getDeclaredClasses', 'getNestMembers', 'getNestHost', 'getPermittedSubclasses', 'getEnclosingMethod',
            'getEnclosingConstructor', 'getGenericSuperclass', 'getTypeParameters', 'getGenericInterfaces',
    ] as Set

    /** The names that mark an interface an application implements as an extension point. */
    static final List<String> EXTENSION_POINT_SUFFIXES = ['Customizer', 'Decorator', 'Contributor', 'Interceptor', 'Mapper', 'Hook']

    /**
     * Methods without a parameter that return a value but are not accessors of state: they run an action. A method that
     * implements a method of a type outside the library keeps the name of that type and is exempt as well. The method
     * {@code __typename} of {@code OtherType} is exempt too: it is the component that every generated result record has, so that the
     * records implement the marker. {@code cookieHeader} matches the cookies of a session against its endpoint at the moment of the
     * call, and {@code webSocket} binds a new client to the session (#1800).
     * {@code hasValue} asks whether an input value has one: {@code isPresent} counts an explicit {@code null}, and no bean property is meant.
     */
    static final String OTHER_TYPE = 'io.micronaut.graphql.tools.client.OtherType'

    static final Set<String> ACCESSOR_RULE_EXEMPT = ['hashCode', 'toString', 'build', 'render', 'execute', 'assertNoErrors', 'generate',
                                                      'cookieHeader', 'webSocket', 'hasValue'] as Set

    @Shared JavaClasses classes = new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importPackages(ROOT)

    @Shared JavaClasses publishedClasses = new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importPaths(System.getProperty('published.modules.classes').split(File.pathSeparator).collect { Paths.get(it) })

    @Shared JavaClasses runtimeClasses = publishedClasses.that(resideOutsideOfPackages(BUILD_TOOL_PACKAGES as String[]))

    void "the shared rules read the classes of every module that runs in an application and none of the build tools"() {
        given:
        def unreadRuntime = RUNTIME_MODULE_CLASSES.collectMany { module, names -> names.findAll { !runtimeClasses.contain(it) }.collect { "$module: $it" } }
        def missingBuildTool = BUILD_TOOL_CLASSES.findAll { !publishedClasses.contain(it) }
        def readBuildTool = BUILD_TOOL_CLASSES.findAll { runtimeClasses.contain(it) }

        expect:
        assert unreadRuntime.empty: "The shared rules do not read these classes of the modules that run in an application: ${unreadRuntime}"
        assert missingBuildTool.empty: "The published modules do not contain these build-tool classes: ${missingBuildTool}"
        assert readBuildTool.empty: "The shared rules read these build-tool classes: ${readBuildTool}"
        assert runtimeClasses.size() > classes.size(): "The shared rules read ${runtimeClasses.size()} classes, no more than the ${classes.size()} of the library and the binding module: the other modules that run in an application are not imported"
    }

    void "the classes of the library and the binding module are found"() {
        expect:
        classes.contain('io.micronaut.graphql.tools.internal.GraphQLFactory')
        classes.contain('io.micronaut.graphql.tools.binding.BindingCode')
        classes.size() > 200
    }

    void "the allowlist is empty and the resolvers registry reads no class annotation by reflection"() {
        expect:
        REFLECTION_ALLOWLIST.isEmpty()
        reflectiveAccesses(classes.get('io.micronaut.graphql.tools.internal.model.GraphQLResolversRegistry')).isEmpty()
    }

    void "no class reflects outside the allowlist"() {
        expect:
        noClasses().should(reflects(true))
                .because('reflection needs native-image metadata and is slower than the introspection the library is built on')
                .check(runtimeClasses)
    }

    void "the reflection rule fails on a class that reflects and names it"() {
        given:
        def fixture = new ClassFileImporter().importClasses(ReflectingFixture)
        def result = noClasses().should(reflects(false)).evaluate(fixture)

        expect:
        result.hasViolation()
        result.failureReport.details.any { it.contains('ReflectingFixture') && it.contains('getDeclaredAnnotation') }
    }

    void "the generated introspection exemption covers the Method return type of getTargetMethodByIndex and nothing else"() {
        given:
        def result = noClasses().should(reflects(false)).evaluate(new ClassFileImporter().importClasses(clazz))

        expect:
        result.hasViolation() == violates

        where:
        clazz                                                    | violates
        IntrospectionFixtures.GeneratedBean.Introspection        | false
        IntrospectionFixtures.ReflectingGenerated.Introspection  | true
        IntrospectionFixtures.Unmarked.Introspection             | true
    }

    void "every allowlisted access still happens, with a reason and an issue"() {
        given:
        def stale = REFLECTION_ALLOWLIST.collectMany { name, entry ->
            def seen = reflectiveAccesses(classes.get(name)).keySet()
            entry.accesses.findAll { !(it in seen) }.collect { "$name $it" }
        }

        expect:
        assert stale.empty: "No longer reflects, remove it from REFLECTION_ALLOWLIST: ${stale.toSorted()}"
        REFLECTION_ALLOWLIST.every { name, entry -> classes.contain(name) && !entry.accesses.empty && entry.reason =~ /#\d+/ }
    }

    void "no class depends on Jackson"() {
        expect:
        noClasses().should().dependOnClassesThat(resideInAPackage('com.fasterxml.jackson..'))
                .because('the library and its modules use Micronaut Serialization and bean introspection, never Jackson (#36, #684)')
                .check(runtimeClasses)
    }

    void "the public API exposes no internal type in a public or protected signature"() {
        expect:
        classes().that(publicApi()).should(exposeNoInternalType())
                .because('a public signature that names an @Internal type or a type of an internal package ties users to code that changes in any release')
                .check(runtimeClasses)
    }

    void "no class of a public package depends on a class of an internal package"() {
        expect:
        noClasses().that(inPublicPackage()).should(dependOnInternalPackage())
                .because('a public type that reaches into an internal package ties the API to code that changes in any release')
                .check(runtimeClasses)
    }

    void "the internal package rule fails on a class that depends on one and names it"() {
        given:
        def result = noClasses().that(DescribedPredicate.describe('any class', { JavaClass c -> true }))
                .should(dependOnInternalPackage()).evaluate(classes)

        expect:
        result.hasViolation()
        result.failureReport.details.any { it.contains('io.micronaut.graphql.tools.internal') }
    }

    void "every public extension point interface starts with GraphQL"() {
        given:
        def extensionPoints = runtimeClasses.findAll { isExtensionPoint(it) }

        expect:
        extensionPoints.size() >= 7
        extensionPoints.any { it.packageName.startsWith('io.micronaut.graphql.tools.security') }
        extensionPoints.every { it.simpleName.startsWith('GraphQL') }
    }

    void "the extension point rule picks a hook and leaves out a marker interface"() {
        given:
        def found = new ClassFileImporter().importClasses(ExampleHook, MarkerHook, PlainRunner)

        expect:
        found.findAll { isExtensionPoint(it) }*.simpleName == ['ExampleHook']
    }

    interface ExampleHook {
        void onEvent()
    }

    interface MarkerHook {
    }

    interface PlainRunner {
        void run()
    }

    /** A public interface of a public package with an abstract method that an application implements: the suffix or the package says so. */
    static boolean isExtensionPoint(JavaClass c) {
        c.interface && c.modifiers.contains(JavaModifier.PUBLIC) && !c.packageName.contains('.internal') &&
                c.methods.any { it.modifiers.contains(JavaModifier.ABSTRACT) } &&
                (c.packageName == 'io.micronaut.graphql.tools.customizer' ||
                        EXTENSION_POINT_SUFFIXES.any { c.simpleName.endsWith(it) })
    }

    void "no public class, interface or enum of a published module declares a record-style accessor"() {
        expect:
        classes().that(publicApi()).and(DescribedPredicate.describe('not a record or an annotation', { JavaClass c ->
            !c.record && !c.annotation
        })).should(declareNoRecordStyleAccessor())
                .because('a public interface, class or enum names its accessors getX and isX; only a record, which is the immutable data carrier, uses the component name (BC-44, BC-52, BC-53)')
                .check(publishedClasses)
    }

    void "the accessor rule fails on a class with a record-style accessor and names it"() {
        given:
        def result = classes().should(declareNoRecordStyleAccessor()).evaluate(new ClassFileImporter().importClasses(RecordStyleFixture))

        expect:
        result.hasViolation()
        result.failureReport.details.any { it.contains('RecordStyleFixture.payload') }
    }

    static class RecordStyleFixture {
        String payload() { 'x' }
        String getName() { 'x' }
    }

    /** The reflective accesses of a class: the key (owner.member or the type used) with a message for each. */
    private static Map<String, List<String>> reflectiveAccesses(JavaClass item) {
        Map<String, List<String>> found = [:].withDefault { [] }
        (item.methodCallsFromSelf + item.methodReferencesFromSelf).each { JavaCodeUnitAccess call ->
            String owner = call.target.owner.name
            boolean lookup = owner == 'java.lang.Class' && REFLECTIVE_CLASS_METHODS.contains(call.target.name)
            boolean accessible = call.target.owner.isAssignableTo('java.lang.reflect.AccessibleObject') &&
                    (call.target.name == 'setAccessible' || call.target.name == 'trySetAccessible')
            if (lookup || accessible) {
                found["${owner}.${call.target.name}".toString()] << "${item.name} calls ${owner}.${call.target.name} (${call.sourceCodeLocation})".toString()
            }
        }
        item.directDependenciesFromSelf.each { dependency ->
            String target = dependency.targetClass.name
            boolean reflect = dependency.targetClass.packageName == 'java.lang.reflect' && target != 'java.lang.reflect.Modifier'
            boolean invoke = dependency.targetClass.packageName == 'java.lang.invoke'
            if (reflect || invoke) {
                found[target] << "${item.name} uses ${target} (${dependency.description})".toString()
            }
        }
        found
    }

    private static ArchCondition<JavaClass> reflects(boolean applyAllowlist = false) {
        new ArchCondition<JavaClass>('reflect (java.lang.Class lookups, java.lang.reflect other than Modifier, java.lang.invoke)') {
            @Override
            void check(JavaClass item, ConditionEvents events) {
                // the dispatch class that Micronaut generates for the executable methods of a bean (here the WebSocket handler's
                // @OnMessage): it names java.lang.reflect.Method in a signature and calls nothing reflectively
                if (item.name.contains('\$Definition\$Exec')) {
                    return
                }
                Collection<String> approved = applyAllowlist ? (REFLECTION_ALLOWLIST[item.name]?.accesses ?: []) : []
                reflectiveAccesses(item).each { key, messages ->
                    if (!(key in approved)) {
                        messages.findAll { !generatedMethodLookup(item, key, it) }.each { events.add(SimpleConditionEvent.satisfied(item, it)) }
                    }
                }
            }
        }
    }

    /**
     * The one dependency that the rule lets a generated introspection have: every class that Micronaut generates for an introspected bean
     * (annotated {@code io.micronaut.core.annotation.Generated}, named {@code $...$Introspection}) declares {@code getTargetMethodByIndex} with a
     * {@code java.lang.reflect.Method} return type. The method reaches {@code ReflectionUtils.getRequiredMethod} lazily, and no mapper calls it on
     * the normal path. Any other use of reflection in such a class (a Field, setAccessible, Class.forName, another use of Method) is still flagged.
     */
    private static boolean generatedMethodLookup(JavaClass item, String key, String message) {
        item.name.endsWith('\$Introspection') && item.isAnnotatedWith('io.micronaut.core.annotation.Generated') &&
                key == 'java.lang.reflect.Method' && message.contains('getTargetMethodByIndex') && message.contains('has return type')
    }

    /** A public annotation names its internal condition class in @Requires(condition), as the Micronaut annotations do. */
    private static boolean bindingOfAnnotation(JavaClass origin, JavaClass target) {
        // an annotation names the class that it binds: a condition of @Requires, or the introduction advice of @Type
        origin.annotation && (target.isAssignableTo('io.micronaut.context.condition.Condition') || target.isAssignableTo('io.micronaut.aop.Interceptor'))
    }

    private static ArchCondition<JavaClass> declareNoRecordStyleAccessor() {
        new ArchCondition<JavaClass>('declare no public method without parameters that returns a value under a name that is not getX or isX') {
            @Override
            void check(JavaClass item, ConditionEvents events) {
                item.methods.findAll { JavaMethod m ->
                    m.modifiers.contains(JavaModifier.PUBLIC) && !m.modifiers.contains(JavaModifier.STATIC) &&
                            !m.modifiers.contains(JavaModifier.SYNTHETIC) && !m.modifiers.contains(JavaModifier.BRIDGE) &&
                            m.parameters.empty && m.rawReturnType.name != 'void' && !(m.name in ACCESSOR_RULE_EXEMPT) && !markerAccessor(item, m) &&
                            !(m.name =~ /^(get|is)[A-Z]/) && !(m.name =~ /^(to|as|new|decorates)[A-Z]/) && !overridesForeignMethod(item, m)
                }.each { JavaMethod m ->
                    events.add(SimpleConditionEvent.violated(m, "${m.fullName} is a record-style accessor in a class or interface"))
                }
            }
        }
    }

    private static boolean markerAccessor(JavaClass owner, JavaMethod method) {
        owner.name == OTHER_TYPE && method.name == '__typename'
    }

    private static boolean overridesForeignMethod(JavaClass owner, JavaMethod method) {
        (owner.allRawSuperclasses + owner.allRawInterfaces).any { JavaClass type ->
            !type.packageName.startsWith(ROOT) && type.methods.any {
                it.name == method.name && it.parameters.empty && !it.modifiers.contains(JavaModifier.STATIC) &&
                        !it.modifiers.contains(JavaModifier.PRIVATE) && it.rawReturnType.name == method.rawReturnType.name
            }
        }
    }

    private static DescribedPredicate<JavaClass> inPublicPackage() {
        DescribedPredicate.describe('classes of a public package: not in an internal package, not annotated @Internal', { JavaClass c ->
            !generated(c) && !internalChain(c)
        })
    }

    private static ArchCondition<JavaClass> dependOnInternalPackage() {
        new ArchCondition<JavaClass>('depend on a class of an internal package') {
            @Override
            void check(JavaClass item, ConditionEvents events) {
                item.directDependenciesFromSelf.findAll {
                    ('internal' in it.targetClass.packageName.split('\\.').toList()) && !bindingOfAnnotation(item, it.targetClass) &&
                            !builderFactory(item, it.targetClass) && !testerInvocationData(item, it.targetClass)
                }.each { events.add(SimpleConditionEvent.satisfied(item, it.description)) }
            }
        }
    }

    private static boolean builderFactory(JavaClass owner, JavaClass target) {
        owner.name == 'io.micronaut.graphql.tools.client.GraphQLHttpClient' &&
                target.name == 'io.micronaut.graphql.tools.client.internal.DefaultGraphQLHttpClientBuilder'
    }

    /** The tester builds the invocation data of a request with extensions as the transport does; the data type is the only carrier the invocation reads them from. */
    private static boolean testerInvocationData(JavaClass owner, JavaClass target) {
        owner.name == 'io.micronaut.graphql.tools.testing.GraphQLTester' &&
                target.name == 'io.micronaut.graphql.tools.internal.http.ExtensionsInvocationData'
    }

    private static DescribedPredicate<JavaClass> publicApi() {
        DescribedPredicate.describe('public API classes: public, not @Internal, not generated, not in an internal package', { JavaClass c ->
            visible(c) && !generated(c) && !internalChain(c)
        })
    }

    private static boolean visible(JavaClass c) {
        c.enclosingClass.present
                ? (c.modifiers.contains(JavaModifier.PUBLIC) || c.modifiers.contains(JavaModifier.PROTECTED)) && visible(c.enclosingClass.get())
                : c.modifiers.contains(JavaModifier.PUBLIC)
    }

    private static boolean internalChain(JavaClass c) {
        isInternal(c) || (c.enclosingClass.present && internalChain(c.enclosingClass.get()))
    }

    private static List<JavaClass> classLiterals(Object value) {
        if (value instanceof JavaClass) {
            return [(JavaClass) value]
        }
        if (value instanceof Object[]) {
            return ((Object[]) value).toList().collectMany { classLiterals(it) }
        }
        []
    }

    private static boolean generated(JavaClass c) {
        c.name.substring(c.packageName.length() + (c.packageName.empty ? 0 : 1)).startsWith('$')
    }

    private static boolean isInternal(JavaClass c) {
        if (c != null && c.array) {
            return isInternal(c.baseComponentType)
        }
        c != null && (c.isAnnotatedWith(INTERNAL) || ('internal' in c.packageName.split('\\.').toList()))
    }

    private static ArchCondition<JavaClass> exposeNoInternalType() {
        new ArchCondition<JavaClass>('expose no internal type in a public or protected signature') {
            @Override
            void check(JavaClass item, ConditionEvents events) {
                (item.superclass.map { [it] }.orElse([]) + item.interfaces + item.typeParameters).collectMany { it.allInvolvedRawTypes }
                        .plus((Collection<JavaClass>) item.permittedSubclasses.orElse([])).findAll { isInternal(it) }.each { JavaClass t ->
                    events.add(SimpleConditionEvent.violated(item, "${item.name} declares the internal type ${t.name}"))
                }
                List<JavaMember> members = []
                members.addAll(item.fields)
                members.addAll(item.methods)
                members.addAll(item.constructors)
                members.findAll { m -> m.modifiers.any { it.name() in ['PUBLIC', 'PROTECTED'] } && !m.isAnnotatedWith(INTERNAL) }.each { JavaMember m ->
                    Set<JavaClass> types = m instanceof JavaField ? m.type.allInvolvedRawTypes : (((JavaCodeUnit) m).allInvolvedRawTypes + ((JavaCodeUnit) m).throwsClause.types.collectMany { it.allInvolvedRawTypes })
                    if (m instanceof JavaMethod) {
                        m.defaultValue.ifPresent { types.addAll(classLiterals(it)) }
                    }
                    types.findAll { isInternal(it) }.each { JavaClass t ->
                        events.add(SimpleConditionEvent.violated(m, "${m.fullName} exposes the internal type ${t.name}"))
                    }
                }
            }
        }
    }
}
