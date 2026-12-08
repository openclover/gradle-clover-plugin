/*
 * Copyright 2026 the original author or authors.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.bmuschko.gradle.clover

import groovy.xml.XmlSlurper

/**
 * Groovy code that uses Java code of the same source set must compile when instrumented
 * (openclover/clover#114), and a source set may have more than one directory (openclover/clover#17).
 * Runs on the latest Groovy 4, 5 and 6, or only on the one given with -PgroovyVersion.
 */
class GroovyJavaJointProjectSpec extends AbstractFunctionalTestBase {
    static final List<String> GROOVY_VERSIONS =
        System.getProperty('groovyVersion', '4.0.33,5.1.4,6.0.1').split(',').collect { it.trim() }

    def "Build a Groovy #groovy project whose Groovy code uses its Java code (with Gradle Version #gradle)"()
    {
        given: "a project with Java and Groovy main and test code, and two test directories"
        projectName = 'groovy-java-joint-project'
        gradleVersion = gradle

        when: "the Clover report generation task is run"
        build("-PgroovyVersion=$groovy", 'clean', 'cloverGenerateReport')

        then: "the Clover coverage database is generated"
        cloverDb.exists()

        and: "the Java and Groovy main classes are instrumented and covered"
        cloverXmlReport.exists()
        def coverage = new XmlSlurper().parse(cloverXmlReport)
        coverage.project.package.file*.@name*.text().sort() == ['Car.groovy', 'Engine.java']
        coverage.project.metrics.@methods != '0'
        coverage.project.metrics.@coveredmethods == coverage.project.metrics.@methods

        and: "the default arm of the switch expression (Car.groovy line 17) is instrumented and covered"
        def defaultArm = coverage.project.package.file.find { it.@name == 'Car.groovy' }.line.find { it.@num == '17' }
        !instrumentsGroovy6SwitchExpressions(groovy) || defaultArm.size() == 1
        !instrumentsGroovy6SwitchExpressions(groovy) || (defaultArm.@count.text() as int) > 0

        and: "the tests of all three test directories are instrumented"
        coverage.testproject.package.file*.@name*.text().sort() == ['CarSpecTest.groovy', 'CarTest.groovy', 'EngineTest.java']

        where:
        [gradle, groovy] << [GRADLE_TEST_VERSIONS, GROOVY_VERSIONS].combinations()
    }

    /**
     * Groovy 6 made switch expressions a new AST node. OpenClover instruments their default arm from 5.2
     * (openclover/clover#330); earlier releases leave it out, so that check is skipped for them.
     */
    private static boolean instrumentsGroovy6SwitchExpressions(String groovy) {
        if (!groovy.startsWith('6.')) {
            return true
        }
        List<Integer> openClover = OPENCLOVER_VERSION.tokenize('.-').take(2).collect { it as int }
        openClover[0] > 5 || (openClover[0] == 5 && openClover[1] >= 2)
    }
}
