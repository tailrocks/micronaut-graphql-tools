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
package example.library

import example.guard.ClassSecuredQuery
import example.guard.IntroAdminQuery
import example.guard.NearestAdminQuery
import example.guard.RootAdminQuery
import example.guard.StrictSecuredQuery
import example.guard.SuppressedAdminQuery
import example.guard.UnionAdminQuery
import example.guard.ViaBaseQuery
import example.guard.ViaDeepBaseQuery
import example.guard.ViaPlainBaseQuery
import graphql.GraphQL
import graphql.schema.GraphQLSchema
import io.micronaut.context.ApplicationContext
import io.micronaut.security.annotation.Secured
import io.micronaut.security.rules.SecurityRule
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

// The guard of a suspend root resolver method that implements a generated contract holds under the selected processor (#1219).
class SecuredSuspendRootTest {

    @Test
    fun anAnonymousRequestForASecuredSuspendRootFieldIsRejected() = assertRejected("rootAdmin")

    // The implementation class carries JvmSuppressWildcards, so its Continuation parameter is not the one of the contract stub under kapt
    @Test
    fun anAnonymousRequestForASuspendRootFieldOfAnImplementationWithSuppressedWildcardsIsRejected() = assertRejected("suppressedAdmin")

    // The implementation is inherited from a base class that carries JvmSuppressWildcards: the executable method of the bean is the one of the base
    @Test
    fun anAnonymousRequestForASuspendRootFieldImplementedByASuppressedBaseClassIsRejected() = assertRejected("viaBase")

    @Test
    fun anAnonymousRequestForASuspendRootFieldImplementedByAPlainBaseClassIsRejected() = assertRejected("viaPlainBase")

    @Test
    fun anAnonymousRequestForASuspendRootFieldImplementedBySeveralLevelsOfBaseClassesIsRejected() = assertRejected("viaDeepBase")

    @Test
    fun anAnonymousRequestForAFieldWhoseImplementationHasAStricterGuardIsRejected() = assertRejected("strictSecured")

    // What the security module reads is the Secured values of the executable method. The expectations are what KSP writes, and the suite
    // runs with either processor, so that kapt must give the same values, never fewer. A class-level IS_AUTHENTICATED is no reason to
    // lose the ADMIN of the contract: the values are the union that KSP gives.
    @Test
    fun theGuardValuesOfAnImplementationWithAClassLevelGuardAreThoseOfKsp() =
        assertGuard(ClassSecuredQuery::class.java, "classSecured", "ADMIN", SecurityRule.IS_AUTHENTICATED)

    @Test
    fun theGuardValuesOfAnImplementationWithASuppressedBaseClassAreThoseOfKsp() = assertGuard(ViaBaseQuery::class.java, "viaBase", "ADMIN")

    @Test
    fun theGuardValuesOfAnImplementationWithAPlainBaseClassAreThoseOfKsp() = assertGuard(ViaPlainBaseQuery::class.java, "viaPlainBase", "ADMIN")

    @Test
    fun theGuardValuesOfAnImplementationWithSeveralLevelsOfBaseClassesAreThoseOfKsp() =
        assertGuard(ViaDeepBaseQuery::class.java, "viaDeepBase", "ADMIN")

    @Test
    fun theGuardValuesOfAnImplementationWithAMethodLevelGuardAreItsOwn() = assertGuard(StrictSecuredQuery::class.java, "strictSecured", "SUPER")

    @Test
    fun theGuardValuesOfAMethodThatTwoContractsGuardAlikeAreThoseOfKsp() = assertGuard(UnionAdminQuery::class.java, "unionAdmin", "ADMIN")

    // The advised method of an introduction interface is its abstract redeclaration, which the guard of the contract must reach as well
    @Test
    fun anAnonymousRequestForASuspendRootFieldOfAnIntroductionInterfaceWithSuppressedWildcardsIsRejected() = assertRejected("introAdmin")

    @Test
    fun theGuardValuesOfAnIntroductionInterfaceWithSuppressedWildcardsAreThoseOfKsp() =
        assertGuard(IntroAdminQuery::class.java, "introAdmin", "ADMIN")

    // The contract that extends the generated one redeclares the method with its own guard: the nearest guard wins, not a union or a conflict
    @Test
    fun theGuardValuesOfAMethodThatANearerContractRedeclaresAreThoseOfTheNearestContract() =
        assertGuard(NearestAdminQuery::class.java, "nearestAdmin", "SUB")

    @Test
    fun theGuardValuesOfTheEarlierCasesAreThoseOfKsp() {
        assertGuard(RootAdminQuery::class.java, "rootAdmin", "ADMIN")
        assertGuard(SuppressedAdminQuery::class.java, "suppressedAdmin", "ADMIN")
    }

    private fun assertGuard(bean: Class<*>, method: String, vararg expected: String) {
        ApplicationContext.run().use { context ->
            assertEquals(expected.toList().sorted(), securedValues(context, bean, method))
        }
    }

    private fun securedValues(context: ApplicationContext, bean: Class<*>, method: String): List<String> {
        @Suppress("UNCHECKED_CAST")
        val definition = context.getBeanDefinition(bean as Class<Any>)
        val executable = definition.executableMethods.first { it.methodName == method }
        return executable.annotationMetadata.stringValues(Secured::class.java).sorted()
    }

    private fun assertRejected(field: String) {
        ApplicationContext.run().use { context ->
            val graphQL = GraphQL.newGraphQL(context.getBean(GraphQLSchema::class.java)).build()
            val result = graphQL.execute("{ $field }")
            assertNull(result.getData<Map<String, Any?>>()?.get(field))
            assertEquals(listOf("UNAUTHENTICATED"), result.errors.map { it.extensions?.get("code") })
        }
    }
}
