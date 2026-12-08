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

import spock.lang.Unroll
import groovy.xml.XmlSlurper

/**
 * Groovy code that uses Java code of the same source set must compile when instrumented
 * (openclover/clover#114), and a source set may have more than one directory (openclover/clover#17).
 */
class GroovyJavaJointProjectSpec extends AbstractFunctionalTestBase {

    @Unroll def "Build a Groovy project whose Groovy code uses its Java code (with Gradle Version #gradle)"()
    {
        given: "a project with Java and Groovy main and test code, and two test directories"
        projectName = 'groovy-java-joint-project'
        gradleVersion = gradle

        when: "the Clover report generation task is run"
        build('clean', 'cloverGenerateReport')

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
        defaultArm.size() == 1
        (defaultArm.@count.text() as int) > 0

        and: "the tests of all three test directories are instrumented"
        coverage.testproject.package.file*.@name*.text().sort() == ['CarSpecTest.groovy', 'CarTest.groovy', 'EngineTest.java']

        where:
        gradle << GRADLE_TEST_VERSIONS
    }
}
