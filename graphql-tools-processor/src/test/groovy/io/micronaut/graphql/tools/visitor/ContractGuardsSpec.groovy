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
package io.micronaut.graphql.tools.visitor

import spock.lang.Specification

/**
 * The {@code @Secured} of a contract method reaches the executable method that implements it, whichever class declares that method, and
 * a guard that cannot be attached stops the compilation. The cases of a kapt stub that makes the compiler miss the match are in the
 * Kotlin suite of the generated code; this is the part that does not depend on the language.
 */
class ContractGuardsSpec extends Specification {

    static final String SECURED = 'package io.micronaut.security.annotation; import java.lang.annotation.*; ' +
            '@Retention(RetentionPolicy.RUNTIME) public @interface Secured { String[] value(); }'

    static final String ROOT = '@jakarta.inject.Singleton @io.micronaut.graphql.tools.annotation.GraphQLRootResolver'

    private static VisitorCompilation compilation() {
        return new VisitorCompilation()
                .option(ProcessorOptions.CHECKS, 'false')
                .source('io.micronaut.security.annotation.Secured', SECURED)
                .source('res.Contract', 'package res; public interface Contract { @io.micronaut.security.annotation.Secured("ADMIN") String f(); }')
    }

    def "the guard of the contract is on the method of the class that implements it"() {
        when:
        def result = compilation()
                .source('res.Direct', "package res; ${ROOT} public class Direct implements Contract { public String f() { return \"\"; } }")
                .compile()

        then:
        result.success
        guard(result, 'res.Direct') == ['ADMIN']
    }

    def "the guard of the contract is on the inherited method that implements it, through several levels"() {
        when:
        def result = compilation()
                .source('res.Base', 'package res; public abstract class Base implements Contract { public String f() { return ""; } }')
                .source('res.Middle', 'package res; public abstract class Middle extends Base { }')
                .source('res.Inherited', "package res; ${ROOT} public class Inherited extends Middle { }")
                .compile()

        then:
        result.success
        guard(result, 'res.Inherited') == ['ADMIN']
    }

    def "a guard on the implementing method is the guard of the method"() {
        when:
        def result = compilation()
                .source('res.Own', "package res; ${ROOT} public class Own implements Contract { @io.micronaut.security.annotation.Secured(\"SUPER\") public String f() { return \"\"; } }")
                .compile()

        then:
        result.success
        guard(result, 'res.Own') == ['SUPER']
    }

    def "the guard of a generic contract is on the method that implements it"() {
        when:
        def result = compilation()
                .source('res.Generic', 'package res; public interface Generic<T> { @io.micronaut.security.annotation.Secured("ADMIN") String g(T value); }')
                .source('res.Typed', "package res; ${ROOT} public class Typed implements Generic<String> { public String g(String value) { return value; } }")
                .compile()

        then:
        result.success
        guard(result, 'res.Typed', 'g') == ['ADMIN']
    }

    def "an overload with a scalar parameter does not take the guard of the overload with an array parameter"() {
        when:
        def result = compilation()
                .source('res.Overloaded', 'package res; public interface Overloaded { @io.micronaut.security.annotation.Secured("ADMIN") String lookup(String[] terms); String lookup(String term); }')
                .source('res.Both', "package res; ${ROOT} public class Both implements Overloaded { public String lookup(String[] terms) { return \"\"; } public String lookup(String term) { return term; } }")
                .compile()

        then:
        result.success
        guard(result, 'res.Both', 'lookup', '[Ljava.lang.String;') == ['ADMIN']
        guard(result, 'res.Both', 'lookup', 'java.lang.String') == []
    }

    def "a guarded contract method that nothing implements fails the compilation, with the checks off"() {
        when:
        def result = compilation()
                .source('res.Missing', "package res; ${ROOT} public class Missing implements Contract { }")
                .compile()

        then:
        !result.success
        result.errors.any {
            it.contains('[graphql-tools] The contract method res.Contract#f of res.Missing is guarded with @Secured, but the processor found no method')
        }
    }

    def "an @Introduction interface that extends a guarded contract compiles, and the advised method keeps the guard"() {
        when:
        def result = compilation()
                .source('res.Answering', 'package res; import java.lang.annotation.*; @io.micronaut.aop.Introduction @Retention(RetentionPolicy.RUNTIME) public @interface Answering { }')
                .source('res.Intro', "package res; ${ROOT} @Answering public interface Intro extends Contract { }")
                .compile()

        then:
        result.success
        guard(result, 'res.Intro') == ['ADMIN']
    }

    def "an @Introduction interface that redeclares a guarded contract method keeps the guard on the redeclaration"() {
        when:
        def result = compilation()
                .source('res.Answering', 'package res; import java.lang.annotation.*; @io.micronaut.aop.Introduction @Retention(RetentionPolicy.RUNTIME) public @interface Answering { }')
                .source('res.Intro', "package res; ${ROOT} @Answering public interface Intro extends Contract { String f(); }")
                .compile()

        then:
        result.success
        guard(result, 'res.Intro') == ['ADMIN']
    }

    def "two contracts that guard the same method differently fail the compilation, whatever the order"() {
        when:
        def result = compilation()
                .source('res.Other', 'package res; public interface Other { @io.micronaut.security.annotation.Secured("USER") String f(); }')
                .source('res.Both', "package res; ${ROOT} public class Both implements ${contracts} { public String f() { return \"\"; } }")
                .compile()

        then:
        !result.success
        result.errors.any {
            it.contains('are implemented by one method and guarded with different @Secured values') && it.contains('res.Both')
        }

        where:
        contracts << ['Other, Contract', 'Contract, Other']
    }

    def "an @Introduction interface that inherits two differently guarded contracts without redeclaring the method fails the compilation, whatever the order"() {
        when:
        def result = compilation()
                .source('res.Answering', 'package res; import java.lang.annotation.*; @io.micronaut.aop.Introduction @Retention(RetentionPolicy.RUNTIME) public @interface Answering { }')
                .source('res.Other', 'package res; public interface Other { @io.micronaut.security.annotation.Secured("USER") String f(); }')
                .source('res.Intro', "package res; ${ROOT} @Answering public interface Intro extends ${contracts} { }")
                .compile()

        then:
        !result.success
        result.errors.any {
            it.contains('are implemented by one method and guarded with different @Secured values') && it.contains('res.Intro')
        }

        where:
        contracts << ['Other, Contract', 'Contract, Other']
    }

    def "an @Introduction interface that redeclares the method with its own guard over two differently guarded contracts keeps its own guard, whatever the order"() {
        when:
        def result = compilation()
                .source('res.Answering', 'package res; import java.lang.annotation.*; @io.micronaut.aop.Introduction @Retention(RetentionPolicy.RUNTIME) public @interface Answering { }')
                .source('res.Other', 'package res; public interface Other { @io.micronaut.security.annotation.Secured("USER") String f(); }')
                .source('res.Intro', "package res; ${ROOT} @Answering public interface Intro extends ${contracts} { @io.micronaut.security.annotation.Secured(\"SUPER\") String f(); }")
                .compile()

        then:
        result.success
        guard(result, 'res.Intro') == ['SUPER']

        where:
        contracts << ['Other, Contract', 'Contract, Other']
    }

    def "an @Introduction interface that redeclares the method without a guard over two differently guarded contracts fails the compilation, whatever the order"() {
        when:
        def result = compilation()
                .source('res.Answering', 'package res; import java.lang.annotation.*; @io.micronaut.aop.Introduction @Retention(RetentionPolicy.RUNTIME) public @interface Answering { }')
                .source('res.Other', 'package res; public interface Other { @io.micronaut.security.annotation.Secured("USER") String f(); }')
                .source('res.Intro', "package res; ${ROOT} @Answering public interface Intro extends ${contracts} { String f(); }")
                .compile()

        then:
        !result.success
        result.errors.any {
            it.contains('are implemented by one method and guarded with different @Secured values') && it.contains('res.Intro')
        }

        where:
        contracts << ['Other, Contract', 'Contract, Other']
    }

    def "an @Introduction interface that inherits an unguarded contract and a guarded one keeps the guard, whatever the order"() {
        when:
        def result = compilation()
                .source('res.Answering', 'package res; import java.lang.annotation.*; @io.micronaut.aop.Introduction @Retention(RetentionPolicy.RUNTIME) public @interface Answering { }')
                .source('res.Plain', 'package res; public interface Plain { String f(); }')
                .source('res.Intro', "package res; ${ROOT} @Answering public interface Intro extends ${contracts} { }")
                .compile()

        then:
        result.success
        guard(result, 'res.Intro') == ['ADMIN']

        where:
        contracts << ['Plain, Contract', 'Contract, Plain']
    }

    def "an @Introduction interface that inherits a contract chain without redeclaring the method keeps the nearest guard"() {
        when:
        def result = compilation()
                .source('res.Answering', 'package res; import java.lang.annotation.*; @io.micronaut.aop.Introduction @Retention(RetentionPolicy.RUNTIME) public @interface Answering { }')
                .source('res.Sub', 'package res; public interface Sub extends Contract { @io.micronaut.security.annotation.Secured("SUB") String f(); }')
                .source('res.Intro', "package res; ${ROOT} @Answering public interface Intro extends ${contracts} { }")
                .compile()

        then:
        result.success

        where:
        contracts << ['Sub, Contract', 'Contract, Sub']
    }

    def "the guard of the nearest contract wins over the guard of the contract it extends"() {
        when:
        def result = compilation()
                .source('res.Sub', 'package res; public interface Sub extends Contract { @io.micronaut.security.annotation.Secured("SUB") String f(); }')
                .source('res.Chain', "package res; ${ROOT} public class Chain implements ${contracts} { public String f() { return \"\"; } }")
                .compile()

        then:
        result.success
        guard(result, 'res.Chain') == ['SUB']

        where:
        contracts << ['Sub', 'Sub, Contract', 'Contract, Sub']
    }

    def "two contracts that guard the same method alike give the method that guard"() {
        when:
        def result = compilation()
                .source('res.Same', 'package res; public interface Same { @io.micronaut.security.annotation.Secured("ADMIN") String f(); }')
                .source('res.Both', "package res; ${ROOT} public class Both implements Same, Contract { public String f() { return \"\"; } }")
                .compile()

        then:
        result.success
        guard(result, 'res.Both') == ['ADMIN']
    }

    def "a guard on the implementing method is not widened by two contracts"() {
        when:
        def result = compilation()
                .source('res.Other', 'package res; public interface Other { @io.micronaut.security.annotation.Secured("USER") String f(); }')
                .source('res.Own', "package res; ${ROOT} public class Own implements Other, Contract { @io.micronaut.security.annotation.Secured(\"SUPER\") public String f() { return \"\"; } }")
                .compile()

        then:
        result.success
        guard(result, 'res.Own') == ['SUPER']
    }

    def "sibling beans that inherit one method keep the guard of their own contract, whatever the order"() {
        when:
        def result = compilation()
                .source('res.Other', 'package res; public interface Other { @io.micronaut.security.annotation.Secured("USER") String f(); }')
                .source('res.Shared', 'package res; public abstract class Shared { public String f() { return ""; } }')
                .source('res.AFirst', "package res; ${ROOT} public class AFirst extends Shared implements ${firstContract} { }")
                .source('res.BSecond', "package res; ${ROOT} public class BSecond extends Shared implements ${secondContract} { }")
                .compile()

        then:
        result.success
        guard(result, 'res.AFirst') == firstRoles
        guard(result, 'res.BSecond') == secondRoles

        where:
        firstContract | secondContract | firstRoles | secondRoles
        'Contract'    | 'Other'        | ['ADMIN']  | ['USER']
        'Other'       | 'Contract'     | ['USER']   | ['ADMIN']
    }

    def "sibling beans that inherit one method and implement the same guarded contract compile"() {
        when:
        def result = compilation()
                .source('res.Shared', 'package res; public abstract class Shared { public String f() { return ""; } }')
                .source('res.AFirst', "package res; ${ROOT} public class AFirst extends Shared implements Contract { }")
                .source('res.BSecond', "package res; ${ROOT} public class BSecond extends Shared implements Contract { }")
                .compile()

        then:
        result.success
        guard(result, 'res.AFirst') == ['ADMIN']
        guard(result, 'res.BSecond') == ['ADMIN']
    }

    def "a subclass bean that adds a differently guarded contract to a guarded inherited method fails the compilation, whatever the names"() {
        when:
        def result = compilation()
                .source('res.Other', 'package res; public interface Other { @io.micronaut.security.annotation.Secured("USER") String f(); }')
                .source("res.${parent}", "package res; ${ROOT} public class ${parent} implements Contract { public String f() { return \"\"; } }")
                .source("res.${child}", "package res; ${ROOT} public class ${child} extends ${parent} implements Other { }")
                .compile()

        then:
        !result.success
        result.errors.any { it.contains('guarded with different @Secured values') && it.contains("res.${child}") }

        where:
        parent | child
        'AAA'  | 'BBB'
        'ZZZ'  | 'YYY'
    }

    def "a guarded private interface method is no contract: it neither fails the compilation nor lends its guard to a class method"() {
        when:
        def result = compilation()
                .source('res.WithHelper', 'package res; public interface WithHelper { @io.micronaut.security.annotation.Secured("ADMIN") String f(); @io.micronaut.security.annotation.Secured("NOBODY") private String h() { return ""; } }')
                .source('res.Helped', "package res; ${ROOT} public class Helped implements WithHelper { public String f() { return \"\"; } public String h() { return \"\"; } }")
                .compile()

        then:
        result.success
        guard(result, 'res.Helped') == ['ADMIN']
        guard(result, 'res.Helped', 'h') == []
    }

    private static List<String> guard(VisitorCompilation.Result result, String type, String method = 'f', String parameter = null) {
        def urls = [result.classOutput.toURI().toURL()]
        System.getProperty('java.class.path').split(File.pathSeparator).each { urls.add(new File(it).toURI().toURL()) }
        def loader = new URLClassLoader(urls as URL[], ClassLoader.platformClassLoader)
        def thread = Thread.currentThread()
        def previous = thread.contextClassLoader
        try {
            thread.contextClassLoader = loader
            return (List<String>) loader.loadClass(ContractGuardsReader.name).getMethod('read', String, String, String).invoke(null, type, method, parameter)
        } finally {
            thread.contextClassLoader = previous
            loader.close()
        }
    }
}
