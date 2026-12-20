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
package io.micronaut.graphql.tools.client.builder;

import io.micronaut.context.ApplicationContext;
import io.micronaut.core.convert.ConversionService;
import io.micronaut.core.io.ResourceResolver;
import io.micronaut.http.bind.DefaultRequestBinderRegistry;
import io.micronaut.http.body.MessageBodyHandlerRegistry;
import io.micronaut.http.client.HttpClientConfiguration;
import io.micronaut.http.client.LoadBalancer;
import io.micronaut.http.client.jdk.DefaultJdkHttpClient;
import io.micronaut.http.client.jdk.JdkClientSslBuilder;
import io.micronaut.http.client.jdk.cookie.DefaultCookieDecoder;
import io.micronaut.http.codec.MediaTypeCodecRegistry;

import java.net.URI;

/**
 * Creates the JDK HTTP transport that the specs of the builder settings run next to the default Netty transport.
 */
final class JdkTransports {

    private JdkTransports() {
    }

    /**
     * @param context       the context whose codecs and conversion service the transport uses
     * @param base          the URL of the server, without a path
     * @param configuration the configuration of the transport, for example with a short read timeout
     * @return a JDK transport of the server; the caller closes it
     */
    static DefaultJdkHttpClient create(ApplicationContext context, String base, HttpClientConfiguration configuration) {
        ConversionService conversion = context.getBean(ConversionService.class);
        return new DefaultJdkHttpClient(LoadBalancer.fixed(URI.create(base)), null, configuration, null, null, null,
                context.getBean(MediaTypeCodecRegistry.class), context.getBean(MessageBodyHandlerRegistry.class),
                new DefaultRequestBinderRegistry(conversion), null, conversion, new JdkClientSslBuilder(new ResourceResolver()),
                new DefaultCookieDecoder());
    }
}
