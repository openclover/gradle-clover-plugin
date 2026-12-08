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
 * Files matching {@code excludes} and {@code testExcludes} are left out of instrumentation
 * (openclover/clover#11), but are still compiled and their tests still run.
 */
class JavaProjectWithExcludesSpec extends AbstractFunctionalTestBase {

    @Unroll def "Build a Java project that excludes files from instrumentation (with Gradle Version #gradle)"()
    {
        given: "a Java project that excludes one main and one test class"
        projectName = 'java-project-with-excludes'
        gradleVersion = gradle

        when: "the Clover report generation task is run"
        build('clean', 'cloverGenerateReport')

        then: "only the classes not excluded are in the report"
        cloverXmlReport.exists()
        def coverage = new XmlSlurper().parse(cloverXmlReport)
        coverage.project.package.file*.@name*.text() == ['Book.java']
        coverage.testproject.package.file*.@name*.text() == ['BookTest.java']

        and: "the excluded test still ran against the excluded class"
        new File(buildDir, 'test-results/test/TEST-library.ShelfTest.xml').text.contains('failures="0"')

        where:
        gradle << GRADLE_TEST_VERSIONS
    }
}
