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

class ConfigurationCacheSpec extends AbstractFunctionalTestBase {

    def cleanup() {
        // The test optimization snapshot is written into the project directory
        new File(projectDir, '.clover').deleteDir()
    }

    @Unroll def "Clover tasks work with the configuration cache for #project (with Gradle Version #gradle)"()
    {
        given:
        projectName = project
        gradleVersion = gradle
        new File(projectDir, '.clover').deleteDir()

        when: "the report is generated with the configuration cache"
        def first = build('--configuration-cache', 'clean', 'cloverGenerateReport')

        then: "the configuration is stored without problems and the report is generated"
        first.output.contains('Configuration cache entry stored')
        cloverXmlReport.exists()

        when: "the report is generated again"
        def second = build('--configuration-cache', 'clean', 'cloverGenerateReport')

        then: "the stored configuration is reused and the report is generated again"
        second.output.contains('Configuration cache entry reused')
        cloverXmlReport.exists()

        and: "with test optimization, the reused configuration still selects tests from the snapshot"
        !optimized || second.output.contains('Clover included 0 test classes in this run')

        where:
        [gradle, project, optimized] << GRADLE_TEST_VERSIONS.collectMany { gradle ->
            [[gradle, 'java-project', false],
             [gradle, 'groovy-java-joint-project', false],
             [gradle, 'java-test-opt', true]]
        }
    }
}
