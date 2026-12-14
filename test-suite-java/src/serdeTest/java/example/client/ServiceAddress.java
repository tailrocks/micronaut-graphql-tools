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
package example.client;

import io.micronaut.context.event.ApplicationEventListener;
import io.micronaut.discovery.ServiceInstance;
import io.micronaut.discovery.ServiceInstanceList;
import io.micronaut.runtime.server.event.ServerStartupEvent;
import jakarta.inject.Singleton;

import java.util.List;

/**
 * Points the service id {@code example} at the embedded server once it listens: the server binds a random port, so no port is
 * chosen before the server starts, and no other process can take it in between.
 */
// tag::address[]
@Singleton
class ServiceAddress implements ServiceInstanceList, ApplicationEventListener<ServerStartupEvent> {

    private volatile List<ServiceInstance> instances = List.of();

    @Override
    public String getID() {
        return "example";
    }

    @Override
    public List<ServiceInstance> getInstances() {
        return instances;
    }

    @Override
    public void onApplicationEvent(ServerStartupEvent event) {
        instances = List.of(ServiceInstance.of(getID(), event.getSource().getURI()));
    }

}
// end::address[]
