/*
 * Copyright 2011 the original author or authors.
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

import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity

/**
 * Task for aggregrating Clover code coverage reports.
 *
 * @author Benjamin Muschko
 */
@CacheableTask
abstract class AggregateReportsTask extends CloverReportTask {
    @Optional
    @Input
    abstract Property<String> getFilter()
    @Optional
    @Input
    abstract Property<String> getTestResultsDir()
    @Optional
    @Input
    abstract Property<String> getTestResultsInclude()

    /**
     * The Clover databases of the subprojects.
     */
    @InputFiles @PathSensitive(PathSensitivity.RELATIVE)
    abstract ConfigurableFileCollection getDatabasesToMerge()

    @OutputFile
    abstract RegularFileProperty getMergedCloverDatabaseFile()

    @Override
    void generateCodeCoverage() {
        logger.info 'Starting to aggregate Clover code coverage reports.'

        runAnt('clover-aggregate-reports') { xml ->
            mergeSubprojectCloverDatabases(xml)
            writeReports(xml, getFilter().getOrNull(), getTestResultsDir().getOrNull(), getTestResultsInclude().getOrNull())
        }

        logger.info 'Finished aggregating Clover code coverage reports.'
    }

    protected void mergeSubprojectCloverDatabases(def xml) {
        xml.'clover-merge'(initString: databasePath) {
            getDatabasesToMerge().files.each { File cloverDb ->
                if(cloverDb.exists()) {
                    xml.cloverDb(initString: cloverDb.canonicalPath)
                }
                else {
                    logger.debug "Unable to find Clover DB file $cloverDb; subproject may not have any tests."
                }
            }
        }
    }

    @Override
    @Internal
    File getDatabaseFile() {
        return getMergedCloverDatabaseFile().get().asFile
    }
}
