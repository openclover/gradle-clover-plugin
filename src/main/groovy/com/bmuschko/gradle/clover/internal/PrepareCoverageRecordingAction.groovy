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
package com.bmuschko.gradle.clover.internal

import javax.inject.Inject

import org.gradle.api.Action
import org.gradle.api.Task
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.FileSystemOperations
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.tasks.testing.Test

import groovy.transform.CompileStatic

/**
 * Copies the instrumentation database into the test task's recording directory and points the tests at the copy.
 *
 * <p>The database file and the recording files must be in the same directory. Copying the database keeps
 * the outputs of the instrumentation task and the test task apart.</p>
 */
@CompileStatic
abstract class PrepareCoverageRecordingAction implements Action<Task> {
    abstract RegularFileProperty getInstrumentationDatabaseFile()

    abstract DirectoryProperty getRecordingDir()

    @Inject
    abstract FileSystemOperations getFileSystemOperations()

    @Override
    void execute(Task task) {
        File databaseFile = getInstrumentationDatabaseFile().get().asFile
        File recordingDir = getRecordingDir().get().asFile
        getFileSystemOperations().sync { spec ->
            spec.from(databaseFile)
            spec.into(recordingDir)
        }
        ((Test) task).systemProperty('clover.initstring', new File(recordingDir, databaseFile.name).absolutePath)
    }
}
