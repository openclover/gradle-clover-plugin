package com.bmuschko.gradle.clover

import javax.inject.Inject

import org.gradle.api.DefaultTask
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.logging.LogLevel
import org.gradle.api.provider.Property
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Classpath
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Nested
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.jvm.toolchain.JavaLauncher
import org.gradle.process.ExecOperations

import com.bmuschko.gradle.clover.internal.AntExecution

@CacheableTask
abstract class AggregateDatabasesTask extends DefaultTask {
    /**
     * Ant and OpenClover, the classpath of the Ant process.
     */
    @Classpath
    abstract ConfigurableFileCollection getAntClasspath()

    @InputFiles
    @PathSensitive(PathSensitivity.RELATIVE)
    abstract ConfigurableFileCollection getCloverDbFiles()

    /**
     * The Clover coverage database resulting from the merge.
     */
    @OutputFile
    abstract RegularFileProperty getAggregationFile()

    /**
     * The JVM that runs Ant.
     */
    @Nested @Optional
    abstract Property<JavaLauncher> getJavaLauncher()

    @Inject
    abstract ExecOperations getExecOperations()

    @TaskAction
    void aggregateDatabases() {
        List<File> existing = getCloverDbFiles().files.findAll { File cloverDbFile -> cloverDbFile.exists() } as List<File>
        if (existing) {
            File aggregationFile = getAggregationFile().get().asFile
            AntExecution.run(getExecOperations(), getAntClasspath().files, getJavaLauncher().getOrNull(), getTemporaryDir(),
                'clover-merge', logger, LogLevel.INFO) { xml ->
                xml.'clover-merge'(initString: aggregationFile.canonicalPath) {
                    existing.each { File cloverDbFile ->
                        xml.cloverDb(initString: cloverDbFile.canonicalPath)
                    }
                }
            }
        }
    }
}
