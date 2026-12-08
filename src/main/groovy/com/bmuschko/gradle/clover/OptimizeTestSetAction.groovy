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
import org.gradle.api.file.FileTreeElement
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.logging.LogLevel
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.api.provider.Provider
import org.gradle.api.specs.Spec
import org.gradle.jvm.toolchain.JavaLauncher
import org.gradle.process.ExecOperations

import com.bmuschko.gradle.clover.internal.AntExecution
import com.bmuschko.gradle.clover.internal.TestOptimizationService

/**
 * Action which optimizes the test set, based on information collected by Clover about previous test runs.
 *
 * <p>The action runs before the tests. It asks OpenClover which test sources are affected by changes
 * since the snapshot, and records the matching class files in the {@link TestOptimizationService}.
 * The test task's {@link #getIncludeSpec() include spec} then reads them from there.</p>
 *
 * @see https://confluence.atlassian.com/display/CLOVER/About+Test+Optimization
 * @see https://confluence.atlassian.com/display/CLOVER/Test+Optimization+Quick+Start+Guide
 * @see CreateSnapshotAction
 * @author Daniel Gredler
 */
abstract class OptimizeTestSetAction implements Action<Task> {
    abstract Property<Boolean> getOptimizeTests()

    abstract RegularFileProperty getSnapshotFile()

    /**
     * The test task's copy of the Clover database.
     */
    abstract RegularFileProperty getCloverDatabaseFile()

    abstract ConfigurableFileCollection getAntClasspath()

    abstract ListProperty<File> getTestSourceDirs()

    abstract Property<JavaLauncher> getJavaLauncher()

    abstract Property<TestOptimizationService> getService()

    @Inject
    abstract ExecOperations getExecOperations()

    @Override
    void execute(Task task) {
        TestOptimizationService service = getService().get()
        service.clear(task.path)

        File snapshotFile = getSnapshotFile().getAsFile().getOrNull()
        if (!getOptimizeTests().get() || snapshotFile == null || !snapshotFile.exists()) {
            return
        }

        task.logger.info 'Optimizing test set.'
        List<File> testSrcDirs = getTestSourceDirs().get().findAll { it.exists() }
        File resultFile = new File(task.temporaryDir, 'clover-optimized-testset.txt')
        resultFile.delete()

        AntExecution.run(getExecOperations(), getAntClasspath().files, getJavaLauncher().getOrNull(), task.temporaryDir,
            'clover-optimize', task.logger, LogLevel.LIFECYCLE) { xml ->
            xml.property(name: 'clover.initstring', value: getCloverDatabaseFile().get().asFile.absolutePath)
            // The optimized test set is a resource collection; list it with paths relative to the source directories
            xml.pathconvert(property: 'clover.optimized.testset', pathsep: '${line.separator}', dirsep: '/') {
                xml.'clover-optimized-testset'(snapshotFile: snapshotFile.absolutePath, debug: true) {
                    testSrcDirs.each { File testSrcDir ->
                        xml.fileset(dir: testSrcDir.absolutePath)
                    }
                }
                testSrcDirs.each { File testSrcDir ->
                    xml.map(from: testSrcDir.absolutePath + File.separator, to: '')
                }
            }
            xml.echo(file: resultFile.absolutePath, message: '${clover.optimized.testset}', encoding: 'UTF-8')
        }

        // The Clover optimizer operates in terms of source files (*.java, *.groovy), but Gradle's test config operates in terms of classes (*.class)
        Set<String> includes = resultFile.readLines('UTF-8').findAll { it.trim() }.collect { String source ->
            source.trim().replaceAll(/\.(java|groovy)$/, '.class')
        } as Set<String>
        service.setIncludes(task.path, includes)

        task.logger.info 'Finished optimizing test set.'
    }

    /**
     * The spec to add to the test task's includes. It accepts every class file until this action has run
     * in the current build, so that Gradle sees the full set of test classes when it checks the task's inputs.
     */
    Spec<FileTreeElement> getIncludeSpec(String taskPath) {
        new OptimizedTestSetSpec(getService(), taskPath)
    }

    static class OptimizedTestSetSpec implements Spec<FileTreeElement> {
        private final Provider<TestOptimizationService> service
        private final String taskPath

        OptimizedTestSetSpec(Provider<TestOptimizationService> service, String taskPath) {
            this.service = service
            this.taskPath = taskPath
        }

        @Override
        boolean isSatisfiedBy(FileTreeElement element) {
            Set<String> includes = service.get().getIncludes(taskPath)
            if (includes == null || element.directory) {
                return true
            }
            String path = element.path
            includes.any { String include -> path.endsWith(include) }
        }
    }
}
