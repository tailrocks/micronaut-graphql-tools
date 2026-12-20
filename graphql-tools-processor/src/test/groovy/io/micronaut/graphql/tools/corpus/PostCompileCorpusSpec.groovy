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

import spock.lang.IgnoreIf
import spock.lang.Shared
import spock.lang.Specification

/**
 * Compares post-compile verification directly with the startup result for corpus cases. The cases are dealt to
 * {@link CorpusShards#COUNT} classes (this one and {@code PostCompileCorpusSpec2} to {@code PostCompileCorpusSpec4}) that run in
 * parallel forks. The CI job {@code post-compile corpus} runs a slice of the cases per leg ({@link CorpusSlice#postCompile()}).
 */
class PostCompileCorpusSpec extends Specification {

    @Shared
    CorpusRunner runner = new CorpusRunner(new Corpus(CorpusFixtures.root()),
            [new JavaCaseCompiler(), new GroovyCaseCompiler()], new PostCompileParityBinder(), NoCompileTimeBinder.INSTANCE)

    @Shared
    int shard = shardIndex()

    /** @return which of the {@link CorpusShards#COUNT} shards of the corpus this class runs */
    protected int shardIndex() {
        return 0
    }

    @IgnoreIf({ CorpusFixtures.update() })
    void 'the corpus is well formed for post-compile verification'() {
        expect:
        runner.corpus.problems == []
        !runner.units().empty
    }

    @IgnoreIf({ CorpusFixtures.update() })
    void '#corpusCase.name [post-compile #language.dir]'() {
        expect:
        runner.run(corpusCase, language)

        where:
        [corpusCase, language] << runner.units(shard, CorpusShards.COUNT, CorpusSlice.postCompile())
    }
}
