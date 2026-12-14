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
package example.smoke

import example.client.ServiceAddress
import groovy.transform.CompileStatic
import io.micronaut.context.annotation.Replaces
import io.micronaut.context.annotation.Value
import io.micronaut.discovery.ServiceInstance
import jakarta.inject.Singleton

/**
 * The address of the service id {@code example} in the client smoke test. The {@link ServiceAddress} of `serdeTest` fills its list from the
 * start event of an embedded server, and the smoke test starts none: the application is a separate native executable. On Micronaut 5 that
 * empty list answers for the id, and the client fails with NoAvailableServiceException, so the address of the executable stands in for it.
 */
@CompileStatic
@Singleton
@Replaces(ServiceAddress)
class SmokeServiceAddress extends ServiceAddress {

    private final List<ServiceInstance> smokeInstances

    SmokeServiceAddress(@Value('${micronaut.http.services.example.urls}') String url) {
        smokeInstances = [ServiceInstance.of(getID(), URI.create(url))]
    }

    @Override
    List<ServiceInstance> getInstances() {
        smokeInstances
    }

}
