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
package io.micronaut.graphql.tools.scalars.internal.time;

import graphql.schema.Coercing;
import io.micronaut.core.annotation.Internal;
import io.micronaut.core.annotation.Nullable;
import io.micronaut.graphql.tools.scalars.StandardScalar;

import java.time.DateTimeException;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Date;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The coercions of the graphql-java-datetime wire (version 6.0.0), written natively: the same text on write, the same inputs
 * accepted on read, and the same rejections. A date and time is read leniently: an instant, a local date-time, or a date, tried in
 * that order, with an offset converted to UTC. The one deliberate difference is the {@code YearMonth} read, see {@link #yearMonth(String)}.
 */
@Internal
final class CompatibleScalars {

    /** The scalars that have this wire. */
    static final Set<StandardScalar> SCALARS = EnumSet.of(StandardScalar.LOCAL_DATE, StandardScalar.LOCAL_DATE_TIME,
            StandardScalar.LOCAL_TIME, StandardScalar.OFFSET_DATE_TIME, StandardScalar.YEAR_MONTH, StandardScalar.DURATION,
            StandardScalar.DATE);

    private static final Pattern YEAR_MONTH = Pattern.compile("(\\d{1,4})-(\\d{1,2})");

    private static final DateTimeFormatter INSTANT = DateTimeFormatter.ISO_INSTANT.withZone(ZoneOffset.UTC);
    private static final DateTimeFormatter LOCAL_DATE_TIME = DateTimeFormatter.ISO_LOCAL_DATE_TIME.withZone(ZoneOffset.UTC);
    private static final DateTimeFormatter LOCAL_DATE = DateTimeFormatter.ISO_LOCAL_DATE.withZone(ZoneOffset.UTC);
    private static final DateTimeFormatter LOCAL_TIME = DateTimeFormatter.ISO_LOCAL_TIME;
    private static final DateTimeFormatter OFFSET_DATE_TIME = DateTimeFormatter.ISO_OFFSET_DATE_TIME;

    private CompatibleScalars() {
    }

    private static Coercing<?, ?> localDate(String name, @Nullable DateTimeFormatter pattern, WireProfile profile) {
        LocalDateTimes reader = new LocalDateTimes(pattern, profile);
        return new CompatibleCoercing<>(name, LocalDate.class, text -> {
            LocalDateTime parsed = reader.parse(text);
            return parsed == null ? null : parsed.toLocalDate();
        }, date -> pattern == null ? DateTimeFormatter.ISO_LOCAL_DATE.format(date) : pattern.format(date),
                "yyyy-MM-dd, or a date-time text of which the date is read");
    }

    private static Coercing<?, ?> localDateTime(String name, @Nullable DateTimeFormatter pattern, WireProfile profile) {
        LocalDateTimes reader = new LocalDateTimes(pattern, profile);
        return new CompatibleCoercing<>(name, LocalDateTime.class, reader::parse, reader::write,
                "yyyy-MM-dd'T'HH:mm:ss'Z', or an ISO instant, local date-time or date");
    }

    /**
     * @param scalar  a scalar of {@link #SCALARS}
     * @param name    the name of the scalar in the schema
     * @param pattern the pattern of a {@code LocalDate} or {@code LocalDateTime} that is tried before the ISO shapes, or {@code null}
     * @param profile the zone conversion
     * @return the coercion
     */
    static Coercing<?, ?> coercing(StandardScalar scalar, String name, @Nullable DateTimeFormatter pattern, WireProfile profile) {
        switch (scalar) {
            case LOCAL_DATE:
                return localDate(name, pattern, profile);
            case LOCAL_DATE_TIME:
                return localDateTime(name, pattern, profile);
            case LOCAL_TIME:
                return new CompatibleCoercing<>(name, LocalTime.class, text -> {
                    try {
                        return LocalTime.parse(text, LOCAL_TIME);
                    } catch (DateTimeParseException e) {
                        return null;
                    }
                }, LOCAL_TIME::format, "ISO-8601 HH:mm:ss");
            case OFFSET_DATE_TIME:
                return new CompatibleCoercing<>(name, OffsetDateTime.class, text -> {
                    try {
                        return OffsetDateTime.parse(text, OFFSET_DATE_TIME);
                    } catch (DateTimeParseException e) {
                        return null;
                    }
                }, OFFSET_DATE_TIME::format, "ISO-8601 yyyy-MM-dd'T'HH:mm:ssXXX");
            case YEAR_MONTH:
                return new CompatibleCoercing<>(name, YearMonth.class, CompatibleScalars::yearMonth, YearMonth::toString, "yyyy-MM");
            case DURATION:
                return new CompatibleCoercing<>(name, Duration.class, text -> {
                    try {
                        return Duration.parse(text);
                    } catch (DateTimeParseException e) {
                        return null;
                    }
                }, Duration::toString, "ISO-8601 PTnHnMnS");
            case DATE:
                return new CompatibleCoercing<>(name, Date.class, CompatibleScalars::date,
                        date -> IsoDates.writeInstant(date.toInstant()), "yyyy-MM-dd'T'HH:mm:ss.SSS'Z', or an ISO instant, local date-time or date");
            default:
                throw new IllegalArgumentException("the scalar " + scalar.getId() + " has no graphql-java-datetime wire");
        }
    }

    /**
     * The first {@code yyyy-M} of the text, in a text of any length: {@code 2017-7}, {@code 2017-07-09} and {@code 2017-07-09T11:54:42Z}
     * all read as July 2017. This is the lenient read of graphql-java-datetime, which finds the pattern anywhere in the text. It differs
     * in one case: when the first match is cut out of a longer run of digits, the text is invalid. So {@code 12345-01} and
     * {@code 2020-123} are invalid, where graphql-java-datetime reads them as {@code 2345-01} and {@code 2020-12}.
     */
    @Nullable
    private static YearMonth yearMonth(String text) {
        Matcher matcher = YEAR_MONTH.matcher(text);
        if (!matcher.find() || cutFromDigits(text, matcher.start(), matcher.end())) {
            return null;
        }
        try {
            return YearMonth.of(Integer.parseInt(matcher.group(1)), Integer.parseInt(matcher.group(2)));
        } catch (DateTimeException e) {
            return null;
        }
    }

    private static boolean cutFromDigits(String text, int start, int end) {
        return start > 0 && isDigit(text.charAt(start - 1)) || end < text.length() && isDigit(text.charAt(end));
    }

    private static boolean isDigit(char c) {
        return c >= '0' && c <= '9';
    }

    /** An instant, a local date-time or a date, read as the UTC instant that a {@link Date} holds. */
    @Nullable
    private static Date date(String text) {
        for (DateTimeFormatter formatter : List.of(INSTANT, LOCAL_DATE_TIME)) {
            try {
                return Date.from(LocalDateTime.parse(text, formatter).toInstant(ZoneOffset.UTC));
            } catch (DateTimeParseException ignored) {
                // the next shape
            }
        }
        try {
            return Date.from(LocalDate.parse(text, LOCAL_DATE).atStartOfDay().toInstant(ZoneOffset.UTC));
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    /**
     * Reads and writes a {@code LocalDateTime} (and the date of a {@code LocalDate}) the way graphql-java-datetime does: the text
     * is an instant, so the wall clock is the UTC wall clock, unless the zone conversion moves it to the zone.
     */
    private static final class LocalDateTimes {

        private final List<DateTimeFormatter> formatters;
        private final DateTimeFormatter pattern;
        private final WireProfile profile;

        LocalDateTimes(@Nullable DateTimeFormatter pattern, WireProfile profile) {
            this.pattern = pattern;
            this.profile = profile;
            this.formatters = pattern == null ? List.of(INSTANT, LOCAL_DATE_TIME, LOCAL_DATE)
                    : List.of(pattern, INSTANT, LOCAL_DATE_TIME, LOCAL_DATE);
        }

        /** Each shape is tried as a date-time, then as a date at the start of the day; a date is not converted. */
        @Nullable
        LocalDateTime parse(String text) {
            for (DateTimeFormatter formatter : formatters) {
                try {
                    return fromUtc(LocalDateTime.parse(text, formatter));
                } catch (DateTimeParseException ignored) {
                    // as a date
                }
                try {
                    return LocalDate.parse(text, formatter).atStartOfDay();
                } catch (DateTimeParseException ignored) {
                    // the next shape
                }
            }
            return null;
        }

        String write(LocalDateTime value) {
            LocalDateTime utc = profile.zoneConversion() ? value.atZone(profile.resolvedZone()).withZoneSameInstant(ZoneOffset.UTC).toLocalDateTime()
                    : value;
            if (pattern != null) {
                return pattern.format(ZonedDateTime.of(utc, ZoneOffset.UTC));
            }
            return IsoDates.writeInstant(utc.toInstant(ZoneOffset.UTC));
        }

        private LocalDateTime fromUtc(LocalDateTime value) {
            return profile.zoneConversion() ? value.atZone(ZoneOffset.UTC).withZoneSameInstant(profile.resolvedZone()).toLocalDateTime() : value;
        }
    }

}
