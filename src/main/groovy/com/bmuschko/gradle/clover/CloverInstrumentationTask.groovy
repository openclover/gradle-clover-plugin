package com.bmuschko.gradle.clover

import javax.inject.Inject

import org.gradle.api.DefaultTask
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.FileCollection
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.logging.LogLevel
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.MapProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Classpath
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.Nested
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.TaskAction
import org.gradle.jvm.toolchain.JavaLauncher
import org.gradle.process.ExecOperations

import com.bmuschko.gradle.clover.internal.AntExecution

/**
 * Instruments the sources of a test task's source sets with OpenClover and compiles them.
 */
@CacheableTask
abstract class CloverInstrumentationTask extends DefaultTask {
    /**
     * Ant and OpenClover, the classpath of the Ant process.
     */
    @Classpath
    abstract ConfigurableFileCollection getAntClasspath()

    /**
     * The test task's original classpath. Its libraries (not its directories) go on the Ant process classpath.
     */
    @Classpath
    abstract ConfigurableFileCollection getInstrumentationClasspath()

    /**
     * The project's Groovy, used to run {@code groovyc}.
     */
    @Classpath
    abstract ConfigurableFileCollection getGroovyClasspath()

    @Input
    abstract Property<Boolean> getCloverEnabled()

    @Input
    abstract Property<Boolean> getCompileGroovy()

    @Nested
    abstract ListProperty<CloverSourceSet> getSourceSets()

    @Nested
    abstract ListProperty<CloverSourceSet> getTestSourceSets()

    @Input @Optional
    abstract Property<String> getSourceCompatibility()

    @Input @Optional
    abstract Property<String> getTargetCompatibility()

    @Input @Optional
    abstract Property<String> getExecutable()

    @Input @Optional
    abstract Property<String> getEncoding()

    @Input @Optional
    abstract ListProperty<String> getIncludes()

    @Input @Optional
    abstract ListProperty<String> getExcludes()

    @Input @Optional
    abstract ListProperty<String> getTestIncludes()

    @Input @Optional
    abstract ListProperty<String> getTestExcludes()

    @Input @Optional
    abstract Property<String> getInstrumentLambda()

    /**
     * Statement contexts, each as the attributes of an Ant {@code statementContext}.
     */
    @Input
    abstract ListProperty<Map<String, Object>> getStatementContexts()

    /**
     * Method contexts, each as the attributes of an Ant {@code methodContext}.
     */
    @Input
    abstract ListProperty<Map<String, Object>> getMethodContexts()

    @Input
    abstract Property<Boolean> getDebug()

    @Internal
    abstract Property<Integer> getFlushinterval()

    @Input @Optional
    abstract Property<String> getFlushpolicy()

    @Input @Optional
    abstract Property<String> getAdditionalArgs()

    @Input @Optional
    abstract MapProperty<String, Object> getAdditionalGroovycOpts()

    /**
     * The JVM that runs Ant, and with it {@code javac} and {@code groovyc}.
     */
    @Nested @Optional
    abstract Property<JavaLauncher> getJavaLauncher()

    @OutputFile
    abstract RegularFileProperty getCloverDatabaseFile()

    @Inject
    abstract ExecOperations getExecOperations()

    @TaskAction
    void instrumentCode() {
        logger.info 'Starting to instrument code using Clover.'

        List<CloverSourceSet> mainSourceSets = getSourceSets().get()
        List<CloverSourceSet> testSourceSets = getTestSourceSets().get()
        (mainSourceSets + testSourceSets).each { CloverSourceSet sourceSet ->
            // Start from empty output directories so that classes of deleted sources do not linger
            sourceSet.instrumentedClassesDir.deleteDir()
            sourceSet.instrumentedClassesDir.mkdirs()
        }
        File databaseFile = getCloverDatabaseFile().get().asFile
        databaseFile.parentFile.mkdirs()

        // Directories are filtered here, at execution time, so the configuration does not depend on which exist
        FileCollection classpath = getAntClasspath() + getInstrumentationClasspath().filter { File file -> !file.directory }
        if (getCompileGroovy().get()) {
            classpath = classpath + getGroovyClasspath()
        }

        AntExecution.run(getExecOperations(), classpath.files, getJavaLauncher().getOrNull(), getTemporaryDir(),
            'clover-instrument', logger, LogLevel.INFO) { xml ->
            xml.'clover-clean'(initString: databaseFile.absolutePath)
            writeCloverSetup(xml, databaseFile, mainSourceSets, testSourceSets)
            if (getCompileGroovy().get()) {
                xml.taskdef(name: 'groovyc', classname: 'org.codehaus.groovy.ant.Groovyc')
            }
            writeCompilation(xml, mainSourceSets, testSourceSets)
        }

        (mainSourceSets + testSourceSets).each { CloverSourceSet sourceSet ->
            if (!CloverSourceSetUtils.getValidSourceDirs(sourceSet).empty) {
                addMarkerFile(sourceSet.instrumentedClassesDir)
            }
        }

        logger.info 'Finished instrumenting code using Clover.'
    }

    protected void writeCloverSetup(def xml, File databaseFile, List<CloverSourceSet> mainSourceSets, List<CloverSourceSet> testSourceSets) {
        List<File> srcDirs = CloverSourceSetUtils.getValidSourceDirs(mainSourceSets)
        List<File> testSrcDirs = CloverSourceSetUtils.getValidSourceDirs(testSourceSets)

        xml.'clover-setup'(getCloverSetupAttributes(databaseFile)) {
            srcDirs.each { File srcDir ->
                writeFileset(xml, srcDir, getIncludes().getOrElse([]), getExcludes().getOrElse([]))
            }
            testSrcDirs.each { File testSrcDir ->
                writeFileset(xml, testSrcDir, getTestIncludes().getOrElse([]), getTestExcludes().getOrElse([]))
            }

            // Apply statement and method coverage contexts
            getStatementContexts().get().each { Map<String, Object> context ->
                xml.statementContext(context)
            }
            getMethodContexts().get().each { Map<String, Object> context ->
                xml.methodContext(context)
            }
        }
    }

    protected static void writeFileset(def xml, File dir, List<String> includes, List<String> excludes) {
        xml.fileset(dir: dir.absolutePath) {
            includes.each { String include ->
                xml.include(name: include)
            }
            excludes.each { String exclude ->
                xml.exclude(name: exclude)
            }
        }
    }

    protected Map<String, Object> getCloverSetupAttributes(File databaseFile) {
        Map<String, Object> attributes = [initString: databaseFile.absolutePath]

        if (getSourceCompatibility().isPresent()) {
            attributes.source = getSourceCompatibility().get()
        }
        if (!getCloverEnabled().get()) {
            attributes.enabled = 'false'
        }
        if (getInstrumentLambda().isPresent()) {
            attributes.instrumentLambda = getInstrumentLambda().get()
        }
        attributes.flushinterval = getFlushinterval().get()
        attributes.flushpolicy = getFlushpolicy().getOrNull()
        attributes.encoding = getEncoding().getOrNull()

        attributes
    }

    /**
     * Compiles main and test classes. Groovy source sets are compiled with the joint compiler.
     *
     * <p>Within main and within test, each compilation sees the classes compiled before it, as Gradle's
     * own compilations do: the Groovy code of a source set can use its Java code.</p>
     */
    protected void writeCompilation(def xml, List<CloverSourceSet> mainSourceSets, List<CloverSourceSet> testSourceSets) {
        List<File> compiledMainClasses = []
        for (CloverSourceSet sourceSet : mainSourceSets) {
            writeCompile(xml, sourceSet, sourceSet.compileClasspath.files + compiledMainClasses)
            compiledMainClasses << sourceSet.instrumentedClassesDir
        }

        List<File> nonTestClasses = mainSourceSets.collect { it.classesDir }
        List<File> compiledTestClasses = []
        for (CloverSourceSet sourceSet : testSourceSets) {
            writeCompile(xml, sourceSet, sourceSet.compileClasspath.files + nonTestClasses + compiledTestClasses)
            compiledTestClasses << sourceSet.instrumentedClassesDir
        }
    }

    protected void writeCompile(def xml, CloverSourceSet sourceSet, Collection<File> classpath) {
        Collection<File> srcDirs = CloverSourceSetUtils.getValidSourceDirs(sourceSet)
        if (srcDirs.empty) {
            return
        }
        String classpathString = classpath.collect { it.absolutePath }.join(File.pathSeparator)
        String args = getAdditionalArgs().getOrNull()
        String destDir = sourceSet.instrumentedClassesDir.absolutePath

        if (sourceSet.groovy) {
            Map<String, Object> groovycAttrs = [destdir: destDir, classpath: classpathString, encoding: getEncoding().getOrNull()]
            groovycAttrs.putAll(getAdditionalGroovycOpts().getOrElse([:]))
            xml.groovyc(groovycAttrs) {
                srcDirs.each { File srcDir ->
                    xml.src(path: srcDir.absolutePath)
                }
                xml.javac(source: getSourceCompatibility().getOrNull(), target: getTargetCompatibility().getOrNull(),
                          encoding: getEncoding().getOrNull(), debug: getDebug().get()) {
                    if (args) {
                        xml.compilerarg(line: args)
                    }
                }
            }
        } else {
            xml.javac(destdir: destDir, source: getSourceCompatibility().getOrNull(), target: getTargetCompatibility().getOrNull(),
                      includeantruntime: false, classpath: classpathString, encoding: getEncoding().getOrNull(),
                      executable: getExecutable().getOrNull(), debug: getDebug().get()) {
                srcDirs.each { File srcDir ->
                    xml.src(path: srcDir.absolutePath)
                }
                if (args) {
                    xml.compilerarg(line: args)
                }
            }
        }
    }

    /**
     * Adds a marker file to the destination directory.
     */
    protected static void addMarkerFile(File destDir) {
        File marker = new File(destDir, "clover.instrumented")
        marker.text = "the classes in this directory are instrumented with clover"
    }
}
