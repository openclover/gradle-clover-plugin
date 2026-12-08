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

import javax.inject.Inject

import org.gradle.api.Action
import org.gradle.api.Task
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.logging.LogLevel
import org.gradle.api.provider.Property
import org.gradle.jvm.toolchain.JavaLauncher
import org.gradle.process.ExecOperations

import com.bmuschko.gradle.clover.internal.AntExecution

/**
 * Create code coverage snapshot action.
 *
 * @see https://confluence.atlassian.com/display/CLOVER/About+Test+Optimization
 * @see https://confluence.atlassian.com/display/CLOVER/Test+Optimization+Quick+Start+Guide
 * @see OptimizeTestSetAction
 * @author Daniel Gredler
 */
abstract class CreateSnapshotAction implements Action<Task> {
    abstract Property<Boolean> getOptimizeTests()

    /**
     * The test task's copy of the Clover database.
     */
    abstract RegularFileProperty getCloverDatabaseFile()

    abstract RegularFileProperty getSnapshotFile()

    abstract ConfigurableFileCollection getAntClasspath()

    abstract Property<JavaLauncher> getJavaLauncher()

    @Inject
    abstract ExecOperations getExecOperations()

    @Override
    void execute(Task task) {
        if (getOptimizeTests().get()) {
            task.logger.info 'Creating Clover snapshot.'

            File snapshotFile = getSnapshotFile().get().asFile
            snapshotFile.parentFile.mkdirs()
            File databaseFile = getCloverDatabaseFile().get().asFile
            AntExecution.run(getExecOperations(), getAntClasspath().files, getJavaLauncher().getOrNull(), task.temporaryDir,
                'clover-snapshot', task.logger, LogLevel.INFO) { xml ->
                xml.'clover-snapshot'(initString: databaseFile.absolutePath, file: snapshotFile.absolutePath)
            }

            task.logger.info 'Finished creating Clover snapshot.'
        }
    }
}
