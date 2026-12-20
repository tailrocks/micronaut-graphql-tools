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
package io.micronaut.graphql.tools.codegen.download;

import java.net.URI;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Replaces the secrets of a request in the text that a server sent back, before the text goes into a message. A server can echo the
 * headers of a request, or its URL, in an error body, and the message of a failed build reaches logs. The secrets are every header
 * value, the parts of a value (the token of {@code Bearer <token>}, the user and the password of a {@code Basic} credential), and the
 * query and the fragment of the endpoint with their parameter values. Each is replaced in its plain, JSON-escaped and
 * URL-encoded form. A percent escape has two spellings ({@code %2F} and {@code %2f}) and a space two encodings ({@code +} and
 * {@code %20}), so the secrets and the text are compared with every escape in upper case, and the encoded form is also matched with
 * {@code %20}.
 *
 * <p>A segment of the path of the endpoint of {@value #MIN_SEGMENT_LENGTH} or more characters is a credential too, like a header
 * value of {@value #MIN_PART_LENGTH} or more: the path can be a capability URL with a token in it, and a server can echo it. It makes
 * {@link #hasSecrets()} true, and it is replaced in the text as the other secrets are. The path as a whole is not replaced, nor a
 * shorter segment ({@code /graphql}, {@code api}, {@code v1}): they are too common, and hiding them would only garble the text.</p>
 *
 * <p>The text is compared with the secrets without regard to case, because a router can lower-case a path that it echoes.</p>
 */
final class Redaction {

    /** What replaces a secret. */
    static final String MASK = "***";

    /**
     * A value, or a part of one, shorter than this is too common to hide: a header such as {@code X-Debug: 1} would turn every
     * {@code 1} of a message into the mask, garbling it and hiding nothing.
     */
    private static final int MIN_PART_LENGTH = 4;

    /** A segment of the path of the endpoint shorter than this is a word such as {@code v1} or {@code api}, too common to hide. */
    private static final int MIN_SEGMENT_LENGTH = 8;

    private static final Set<String> SCHEMES = Set.of("bearer", "basic", "token", "digest", "negotiate");

    private static final Pattern ESCAPE = Pattern.compile("%[0-9a-fA-F]{2}");

    private final List<Pattern> secrets;

    private final boolean credentials;

    private Redaction(List<Pattern> secrets, boolean credentials) {
        this.secrets = secrets;
        this.credentials = credentials;
    }

    /**
     * Collects the secrets of a request.
     *
     * @param request the request
     * @return the redaction of that request
     */
    static Redaction of(SchemaDownloadRequest request) {
        Set<String> plain = new LinkedHashSet<>();
        request.headers().values().forEach(value -> addValue(plain, value));
        URI endpoint = request.endpoint();
        addWhole(plain, endpoint.getRawQuery());
        addWhole(plain, endpoint.getQuery());
        addWhole(plain, endpoint.getRawFragment());
        addWhole(plain, endpoint.getFragment());
        if (endpoint.getRawQuery() != null) {
            for (String pair : endpoint.getRawQuery().split("&")) {
                int equals = pair.indexOf('=');
                String value = equals < 0 ? pair : pair.substring(equals + 1);
                addPart(plain, value);
                addPart(plain, decode(value));
            }
        }
        boolean credentials = addPath(plain, endpoint.getRawPath()) || !plain.isEmpty();
        Set<String> all = new LinkedHashSet<>();
        for (String secret : plain) {
            all.add(secret);
            all.add(Json.quote(secret).substring(1, Json.quote(secret).length() - 1));
            String encoded = URLEncoder.encode(secret, StandardCharsets.UTF_8);
            all.add(encoded);
            all.add(encoded.replace("+", "%20"));
        }
        all.removeIf(String::isEmpty);
        Set<String> canonical = new LinkedHashSet<>();
        all.forEach(secret -> canonical.add(canonicalEscapes(secret)));
        List<String> ordered = new ArrayList<>(canonical);
        ordered.sort(Comparator.comparingInt(String::length).reversed().thenComparing(Comparator.naturalOrder()));
        return new Redaction(ordered.stream().map(secret -> Pattern.compile(Pattern.quote(secret),
                Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE)).toList(), credentials);
    }

    /**
     * Whether the request carries a credential: a header value, or a query or fragment of the endpoint, of {@value #MIN_PART_LENGTH}
     * or more characters, or a segment of its path of {@value #MIN_SEGMENT_LENGTH} or more characters.
     *
     * @return {@code true} when there is a credential to hide
     */
    boolean hasSecrets() {
        return credentials;
    }

    /**
     * Replaces every secret in the text.
     *
     * @param text the text, may be {@code null}
     * @return the text with {@value #MASK} in the place of each secret
     */
    String apply(String text) {
        if (text == null) {
            return null;
        }
        String result = canonicalEscapes(text);
        for (Pattern secret : secrets) {
            result = secret.matcher(result).replaceAll(Matcher.quoteReplacement(MASK));
        }
        return result;
    }

    /**
     * Replaces every secret in the raw text of a body that is shown as an excerpt. The body can be a JSON document in which the server
     * wrote a secret with escapes that the secret itself has none of ({@code \/}, {@code \u00e9}), so the text is redacted as it is,
     * then with the JSON escapes read, and the result is the text that is shown.
     *
     * @param body the raw body
     * @return the text to show, with the secrets replaced
     */
    String applyToBody(String body) {
        return apply(Json.unescape(apply(body)));
    }

    /**
     * Writes every percent escape of the text in upper case, the spelling that {@link URLEncoder} writes.
     *
     * @param text the text
     * @return the text with its percent escapes in upper case
     */
    private static String canonicalEscapes(String text) {
        return ESCAPE.matcher(text).replaceAll(escape -> escape.group().toUpperCase(Locale.ROOT));
    }

    private static void addValue(Set<String> secrets, String value) {
        addWhole(secrets, value);
        String stripped = value.strip();
        addWhole(secrets, stripped);
        String[] words = stripped.split("[\\s,;=]+");
        for (String word : words) {
            addPart(secrets, word);
        }
        if (words.length == 2 && "basic".equals(words[0].toLowerCase(Locale.ROOT))) {
            String credential = decodeBase64(words[1]);
            if (credential != null) {
                addWhole(secrets, credential);
                for (String part : credential.split(":")) {
                    addPart(secrets, part);
                }
            }
        }
    }

    /**
     * Adds each segment of the raw path that is long enough to be a token, as written and with its escapes decoded.
     *
     * @return whether the path has such a segment
     */
    private static boolean addPath(Set<String> secrets, String rawPath) {
        boolean found = false;
        if (rawPath != null) {
            for (String segment : rawPath.split("/")) {
                if (segment.length() >= MIN_SEGMENT_LENGTH) {
                    found = true;
                    secrets.add(segment);
                    addWhole(secrets, decode(segment.replace("+", "%2B")));
                    // the parts of a matrix parameter (;name=value), which a server may echo on their own
                    for (String part : segment.split("[;=]")) {
                        if (part.length() >= MIN_SEGMENT_LENGTH && !part.equals(segment)) {
                            secrets.add(part);
                            addWhole(secrets, decode(part.replace("+", "%2B")));
                        }
                    }
                }
            }
        }
        return found;
    }

    private static void addWhole(Set<String> secrets, String text) {
        if (text != null && text.length() >= MIN_PART_LENGTH) {
            secrets.add(text);
        }
    }

    private static void addPart(Set<String> secrets, String text) {
        if (text != null && text.length() >= MIN_PART_LENGTH && !SCHEMES.contains(text.toLowerCase(Locale.ROOT))) {
            secrets.add(text);
        }
    }

    private static String decode(String text) {
        try {
            return URLDecoder.decode(text, StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static String decodeBase64(String text) {
        try {
            byte[] bytes = Base64.getDecoder().decode(text);
            return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString();
        } catch (IllegalArgumentException | CharacterCodingException e) {
            return null;
        }
    }
}
