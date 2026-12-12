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
package io.micronaut.graphql.tools.client.internal;

import io.micronaut.core.annotation.Internal;
import io.micronaut.http.client.HttpClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Field;
import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.CookieStore;
import java.net.HttpCookie;
import java.net.URI;
import java.util.List;

/**
 * Keeps the JDK HTTP transport of Micronaut from storing cookies. The cookie jar of a session is the only cookie store of the client:
 * a session sends each of its cookies once, and a client without a session sends none.
 *
 * <p>Micronaut core 4.10.16 installs a {@link CookieManager} as the cookie handler of the JDK {@code HttpClient}, with no setting to
 * turn it off, and uses it in two ways. The JDK client stores the cookies of every response in it, and the transport reads the cookies of
 * every request (the {@code Cookie} header that the jar adds is one) and adds them to its store directly, which no cookie policy
 * refuses. Both come back on later requests, also on those of other clients and sessions of the same transport. Core 4.10.37 installs
 * no handler, and then this class changes nothing. The JDK client and the manager are protected fields of the package-private
 * {@code AbstractJdkHttpClient} with no accessor, so this class reaches them through reflection (see
 * {@code META-INF/native-image/.../reflect-config.json}) and does two things. It sets the policy of the installed manager to accept no
 * cookie, so that the JDK client stores no response cookie. And it replaces the manager field, to which the transport adds the cookies
 * of its requests, by a manager whose store keeps nothing: the JDK client holds the first manager, so it never sees these cookies. The
 * field is final, so JDK 26 and later report its write once as a warning, and a later release may block it; the failure is logged and
 * the transport stays as it is.</p>
 */
@Internal
final class JdkTransportCookies {

    private static final Logger LOG = LoggerFactory.getLogger(JdkTransportCookies.class);
    private static final String JDK_CLIENT = "io.micronaut.http.client.jdk.AbstractJdkHttpClient";
    private static final String CLIENT_FIELD = "client";
    private static final String MANAGER_FIELD = "cookieManager";
    private static final CookieManager DISCARDING = new CookieManager(new DiscardingCookieStore(), CookiePolicy.ACCEPT_NONE);

    private JdkTransportCookies() {
    }

    /**
     * Stops a JDK transport from keeping cookies when its JDK {@code HttpClient} has a cookie manager. Any other transport, and a JDK
     * transport of a core that installs none, stay as they are.
     *
     * @param transport the transport of a client
     */
    static void keepNone(HttpClient transport) {
        Class<?> jdkClient = jdkClientClass(transport.getClass());
        if (jdkClient == null) {
            return;
        }
        try {
            Field clientField = jdkClient.getDeclaredField(CLIENT_FIELD);
            clientField.setAccessible(true);
            if (!(clientField.get(transport) instanceof java.net.http.HttpClient jdk)
                    || !(jdk.cookieHandler().orElse(null) instanceof CookieManager installed)) {
                return;
            }
            installed.setCookiePolicy(CookiePolicy.ACCEPT_NONE);
            // the transport may be shared: drop what an earlier user of it already stored, or the JDK client would still send it
            installed.getCookieStore().removeAll();
            Field managerField = jdkClient.getDeclaredField(MANAGER_FIELD);
            managerField.setAccessible(true);
            if (managerField.get(transport) != DISCARDING) {
                managerField.set(transport, DISCARDING);
            }
        } catch (NoSuchFieldException e) {
            LOG.debug("The JDK HTTP client of this Micronaut core has no client or cookie manager field, so it cannot be told apart from one"
                    + " that keeps no cookies");
        } catch (ReflectiveOperationException | RuntimeException e) {
            LOG.warn("Could not stop the JDK HTTP client from keeping cookies; a session may send a cookie twice and a client without a session"
                    + " may send cookies of earlier requests", e);
        }
    }

    private static Class<?> jdkClientClass(Class<?> type) {
        for (Class<?> current = type; current != null; current = current.getSuperclass()) {
            if (JDK_CLIENT.equals(current.getName())) {
                return current;
            }
        }
        return null;
    }

    /** A cookie store that keeps nothing. */
    private static final class DiscardingCookieStore implements CookieStore {

        @Override
        public void add(URI uri, HttpCookie cookie) {
        }

        @Override
        public List<HttpCookie> get(URI uri) {
            return List.of();
        }

        @Override
        public List<HttpCookie> getCookies() {
            return List.of();
        }

        @Override
        public List<URI> getURIs() {
            return List.of();
        }

        @Override
        public boolean remove(URI uri, HttpCookie cookie) {
            return false;
        }

        @Override
        public boolean removeAll() {
            return false;
        }
    }
}
