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

import spock.lang.Shared
import spock.lang.Specification

import java.nio.file.Path

/**
 * The union check of the CI jobs {@code kotlin corpus} and {@code post-compile corpus}: their legs run one slice of the cases each, and
 * a run is complete only when every case is in exactly one slice (for the Kotlin batch, every case of the binding corpus and of the
 * client corpus; for the post-compile run, every unit). This spec deals the real
 * cases for several slice counts (the matrix of the job has {@link #CI_COUNT}) and fails when a case is dropped or run twice, or when a
 * slice holds more than one case beyond another. It runs in {@code test}, so a corpus change that breaks the deal fails the library
 * check before the job does.
 */
class CorpusSliceSpec extends Specification {

    /** the number of legs of the matrix of the job `kotlin corpus` in gradle.yml; check-gate.py compares the two */
    static final int CI_COUNT = 3
    /** the number of legs of the matrix of the job `post-compile corpus` in gradle.yml; check-gate.py compares the two */
    static final int POST_COMPILE_CI_COUNT = 2
    static final String PROPERTY = CorpusSlice.KOTLIN_PROPERTY

    @Shared
    Corpus corpus = new Corpus(CorpusFixtures.root())
    @Shared
    ClientCorpus clientCorpus = new ClientCorpus(Path.of(System.getProperty('client.corpus.dir', 'src/test/resources/client-corpus')).toAbsolutePath())

    // the slices come from KotlinBatchCompiler.selectedCases and KotlinClientBatch.selectedCases, which are also the calls of the batches and of the specs that judge
    // them (KotlinCorpusSpec, KotlinClientCorpusSpec): a leg judges exactly the cases that it built
    def 'the slices of the binding corpus cover every Kotlin case once (#processor, #count slices)'() {
        given:
        List<CorpusCase> covered = corpus.cases.findAll { KotlinBatchCompiler.covers(processor, it) }

        when:
        List<List<CorpusCase>> slices = (0..<count).collect { KotlinBatchCompiler.selectedCases(corpus, processor, null, new CorpusSlice(it, count)) }

        then:
        !covered.empty
        slices.collectMany { it*.name }.sort() == covered*.name.sort()
        slices.collectMany { it*.name }.toSet().size() == covered.size()
        balanced(slices*.size())

        where:
        [processor, count] << [KotlinBatchCompiler.Processor.values().toList(), counts()].combinations()
    }

    def 'the slices of the client corpus cover every Kotlin case once (#processor, #count slices)'() {
        given:
        List<ClientCorpusCase> covered = clientCorpus.cases.findAll { KotlinClientBatch.covers(processor, it) }

        when:
        List<List<ClientCorpusCase>> slices = (0..<count).collect {
            KotlinClientBatch.selectedCases(clientCorpus, processor, null, new CorpusSlice(it, count))
        }

        then:
        !covered.empty
        slices.collectMany { it*.name }.sort() == covered*.name.sort()
        slices.collectMany { it*.name }.toSet().size() == covered.size()
        balanced(slices*.size())

        where:
        [processor, count] << [KotlinBatchCompiler.Processor.values().toList(), counts()].combinations()
    }

    def 'the slices of the post-compile run cover every unit once, whichever fork runs it (#count slices)'() {
        given:
        CorpusRunner runner = new CorpusRunner(corpus, [new JavaCaseCompiler(), new GroovyCaseCompiler()], new PostCompileParityBinder(),
                NoCompileTimeBinder.INSTANCE)
        List<String> all = runner.units().collect { unitKey(it) }

        when: 'every slice is dealt to the forks of its leg, as PostCompileCorpusSpec and its numbered subclasses do'
        List<List<String>> dealt = (0..<count).collectMany { int slice ->
            (0..<CorpusShards.COUNT).collect { int fork ->
                runner.units(fork, CorpusShards.COUNT, new CorpusSlice(slice, count)).collect { unitKey(it) }
            }
        }

        then:
        !all.empty
        dealt.collectMany { it }.sort() == all.sort()
        dealt.collectMany { it }.toSet().size() == all.size()
        dealt.every { !it.empty }

        where:
        count << [1, POST_COMPILE_CI_COUNT, CI_COUNT]
    }

    def 'a slice is the same whichever order the cases are read in'() {
        given:
        List<String> names = corpus.cases.findAll { KotlinBatchCompiler.covers(KotlinBatchCompiler.Processor.KSP, it) }*.name

        expect:
        (0..<CI_COUNT).every {
            CorpusSlice shard = new CorpusSlice(it, CI_COUNT)
            shard.select(names) { String n -> n } as Set == shard.select(names.reverse()) { String n -> n } as Set
        }
    }

    def 'the property names one slice, counted from 1'() {
        expect:
        CorpusSlice.parse(PROPERTY, '1/3').index == 0
        CorpusSlice.parse(PROPERTY, '3/3').index == 2
        CorpusSlice.parse(PROPERTY, ' 2/3 ').toString() == '2/3'
        CorpusSlice.parse(PROPERTY, '1/1').first
        !CorpusSlice.parse(PROPERTY, '2/3').first
        CorpusSlice.ALL.select(['b', 'a']) { String n -> n } == ['b', 'a']
    }

    def 'a malformed or out of range slice is refused (#value)'() {
        when:
        CorpusSlice.parse(PROPERTY, value)

        then:
        thrown(IllegalArgumentException)

        where:
        value << ['', '3', '0/3', '4/3', '1/0', '-1/3', 'a/b', '1/3/3']
    }

    def 'the deal drops and repeats nothing for any set of names (#count slices)'() {
        given:
        List<String> names = (1..37).collect { "case/${it * 7 % 41}".toString() } + ['case/dup', 'case/dup']

        when:
        List<List<String>> slices = CorpusSlice.partition(names, count)

        then:
        slices.size() == count
        slices.collectMany { it }.sort() == names.toSet().sort()
        slices.collectMany { it }.toSet().size() == names.toSet().size()
        balanced(slices*.size())

        where:
        count << [1, 2, 3, 4, 7, 50]
    }

    private static String unitKey(List<Object> unit) {
        return "${((CorpusCase) unit[0]).name} [${((Language) unit[1]).dir}]".toString()
    }

    private static List<Integer> counts() {
        return [1, 2, CI_COUNT, 4, 5]
    }

    private static boolean balanced(List<Integer> sizes) {
        return sizes.max() - sizes.min() <= 1
    }

}
