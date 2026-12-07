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
import io.micronaut.core.annotation.Nullable;
import io.micronaut.graphql.tools.client.GraphQLSession.Cookie;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoField;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * The cookies of one session, by name and path. Domain, Secure and HttpOnly are not interpreted: a session sends to one client id.
 */
@Internal
final class CookieJar {

    private static final List<DateTimeFormatter> DATE_FORMATS = List.of(
            DateTimeFormatter.RFC_1123_DATE_TIME,
            DateTimeFormatter.ofPattern("EEE, dd-MMM-yyyy HH:mm:ss zzz", Locale.ENGLISH),
            twoDigitYear("EEE, dd-MMM-"),
            twoDigitYear("EEEE, dd-MMM-"));

    private static final Pattern DELTA = Pattern.compile("-?(0|[1-9][0-9]*)");

    private static final Pattern NAME = Pattern.compile("[!#$%&'*+.^_`|~0-9A-Za-z-]+");
    private static final Pattern VALUE = Pattern.compile("[\\x21\\x23-\\x2B\\x2D-\\x3A\\x3C-\\x5B\\x5D-\\x7E]*");

    private final Clock clock;
    private final Limits limits;
    private final Map<String, Cookie> cookies = new LinkedHashMap<>();

    CookieJar(Clock clock, Limits limits) {
        this.clock = clock;
        this.limits = limits;
    }

    synchronized void seed(List<Cookie> initial) {
        Instant now = clock.instant();
        discardExpired(now);
        for (Cookie cookie : initial) {
            Cookie checked = validated(cookie, "seeded cookie");
            admit(checked, now);
        }
    }

    synchronized void add(Cookie cookie) {
        Cookie checked = validated(cookie, "cookie");
        Instant now = clock.instant();
        discardExpired(now);
        admit(checked, now);
    }

    synchronized void remove(String name) {
        requireName(name);
        cookies.values().removeIf(cookie -> cookie.name().equals(name));
    }

    synchronized void remove(String name, @Nullable String path) {
        requireName(name);
        cookies.remove(key(name, path == null || path.isEmpty() ? "/" : path));
    }

    private static void requireName(String name) {
        if (name == null || !NAME.matcher(name).matches()) {
            throw new IllegalArgumentException("A cookie needs a name of token characters, not " + name);
        }
    }

    private static Cookie validated(Cookie cookie, String subject) {
        if (cookie == null) {
            throw new IllegalArgumentException("A " + subject + " must not be null");
        }
        String name = cookie.name();
        String value = cookie.value();
        if (name == null || !NAME.matcher(name).matches()) {
            throw new IllegalArgumentException("A " + subject + " needs a name of token characters, not " + name);
        }
        if (value == null || !VALUE.matcher(value).matches()) {
            throw new IllegalArgumentException("The value of the " + subject + " " + name + " has a character that a Cookie header cannot carry");
        }
        String path = cookie.path() == null || cookie.path().isEmpty() ? "/" : cookie.path();
        if (!path.startsWith("/")) {
            throw new IllegalArgumentException("The path of the " + subject + " " + name + " must start with /");
        }
        return new Cookie(name, value, path, cookie.expires());
    }

    private static String key(String name, String path) {
        return name + '\u0000' + path;
    }

    synchronized void clear() {
        cookies.clear();
    }

    synchronized List<Cookie> snapshot() {
        return List.copyOf(live());
    }

    @Nullable
    synchronized String header(String requestPath) {
        List<Cookie> matching = new ArrayList<>();
        for (Cookie cookie : live()) {
            if (pathMatches(cookie.path(), requestPath)) {
                matching.add(cookie);
            }
        }
        if (matching.isEmpty()) {
            return null;
        }
        matching.sort(Comparator.comparingInt((Cookie cookie) -> cookie.path().length()).reversed());
        StringBuilder header = new StringBuilder();
        for (Cookie cookie : matching) {
            if (header.length() > 0) {
                header.append("; ");
            }
            header.append(cookie.name()).append('=').append(cookie.value());
        }
        return header.toString();
    }

    synchronized void store(List<String> setCookies, String requestPath) {
        Instant now = clock.instant();
        discardExpired(now);
        for (String line : setCookies) {
            parse(line, requestPath, now);
        }
    }

    private List<Cookie> live() {
        discardExpired(clock.instant());
        return new ArrayList<>(cookies.values());
    }

    private void discardExpired(Instant now) {
        cookies.values().removeIf(cookie -> expired(cookie, now));
    }

    private void parse(String line, String requestPath, Instant now) {
        String[] parts = line.split(";");
        int equals = parts[0].indexOf('=');
        if (equals <= 0) {
            return;
        }
        String name = parts[0].substring(0, equals).trim();
        String value = parts[0].substring(equals + 1).trim();
        if (name.isEmpty()) {
            return;
        }
        String path = defaultPath(requestPath);
        Instant expires = null;
        boolean maxAge = false;
        for (int i = 1; i < parts.length; i++) {
            String attribute = parts[i].trim();
            int split = attribute.indexOf('=');
            String key = (split < 0 ? attribute : attribute.substring(0, split)).trim().toLowerCase(Locale.ROOT);
            String attributeValue = split < 0 ? "" : attribute.substring(split + 1).trim();
            switch (key) {
                case "path" -> {
                    if (attributeValue.startsWith("/")) {
                        path = attributeValue;
                    }
                }
                case "max-age" -> {
                    Instant parsed = maxAge(attributeValue, now);
                    if (parsed != null) {
                        expires = parsed;
                        maxAge = true;
                    }
                }
                case "expires" -> {
                    if (!maxAge) {
                        Instant parsed = date(attributeValue);
                        if (parsed != null) {
                            expires = parsed;
                        }
                    }
                }
                default -> {
                }
            }
        }
        admit(new Cookie(name, value, path, expires), now);
    }

    private void admit(Cookie cookie, Instant now) {
        boolean expired = expired(cookie, now);
        if (!expired && oversized(cookie)) {
            return;
        }
        String key = key(cookie.name(), cookie.path());
        if (expired) {
            cookies.remove(key);
            return;
        }
        if (cookies.size() == limits.count() && !cookies.containsKey(key)) {
            var oldest = cookies.keySet().iterator();
            oldest.next();
            oldest.remove();
        }
        cookies.put(key, cookie);
    }

    private boolean oversized(Cookie cookie) {
        String name = cookie.name();
        String value = cookie.value();
        String path = cookie.path();
        return (long) name.length() + value.length() + path.length() > limits.bytes()
                || (long) name.getBytes(StandardCharsets.UTF_8).length + value.getBytes(StandardCharsets.UTF_8).length
                + path.getBytes(StandardCharsets.UTF_8).length > limits.bytes();
    }

    private static boolean expired(Cookie cookie, Instant now) {
        return cookie.expires() != null && !cookie.expires().isAfter(now);
    }

    @Nullable
    private static Instant maxAge(String value, Instant now) {
        if (!DELTA.matcher(value).matches()) {
            return null;
        }
        if (value.startsWith("-")) {
            return Instant.MIN;
        }
        try {
            long seconds = Long.parseLong(value);
            return seconds == 0 ? Instant.MIN : now.plusSeconds(seconds);
        } catch (NumberFormatException | ArithmeticException | DateTimeException e) {
            return Instant.MAX;
        }
    }

    @Nullable
    private static Instant date(String value) {
        for (DateTimeFormatter format : DATE_FORMATS) {
            try {
                return ZonedDateTime.parse(value, format).toInstant();
            } catch (DateTimeParseException e) {
                continue;
            }
        }
        return null;
    }

    private static DateTimeFormatter twoDigitYear(String prefix) {
        return new DateTimeFormatterBuilder().appendPattern(prefix).appendValueReduced(ChronoField.YEAR, 2, 2, 1970)
                .appendPattern(" HH:mm:ss zzz").toFormatter(Locale.ENGLISH);
    }

    private static String defaultPath(String requestPath) {
        int last = requestPath.lastIndexOf('/');
        return last <= 0 ? "/" : requestPath.substring(0, last);
    }

    private static boolean pathMatches(String cookiePath, String requestPath) {
        String path = requestPath.isEmpty() ? "/" : requestPath;
        if (path.equals(cookiePath)) {
            return true;
        }
        return path.startsWith(cookiePath) && (cookiePath.endsWith("/") || path.charAt(cookiePath.length()) == '/');
    }

    record Limits(int count, int bytes) {
        static final Limits DEFAULT = new Limits(50, 4096);
    }
}
