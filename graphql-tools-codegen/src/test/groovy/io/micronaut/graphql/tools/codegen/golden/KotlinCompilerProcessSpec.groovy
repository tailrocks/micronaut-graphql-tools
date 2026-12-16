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
package io.micronaut.graphql.tools.codegen.golden

import spock.lang.Specification
import spock.lang.TempDir

import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration

class KotlinCompilerProcessSpec extends Specification {

    @TempDir
    Path dir

    def "a process that writes some output and then hangs fails at the timeout instead of waiting for it to end"() {
        given: 'a program that prints a line, keeps its output open and sleeps for a minute'
        def command = java('Hang', '''
            public class Hang {
                public static void main(String[] args) throws Exception {
                    System.out.println("started");
                    System.out.flush();
                    Thread.sleep(60_000);
                }
            }
        ''')

        when:
        KotlinCompilerProcess.execute(command, Duration.ofSeconds(5))

        then:
        def e = thrown(AssertionError)
        e.message.contains('did not finish')
    }

    def "the output of a process that writes more than a pipe holds is read completely, and the exit status is the result"() {
        given:
        def command = java('Loud', """
            public class Loud {
                public static void main(String[] args) {
                    for (int i = 0; i < ${lines}; i++) {
                        System.out.println("line " + i);
                    }
                    System.err.println("last");
                    System.exit(${exit});
                }
            }
        """)

        when:
        def result = KotlinCompilerProcess.execute(command, Duration.ofSeconds(60))

        then:
        result.success() == (exit == 0)
        result.output().lines().filter { it.startsWith('line ') }.count() == lines
        result.output().contains("line ${lines - 1}")
        result.output().trim().endsWith('last')

        where:
        lines  | exit
        50_000 | 0
        50_000 | 1
    }

    private List<String> java(String name, String source) {
        Path file = Files.writeString(dir.resolve(name + '.java'), source)
        [new File(System.getProperty('java.home'), 'bin/java').toString(), file.toString()]
    }
}
