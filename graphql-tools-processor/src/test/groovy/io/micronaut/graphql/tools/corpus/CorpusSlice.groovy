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
package io.micronaut.graphql.tools.corpus

import groovy.transform.CompileStatic

import java.util.function.Function

/**
 * One slice of a corpus, for the CI jobs that run a corpus task as several matrix legs: {@code kotlin corpus} runs {@code corpusKotlin} as
 * three legs ({@code -Pcorpus.kotlin.shard=<n>/<count>}, {@code n} from 1) and {@code post-compile corpus} runs
 * {@code postCompileCorpusTest} as two ({@code -Pcorpus.post-compile.shard=<n>/<count>}). The slice is dealt from the case names alone:
 * the names of the cases that the run covers are sorted and dealt round-robin, so the legs hold the same number of cases (to one) and a
 * case is in exactly one leg, whatever the order the corpus is read in. Every class that builds a case and every class that judges it
 * select with the same call over the same names, so a leg builds exactly the cases that it judges. Without the property the slice is
 * the whole corpus.
 *
 * <p>Different from {@link CorpusShards}, which deals the units of the in-process corpus to the forks of one JVM, inside one leg.
 */
@CompileStatic
final class CorpusSlice {

    /** the property of the Kotlin batch (the Gradle task {@code corpusKotlin}) */
    static final String KOTLIN_PROPERTY = 'corpus.kotlin.shard'
    /** the property of the post-compile parity run (the Gradle task {@code postCompileCorpusTest}) */
    static final String POST_COMPILE_PROPERTY = 'corpus.post-compile.shard'

    /** the whole corpus: one slice of one */
    static final CorpusSlice ALL = new CorpusSlice(0, 1)

    /** the index of this slice, from 0 */
    final int index
    /** the number of slices */
    final int count

    CorpusSlice(int index, int count) {
        if (count < 1 || index < 0 || index >= count) {
            throw new IllegalArgumentException("shard index ${index} of ${count} is out of range".toString())
        }
        this.index = index
        this.count = count
    }

    /** @return the slice of the Kotlin batch, or all */
    static CorpusSlice kotlin() {
        return fromProperty(KOTLIN_PROPERTY)
    }

    /** @return the slice of the post-compile parity run, or all */
    static CorpusSlice postCompile() {
        return fromProperty(POST_COMPILE_PROPERTY)
    }

    /** @return the slice that the system property names as {@code <n>/<count>} (1-based, so {@code 1/3} is the first of three), or all */
    static CorpusSlice fromProperty(String property) {
        String value = System.getProperty(property)
        return value == null || value.isBlank() ? ALL : parse(property, value)
    }

    static CorpusSlice parse(String property, String value) {
        def matcher = value.strip() =~ /^(\d+)\/(\d+)$/
        if (!matcher.matches()) {
            throw new IllegalArgumentException("${property} must be <n>/<count> with n from 1, for example 2/3, not '${value}'".toString())
        }
        int number = Integer.parseInt(matcher.group(1))
        int count = Integer.parseInt(matcher.group(2))
        if (number < 1 || number > count) {
            throw new IllegalArgumentException("${property} '${value}': n must be from 1 to ${count}".toString())
        }
        return new CorpusSlice(number - 1, count)
    }

    boolean isFirst() {
        return index == 0
    }

    /** @return the items of this slice, in their own order; the items are dealt by the sorted distinct names that {@code name} gives */
    <T> List<T> select(List<T> items, Function<T, String> name) {
        Set<String> mine = partition(items.collect { name.apply(it) }, count).get(index) as Set<String>
        return items.findAll { mine.contains(name.apply(it)) }
    }

    /**
     * The deal itself: the distinct names, sorted, and name number {@code i} goes to slice {@code i % count}. The slices are disjoint,
     * their union is every name, and their sizes differ by one at most.
     */
    static List<List<String>> partition(Collection<String> names, int count) {
        List<String> sorted = new TreeSet<String>(names).toList()
        List<List<String>> slices = (0..<count).collect { new ArrayList<String>() as List<String> }
        sorted.eachWithIndex { String name, int i -> slices.get(i % count).add(name) }
        return slices
    }

    @Override
    String toString() {
        return "${index + 1}/${count}"
    }

}
