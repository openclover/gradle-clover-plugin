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

import static com.bmuschko.gradle.clover.CloverUtils.*

import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.artifacts.Configuration
import org.gradle.api.file.Directory
import org.gradle.api.file.FileCollection
import org.gradle.api.file.FileTreeElement
import org.gradle.api.file.RegularFile
import org.gradle.api.plugins.JavaPlugin
import org.gradle.api.plugins.JavaPluginExtension
import org.gradle.api.provider.Provider
import org.gradle.api.specs.Spec
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.SourceSet
import org.gradle.api.tasks.SourceSetContainer
import org.gradle.api.tasks.TaskProvider
import org.gradle.api.tasks.bundling.Jar
import org.gradle.api.tasks.testing.Test
import org.gradle.jvm.toolchain.JavaLauncher
import org.gradle.jvm.toolchain.JavaToolchainService

import com.bmuschko.gradle.clover.internal.PrepareCoverageRecordingAction
import com.bmuschko.gradle.clover.internal.TestOptimizationService

import groovy.transform.CompileDynamic
import groovy.transform.CompileStatic

/**
 * <p>A {@link org.gradle.api.Plugin} that provides a task for creating a code coverage report using Clover.</p>
 *
 * @author Benjamin Muschko
 */
@CompileStatic
class CloverPlugin implements Plugin<Project> {
    static final String CONFIGURATION_NAME = 'clover'
    static final String ANT_CONFIGURATION_NAME = 'cloverAnt'
    static final String EXTENSION_NAME = 'clover'
    static final String GENERATE_REPORT_TASK_NAME = 'cloverGenerateReport'
    static final String AGGREGATE_REPORTS_TASK_NAME = 'cloverAggregateReports'
    static final String AGGREGATE_DATABASES_TASK_NAME = 'cloverAggregateDatabases'
    static final String REPORT_GROUP = 'report'
    static final String CLOVER_GROUP = 'clover'
    static final String DEFAULT_CLOVER_SNAPSHOT = '.clover/coverage.db.snapshot'
    static final String DEFAULT_CLOVER_HISTORY_DIR = '.clover/historypoints'

    /**
     * The OpenClover used when the {@code clover} configuration declares none.
     */
    static final String DEFAULT_OPENCLOVER_DEPENDENCY = 'org.openclover:clover:5.1.1'

    /**
     * The Ant used to run OpenClover's Ant tasks when the {@code cloverAnt} configuration declares none.
     */
    static final String DEFAULT_ANT_DEPENDENCY = 'org.apache.ant:ant:1.10.18'

    @Override
    void apply(Project project) {
        Configuration cloverConfiguration = project.configurations.create(CONFIGURATION_NAME) { Configuration c ->
            c.transitive = true
            c.canBeConsumed = false
            c.description = 'The Clover library to be used for this project.'
            c.defaultDependencies { deps -> deps.add(project.dependencies.create(DEFAULT_OPENCLOVER_DEPENDENCY)) }
        }
        Configuration antConfiguration = project.configurations.create(ANT_CONFIGURATION_NAME) { Configuration c ->
            c.transitive = true
            c.canBeConsumed = false
            c.description = 'The Ant used to run the Clover Ant tasks.'
            c.defaultDependencies { deps -> deps.add(project.dependencies.create(DEFAULT_ANT_DEPENDENCY)) }
        }

        CloverPluginConvention cloverPluginConvention = project.extensions.create(EXTENSION_NAME, CloverPluginConvention)

        PluginContext context = new PluginContext(
            project: project,
            convention: cloverPluginConvention,
            cloverConfiguration: cloverConfiguration,
            antClasspath: project.files(antConfiguration, cloverConfiguration),
            javaLauncher: javaLauncher(project),
            optimizationService: project.gradle.sharedServices.registerIfAbsent(TestOptimizationService.NAME, TestOptimizationService) {}
        )

        TaskProvider<AggregateDatabasesTask> aggregateDatabasesTask = configureAggregateDatabasesTask(context)
        configureActions(context, aggregateDatabasesTask)
        configureGenerateCoverageReportTask(context, aggregateDatabasesTask)
        configureAggregateReportsTask(context)
    }

    /**
     * What the configuration methods share.
     */
    static class PluginContext {
        Project project
        CloverPluginConvention convention
        Configuration cloverConfiguration
        FileCollection antClasspath
        Provider<JavaLauncher> javaLauncher
        Provider<TestOptimizationService> optimizationService
    }

    /**
     * The JVM of the project's Java toolchain, which also runs Ant; none when the project has no Java plugin.
     */
    @CompileDynamic
    private static Provider<JavaLauncher> javaLauncher(Project project) {
        project.provider { project.extensions.findByType(JavaPluginExtension) }.flatMap { JavaPluginExtension java ->
            project.extensions.getByType(JavaToolchainService).launcherFor(java.toolchain)
        }
    }

    private TaskProvider<AggregateDatabasesTask> configureAggregateDatabasesTask(PluginContext context) {
        Project project = context.project
        project.tasks.register(AGGREGATE_DATABASES_TASK_NAME, AggregateDatabasesTask) { AggregateDatabasesTask task ->
            task.description = 'Aggregates Clover code coverage databases for the project.'
            task.group = CLOVER_GROUP
            task.antClasspath.from(context.antClasspath)
            task.aggregationFile.set(project.layout.buildDirectory.file(project.provider { getInitString(context.convention) }))
            task.javaLauncher.set(context.javaLauncher)
        }
    }

    private void configureActions(PluginContext context, TaskProvider<AggregateDatabasesTask> aggregateDatabasesTask) {
        Project project = context.project
        SourceSetsResolver resolver = new SourceSetsResolver(project, context.convention, context.cloverConfiguration)

        // Eager on purpose: wiring a test task registers further tasks, which a lazy configureEach does not allow
        project.tasks.withType(Test) { Test test ->
            // If it is too late for afterEvaluate configure now
            if (project.state.executed) {
                configureActionsForTask(test, context, resolver, aggregateDatabasesTask)
            } else {
                project.afterEvaluate {
                    configureActionsForTask(test, context, resolver, aggregateDatabasesTask)
                }
            }
        }
    }

    private static boolean testTaskEnabled(Test test, CloverPluginConvention cloverPluginConvention) {
        cloverPluginConvention.enabled && !((cloverPluginConvention.includeTasks && !(test.name in cloverPluginConvention.includeTasks)) || test.name in cloverPluginConvention.excludeTasks)
    }

    private static String getInstrumentationTaskName(Test testTask) {
        return "cloverInstrumentCodeFor${testTask.name.capitalize()}"
    }

    private void configureActionsForTask(Test test, PluginContext context, SourceSetsResolver resolver,
                                         TaskProvider<AggregateDatabasesTask> aggregateDatabasesTask) {
        Project project = context.project
        CloverPluginConvention convention = context.convention
        if (!testTaskEnabled(test, convention)) {
            return
        }

        // NB: I believe this is a bug in one of the Android plugins used in the
        // user's build who reported this in Issue #111, adding some defensive
        // logic here to avoid adding to a null pointer.
        FileCollection originalClasspath = test.classpath ?: project.files()
        FileCollection originalTestClassesDirs = test.testClassesDirs
        resolver.register(test, originalClasspath, originalTestClassesDirs)

        Provider<String> initString = project.provider { getInitString(convention, test) }
        Provider<RegularFile> instrumentationDatabase = project.layout.buildDirectory.file(initString)

        // Add instrumentation task
        TaskProvider<CloverInstrumentationTask> instrumentCodeTask = project.tasks.register(getInstrumentationTaskName(test), CloverInstrumentationTask) { CloverInstrumentationTask task ->
            task.dependsOn(originalTestClassesDirs)
            task.antClasspath.from(context.antClasspath)
            task.instrumentationClasspath.from(project.provider { getInstrumentationClasspath(project, originalClasspath) })
            task.groovyClasspath.from(project.provider { hasGroovyPlugin(project) ? getGroovyClasspath(project) : project.files() })
            task.cloverEnabled.set(project.provider { convention.enabled })
            task.compileGroovy.set(project.provider { hasGroovyPlugin(project) })
            task.sourceSets.set(project.provider { resolver.getSourceSets(test) })
            task.testSourceSets.set(project.provider { resolver.getTestSourceSets(test) })
            task.sourceCompatibility.set(project.provider { getSourceCompatibility(project, convention) })
            task.targetCompatibility.set(project.provider { getTargetCompatibility(project, convention) })
            task.includes.set(project.provider { getIncludes(project, convention) as List<String> })
            task.excludes.set(project.provider { convention.excludes })
            task.testIncludes.set(project.provider { getTestIncludes(project, convention) as List<String> })
            task.testExcludes.set(project.provider { getTestExcludes(project, convention) as List<String> })
            task.statementContexts.set(project.provider { contextAttributes(convention.contexts.statements) })
            task.methodContexts.set(project.provider { contextAttributes(convention.contexts.methods) })
            task.executable.set(project.provider { convention.compiler.executable?.absolutePath })
            task.encoding.set(project.provider { convention.compiler.encoding })
            task.instrumentLambda.set(project.provider { convention.instrumentLambda })
            task.debug.set(project.provider { convention.compiler.debug })
            task.flushinterval.set(project.provider { convention.flushinterval })
            task.flushpolicy.set(project.provider { convention.flushpolicy.name() })
            task.additionalArgs.set(project.provider { convention.compiler.additionalArgs })
            task.additionalGroovycOpts.set(project.provider { (Map<String, Object>) convention.compiler.additionalGroovycOpts })
            task.javaLauncher.set(context.javaLauncher)
            task.cloverDatabaseFile.set(instrumentationDatabase)
        }

        FileCollection instrumentedClassDirs = project.files(project.provider { resolver.getSourceSets(test)*.instrumentedClassesDir }).builtBy(instrumentCodeTask)
        FileCollection instrumentedTestClassDirs = project.files(project.provider { resolver.getTestSourceSets(test)*.instrumentedClassesDir }).builtBy(instrumentCodeTask)
        FileCollection originalClassDirs = project.files(project.provider { resolver.getSourceSets(test)*.classesDir })
        FileCollection originalTestClassDirs = project.files(project.provider { resolver.getTestSourceSets(test)*.classesDir })

        test.classpath = instrumentedClassDirs + instrumentedTestClassDirs + originalClasspath - originalClassDirs - originalTestClassDirs + context.cloverConfiguration
        test.testClassesDirs = instrumentedTestClassDirs

        // Generate recording files into a separate directory.  Because the database file and the recording files need to be
        // in the same directory, we make a copy of the database file so that we can keep the outputs separate between the
        // two tasks and avoid any overlaps.
        String testName = test.name
        Provider<Directory> recordingFilesDir = project.layout.buildDirectory.dir(initString.map { String path ->
            String parent = new File(path).parent
            parent ? "${parent}/${testName}".toString() : testName
        })
        Provider<RegularFile> testDatabase = recordingFilesDir.zip(initString) { Directory dir, String path -> dir.file(new File(path).name) }

        // Optimize how tests are executed based on previous results
        OptimizeTestSetAction optimizeTestSetAction = project.objects.newInstance(OptimizeTestSetAction)
        optimizeTestSetAction.optimizeTests.set(project.provider { convention.optimizeTests })
        optimizeTestSetAction.snapshotFile.fileProvider(project.provider { getSnapshotFile(project, convention, test) })
        optimizeTestSetAction.cloverDatabaseFile.set(testDatabase)
        optimizeTestSetAction.antClasspath.from(context.antClasspath)
        optimizeTestSetAction.testSourceDirs.set(project.provider { resolver.getTestSourceSets(test).collectMany { it.srcDirs } as List<File> })
        optimizeTestSetAction.javaLauncher.set(context.javaLauncher)
        optimizeTestSetAction.service.set(context.optimizationService)
        test.usesService(context.optimizationService)
        test.doFirst(optimizeTestSetAction)
        test.include(optimizeTestSetAction.getIncludeSpec(test.path))
        // An optimized run selects no tests at all when nothing they cover has changed
        test.failOnNoDiscoveredTests.convention(project.provider { !convention.optimizeTests })

        PrepareCoverageRecordingAction prepareRecordingAction = project.objects.newInstance(PrepareCoverageRecordingAction)
        prepareRecordingAction.instrumentationDatabaseFile.set(instrumentationDatabase)
        prepareRecordingAction.recordingDir.set(recordingFilesDir)
        test.doFirst(prepareRecordingAction)
        test.inputs.file(instrumentationDatabase).withPropertyName('cloverDatabaseFile').withPathSensitivity(PathSensitivity.RELATIVE)
        test.outputs.dir(recordingFilesDir).withPropertyName('coverageRecordingFiles')

        // Create a snapshot after tests have executed
        CreateSnapshotAction createSnapshotAction = project.objects.newInstance(CreateSnapshotAction)
        createSnapshotAction.optimizeTests.set(project.provider { convention.optimizeTests })
        createSnapshotAction.cloverDatabaseFile.set(testDatabase)
        createSnapshotAction.snapshotFile.fileProvider(project.provider { getSnapshotFile(project, convention, test) })
        createSnapshotAction.antClasspath.from(context.antClasspath)
        createSnapshotAction.javaLauncher.set(context.javaLauncher)
        test.doLast(createSnapshotAction)

        if (project.hasProperty('cloverInstrumentedJar')) {
            // If we are generating instrumented JAR files make sure the jar
            // task now consumes the instrumented classes
            project.pluginManager.withPlugin('java') {
                project.tasks.withType(Jar).configureEach { Jar jar ->
                    jar.from instrumentedClassDirs
                    jar.exclude(new ExcludeOriginalClasses(originalClassDirs))
                }
            }
        }

        aggregateDatabasesTask.configure { AggregateDatabasesTask task ->
            task.dependsOn(test)
            task.cloverDbFiles.from(testDatabase)
        }
    }

    /**
     * Excludes the files of the original (not instrumented) classes directories.
     */
    static class ExcludeOriginalClasses implements Spec<FileTreeElement> {
        private final FileCollection originalClassDirs

        ExcludeOriginalClasses(FileCollection originalClassDirs) {
            this.originalClassDirs = originalClassDirs
        }

        @Override
        boolean isSatisfiedBy(FileTreeElement element) {
            String path = element.file.canonicalPath
            originalClassDirs.files.any { File classesDir -> path.startsWith(classesDir.canonicalPath) }
        }
    }

    private static List<Map<String, Object>> contextAttributes(Collection<? extends CloverContextConvention> contexts) {
        List<Map<String, Object>> result = []
        contexts.each { CloverContextConvention context ->
            Map<String, Object> attributes = [name: (Object) context.name, regexp: (Object) context.regexp]
            if (context instanceof CloverMethodContextConvention) {
                // Add optional method metrics if provided
                CloverMethodContextConvention method = (CloverMethodContextConvention) context
                if (method.maxComplexity != null)
                    attributes.maxComplexity = method.maxComplexity
                if (method.maxStatements != null)
                    attributes.maxStatements = method.maxStatements
                if (method.maxAggregatedComplexity != null)
                    attributes.maxAggregatedComplexity = method.maxAggregatedComplexity
                if (method.maxAggregatedStatements != null)
                    attributes.maxAggregatedStatements = method.maxAggregatedStatements
            }
            result << attributes
        }
        result
    }

    private void configureGenerateCoverageReportTask(PluginContext context, TaskProvider<AggregateDatabasesTask> aggregateDatabasesTask) {
        Project project = context.project
        CloverPluginConvention convention = context.convention
        project.tasks.withType(GenerateCoverageReportTask).configureEach { GenerateCoverageReportTask task ->
            task.coverageDatabaseFiles.from(aggregateDatabasesTask)
            task.cloverDatabaseFile.set(aggregateDatabasesTask.flatMap { it.aggregationFile })
            task.outputs.cacheIf("Historical reports are enabled") { !((GenerateCoverageReportTask) it).historical.get() }
            task.targetPercentage.set(project.provider { convention.targetPercentage })
            task.filter.set(project.provider { convention.report.filter })
            task.testResultsDir.set(project.provider { convention.report.testResultsDir })
            task.testResultsInclude.set(project.provider { convention.report.testResultsInclude })
            configureReportTask(task, context)
        }

        project.tasks.register(GENERATE_REPORT_TASK_NAME, GenerateCoverageReportTask) { GenerateCoverageReportTask task ->
            task.description = 'Generates Clover code coverage report.'
            task.group = REPORT_GROUP
        }
    }

    private void configureAggregateReportsTask(PluginContext context) {
        Project project = context.project
        CloverPluginConvention convention = context.convention
        project.tasks.withType(AggregateReportsTask).configureEach { AggregateReportsTask task ->
            task.databasesToMerge.from(project.provider {
                project.subprojects.collect { Project subproject -> subproject.layout.buildDirectory.file(getInitString(convention)).get().asFile }
            })
            task.mergedCloverDatabaseFile.set(project.layout.buildDirectory.file(project.provider { "${getInitString(convention)}-all".toString() }))
            task.filter.set(project.provider { convention.report.filter })
            task.testResultsDir.set(project.provider { convention.report.testResultsDir })
            task.testResultsInclude.set(project.provider { convention.report.testResultsInclude })
            configureReportTask(task, context)
        }

        // Only add task to root project
        if (project == project.rootProject && project.subprojects.size() > 0) {
            project.tasks.register(AGGREGATE_REPORTS_TASK_NAME, AggregateReportsTask) { AggregateReportsTask task ->
                task.description = 'Aggregates Clover code coverage reports.'
                task.group = REPORT_GROUP
                project.allprojects.each { Project p ->
                    task.dependsOn(p.tasks.withType(GenerateCoverageReportTask))
                }
            }
            // Avoid the root project having both the GenerateCoverageReportTask and
            // the AggregateReportsTask share the reports directory while keeping the
            // original behavior of the root AggregateReportsTask intact.
            project.tasks.withType(GenerateCoverageReportTask).configureEach { GenerateCoverageReportTask task ->
                task.cloverReportBase.set('clover-root')
            }
        }
    }

    /**
     * Configures what all Clover report tasks share.
     */
    @CompileDynamic
    private void configureReportTask(CloverReportTask task, PluginContext context) {
        Project project = context.project
        CloverPluginConvention convention = context.convention
        task.antClasspath.from(context.antClasspath)
        task.javaLauncher.set(context.javaLauncher)
        task.initString.set(project.provider { getInitString(convention) })
        task.reportTitle.convention(project.name)
        task.reportsDir.convention(project.layout.buildDirectory.dir('reports'))
        task.alwaysReport.set(project.provider { convention.report.alwaysReport })
        task.includeFailedTestCoverage.set(project.provider { convention.report.includeFailedTestCoverage })
        task.numThreads.set(project.provider { convention.report.numThreads })
        task.timeoutInterval.set(project.provider { convention.report.timeout })

        task.xml.set(project.provider { convention.report.xml })
        task.json.set(project.provider { convention.report.json })
        task.html.set(project.provider { convention.report.html })
        task.pdf.set(project.provider { convention.report.pdf })

        task.additionalColumns.set(project.provider { convention.report.columns.jsonColumns })

        def historical = convention.report.historical
        task.historical.set(project.provider { historical.enabled })
        task.historyDir.fileProvider(project.provider { getHistoryDir(project, convention) })
        task.historyIncludes.set(project.provider { historical.historyIncludes })
        task.packageFilter.set(project.provider { historical.packageFilter })
        task.from.set(project.provider { historical.from })
        task.to.set(project.provider { historical.to })
        task.added.set(project.provider { historical.jsonAdded })
        task.movers.set(project.provider { historical.jsonMovers })
    }

    /**
     * Gets the Clover snapshot file location.
     *
     * @param project Project
     * @param cloverPluginConvention Clover plugin convention
     * @return the Clover snapshot file location, which may not exist yet
     */
    private static File getSnapshotFile(Project project, CloverPluginConvention cloverPluginConvention, Test testTask) {
        cloverPluginConvention.snapshotFile != null && cloverPluginConvention.snapshotFile != '' ?
            project.file("${cloverPluginConvention.snapshotFile}-${testTask.name}") :
            project.file("${DEFAULT_CLOVER_SNAPSHOT}-${testTask.name}")
    }

    /**
     * Gets the Clover history directory location.
     *
     * @param project Project
     * @param cloverPluginConvention Clover plugin convention
     * @return the Clover history directory location
     */
    private static File getHistoryDir(Project project, CloverPluginConvention cloverPluginConvention) {
        cloverPluginConvention.historyDir != null && cloverPluginConvention.historyDir != '' ?
            project.file(cloverPluginConvention.historyDir) :
            project.file(DEFAULT_CLOVER_HISTORY_DIR)
    }

    /**
     * This construct avoids multiple evaluations of the source sets collections.
     * Without this each call to get the source sets will repeat the
     * computation giving back the same results.
     */
    static class SourceSetsResolver {
        private final Project project
        private final CloverPluginConvention cloverPluginConvention
        private final Configuration cloverConfiguration
        private final Map<String, FileCollection> originalClasspaths = [:]
        private final Map<String, FileCollection> originalTestClassesDirs = [:]
        private final Map<String, List<CloverSourceSet>> sourceSets = [:]
        private final Map<String, List<CloverSourceSet>> testSourceSets = [:]

        SourceSetsResolver(Project project, CloverPluginConvention cloverPluginConvention, Configuration cloverConfiguration) {
            this.project = project
            this.cloverPluginConvention = cloverPluginConvention
            this.cloverConfiguration = cloverConfiguration
        }

        /**
         * Records the classpath and test classes of a test task as they were before Clover replaced them.
         */
        synchronized void register(Test testTask, FileCollection originalClasspath, FileCollection originalTestClassesDir) {
            originalClasspaths[testTask.name] = originalClasspath
            originalTestClassesDirs[testTask.name] = originalTestClassesDir
        }

        synchronized List<CloverSourceSet> getSourceSets(Test testTask) {
            if (!sourceSets.containsKey(testTask.name)) {
                sourceSets[testTask.name] = resolve(testTask, 'main', cloverPluginConvention.additionalSourceSets) { File classesDir ->
                    originalClasspaths[testTask.name].contains(classesDir) && !originalTestClassesDirs[testTask.name].contains(classesDir)
                }
            }
            sourceSets[testTask.name]
        }

        synchronized List<CloverSourceSet> getTestSourceSets(Test testTask) {
            if (!testSourceSets.containsKey(testTask.name)) {
                testSourceSets[testTask.name] = resolve(testTask, 'test', cloverPluginConvention.additionalTestSourceSets) { File classesDir ->
                    originalTestClassesDirs[testTask.name].contains(classesDir)
                }
            }
            testSourceSets[testTask.name]
        }

        /**
         * @param kind main or test: names the directory for the instrumented classes, and the source set whose
         * compile classpath compiles them
         */
        private List<CloverSourceSet> resolve(Test testTask, String kind, List<CloverSourceSet> additional, Closure<Boolean> belongsToTest) {
            List<CloverSourceSet> result = []
            String instrumentedDirPath = "instrumented/${testTask.name}/${kind}"
            SourceSetContainer projectSourceSets = project.extensions.getByType(SourceSetContainer)
            Provider<FileCollection> classpath = project.provider {
                projectSourceSets.getByName(kind).compileClasspath + (FileCollection) cloverConfiguration
            }

            projectSourceSets.each { SourceSet sourceSet ->
                if (hasJavaPlugin(project) && belongsToTest.call(javaClassesDir(sourceSet))) {
                    result << create(false, 'java', sourceSet.java.srcDirs, javaClassesDir(sourceSet), "${instrumentedDirPath}/java", classpath)
                }
                if (hasGroovyPlugin(project) && belongsToTest.call(groovyClassesDir(sourceSet))) {
                    result << create(true, 'groovy', groovySrcDirs(sourceSet), groovyClassesDir(sourceSet), "${instrumentedDirPath}/groovy", classpath)
                }
            }

            additional.each { CloverSourceSet sourceSet ->
                CloverSourceSet additionalSourceSet = CloverSourceSet.from(project.objects, sourceSet)
                additionalSourceSet.groovy = hasGroovySource(additionalSourceSet.srcDirs)
                additionalSourceSet.instrumentedClassesDir = project.layout.buildDirectory.dir("${instrumentedDirPath}/${additionalSourceSet.name}").get().asFile
                additionalSourceSet.compileClasspath.from(classpath)
                result << additionalSourceSet
            }

            result
        }

        private CloverSourceSet create(boolean groovy, String name, Set<File> srcDirs, File classesDir, String instrumentedDir,
                                       Provider<FileCollection> classpath) {
            CloverSourceSet cloverSourceSet = project.objects.newInstance(CloverSourceSet)
            cloverSourceSet.groovy = groovy
            cloverSourceSet.name = name
            cloverSourceSet.srcDirs.addAll(srcDirs)
            cloverSourceSet.classesDir = classesDir
            cloverSourceSet.instrumentedClassesDir = project.layout.buildDirectory.dir(instrumentedDir).get().asFile
            cloverSourceSet.compileClasspath.from(classpath)
            cloverSourceSet
        }

        @CompileDynamic
        private static File javaClassesDir(SourceSet sourceSet) {
            sourceSet.java.classesDirectory.get().asFile
        }

        @CompileDynamic
        private static File groovyClassesDir(SourceSet sourceSet) {
            sourceSet.groovy.classesDirectory.get().asFile
        }

        @CompileDynamic
        private static Set<File> groovySrcDirs(SourceSet sourceSet) {
            sourceSet.groovy.srcDirs
        }

        private boolean hasGroovySource(Collection<File> dirs) {
            for (File dir : dirs) {
                if (!project.fileTree([dir: dir, includes: ['**/*.groovy']]).files.isEmpty()) {
                    return true
                }
            }
            return false
        }
    }

    /**
     * Checks to see if Java plugin got applied to project.
     *
     * @param project Project
     * @return Flag
     */
    private static boolean hasJavaPlugin(Project project) {
        project.plugins.hasPlugin(JavaPlugin)
    }
}
