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
package io.micronaut.graphql.tools.maven

import spock.lang.Specification

import javax.xml.parsers.DocumentBuilderFactory
import java.util.jar.JarFile

/**
 * Reads the built plugin jar: Eclipse m2e finds the lifecycle mapping of the plugin there, and maps the generate goal to an execute
 * that runs on incremental builds and on project configuration.
 */
class M2eLifecycleMappingSpec extends Specification {

    static final String ENTRY = 'META-INF/m2e/lifecycle-mapping-metadata.xml'

    static final File JAR = new File(System.getProperty('plugin.jar'))

    def "the built plugin jar ships the m2e lifecycle mapping"() {
        expect:
        JAR.isFile()
        new JarFile(JAR).withCloseable { it.getEntry(ENTRY) != null }
    }

    def "the mapping runs the generate goal as an execute on incremental builds and on configuration"() {
        given:
        def xml = new JarFile(JAR).withCloseable { jar ->
            DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(jar.getInputStream(jar.getEntry(ENTRY))).documentElement
        }
        def executions = xml.getElementsByTagName('pluginExecution')

        expect:
        executions.length == 1
        def execution = executions.item(0)
        def goals = execution.getElementsByTagName('goal')
        goals.length == 1
        goals.item(0).textContent == 'generate'
        def action = execution.getElementsByTagName('action').item(0)
        action.getElementsByTagName('execute').length == 1
        flag(action, 'runOnIncremental')
        flag(action, 'runOnConfiguration')
    }

    private static boolean flag(def action, String name) {
        def nodes = action.getElementsByTagName(name)
        nodes.length == 1 && nodes.item(0).textContent == 'true'
    }
}
