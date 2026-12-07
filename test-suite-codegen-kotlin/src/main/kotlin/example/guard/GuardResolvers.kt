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
package example.guard

import example.guard.resolver.ClassSecuredQueryResolver
import example.guard.resolver.IntroAdminQueryResolver
import example.guard.resolver.NearestAdminQueryResolver
import example.guard.resolver.RootAdminQueryResolver
import example.guard.resolver.StrictSecuredQueryResolver
import example.guard.resolver.SuppressedAdminQueryResolver
import example.guard.resolver.UnionAdminQueryResolver
import example.guard.resolver.ViaBaseQueryResolver
import example.guard.resolver.ViaDeepBaseQueryResolver
import example.guard.resolver.ViaPlainBaseQueryResolver
import io.micronaut.aop.Introduction
import io.micronaut.aop.InterceptorBean
import io.micronaut.aop.MethodInterceptor
import io.micronaut.aop.MethodInvocationContext
import io.micronaut.security.annotation.Secured
import io.micronaut.security.rules.SecurityRule
import jakarta.inject.Singleton

// Implements a generated contract whose method carries a Secured annotation: the guard is read from the contract, as for any resolver

@Singleton
class RootAdminQuery : RootAdminQueryResolver {
    override suspend fun rootAdmin(): String = "root-admin"
}

// A class-level JvmSuppressWildcards changes the Continuation parameter that the kapt stub of its suspend method has; the guard still holds

@Singleton
@JvmSuppressWildcards
class SuppressedAdminQuery : SuppressedAdminQueryResolver {
    override suspend fun suppressedAdmin(): String = "suppressed-admin"
}

// A class-level Secured on the implementation is not a guard of the method: the guard of the contract still reaches it

@Singleton
@JvmSuppressWildcards
@Secured(SecurityRule.IS_AUTHENTICATED)
class ClassSecuredQuery : ClassSecuredQueryResolver {
    override suspend fun classSecured(): String = "class-secured"
}

// A Secured of the method itself replaces the one of the contract, whichever processor reads it

@Singleton
@JvmSuppressWildcards
class StrictSecuredQuery : StrictSecuredQueryResolver {
    @Secured("SUPER")
    override suspend fun strictSecured(): String = "strict-secured"
}

// The implementation is inherited from a base class: the executable method of the bean is the one of the base

@JvmSuppressWildcards
abstract class ViaBaseBase : ViaBaseQueryResolver {
    override suspend fun viaBase(): String = "via-base"
}

@Singleton
class ViaBaseQuery : ViaBaseBase()

abstract class ViaPlainBaseBase : ViaPlainBaseQueryResolver {
    override suspend fun viaPlainBase(): String = "via-plain-base"
}

@Singleton
class ViaPlainBaseQuery : ViaPlainBaseBase()

@JvmSuppressWildcards
abstract class ViaDeepBaseRoot : ViaDeepBaseQueryResolver {
    override suspend fun viaDeepBase(): String = "via-deep-base"
}

abstract class ViaDeepBaseMiddle : ViaDeepBaseRoot()

@Singleton
class ViaDeepBaseQuery : ViaDeepBaseMiddle()

// A second contract declares the same method with the same guard: the method has that guard, whichever processor reads it

interface AdminGuarded {
    @Secured("ADMIN")
    suspend fun unionAdmin(): String
}

@Singleton
class UnionAdminQuery : UnionAdminQueryResolver, AdminGuarded {
    override suspend fun unionAdmin(): String = "union-admin"
}

// An @Introduction interface redeclares the suspend method of a generated contract under JvmSuppressWildcards: the advised method is the
// abstract redeclaration, whose Continuation parameter is not the one of the contract stub under kapt

@Introduction
@Retention(AnnotationRetention.RUNTIME)
annotation class GuardIntroduced

@Singleton
@InterceptorBean(GuardIntroduced::class)
class GuardIntroducedInterceptor : MethodInterceptor<Any, Any> {
    override fun intercept(context: MethodInvocationContext<Any, Any>): Any = "intro-admin"
}

@Singleton
@GuardIntroduced
@JvmSuppressWildcards
interface IntroAdminQuery : IntroAdminQueryResolver {
    override suspend fun introAdmin(): String
}

// A contract extends the generated one and redeclares the method with its own guard: the guard of the nearest contract wins, whichever
// processor reads the hierarchy

interface SubGuarded : NearestAdminQueryResolver {
    @Secured("SUB")
    override suspend fun nearestAdmin(): String
}

@Singleton
class NearestAdminQuery : SubGuarded {
    override suspend fun nearestAdmin(): String = "nearest-admin"
}
