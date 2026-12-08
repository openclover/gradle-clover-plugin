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

import org.gradle.api.DefaultTask
import org.gradle.api.InvalidUserDataException
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.logging.LogLevel
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Classpath
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.Nested
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.TaskAction
import org.gradle.jvm.toolchain.JavaLauncher
import org.gradle.process.ExecOperations
import org.gradle.work.DisableCachingByDefault

import com.bmuschko.gradle.clover.internal.AntExecution

/**
 * Base class for Clover report tasks.
 *
 * @author Benjamin Muschko
 */
@DisableCachingByDefault(because = 'Abstract base class; each report task declares its own caching')
abstract class CloverReportTask extends DefaultTask {
    /**
     * Ant and OpenClover, the classpath of the Ant process.
     */
    @Classpath
    abstract ConfigurableFileCollection getAntClasspath()

    /**
     * The location to write the Clover coverage database.
     */
    @Input
    abstract Property<String> getInitString()

    /**
     * Directory for writing reports.
     */
    @Internal
    abstract DirectoryProperty getReportsDir()

    /**
     * The title of the reports.
     */
    @Input
    abstract Property<String> getReportTitle()

    // Current report parameters
    @Input
    abstract Property<Boolean> getAlwaysReport()
    @Input
    abstract Property<Boolean> getIncludeFailedTestCoverage()
    @Input
    abstract Property<Integer> getNumThreads()
    @Input @Optional
    abstract Property<String> getTimeoutInterval()

    // Enabled report types.
    @Input
    abstract Property<Boolean> getXml()
    @Input
    abstract Property<Boolean> getJson()
    @Input
    abstract Property<Boolean> getHtml()
    @Input
    abstract Property<Boolean> getPdf()
    @Input
    abstract Property<Boolean> getHistorical()

    @Input
    abstract ListProperty<String> getAdditionalColumns()

    /**
     * Optional Clover history directory.
     */
    @Internal
    abstract DirectoryProperty getHistoryDir()

    // Historical report parameters.
    @Optional
    @Input
    abstract Property<String> getHistoryIncludes()
    @Optional
    @Input
    abstract Property<String> getPackageFilter()
    @Optional
    @Input
    abstract Property<String> getFrom()
    @Optional
    @Input
    abstract Property<String> getTo()
    @Optional
    @Input
    abstract Property<String> getAdded()
    @Optional
    @Input
    abstract ListProperty<String> getMovers()

    @Internal
    abstract Property<String> getCloverReportBase()

    /**
     * The JVM that runs Ant.
     */
    @Nested @Optional
    abstract Property<JavaLauncher> getJavaLauncher()

    @Inject
    abstract ExecOperations getExecOperations()

    CloverReportTask() {
        getCloverReportBase().convention('clover')
    }

    @OutputDirectory
    @Optional
    File getHistoryDirOrNull() {
        return getHistorical().get() ? getHistoryDir().get().asFile : null
    }

    @OutputDirectory
    File getCloverReportsDir() {
        return getReportsDir().dir(getCloverReportBase()).get().asFile
    }

    /**
     * Checks to see if at least on report type is selected.
     *
     * @return Flag
     */
    private boolean isAtLeastOneReportTypeSelected() {
        getXml().get() || getJson().get() || getHtml().get() || getPdf().get()
    }

    /**
     * Gets selected report types.
     *
     * @return Selected report types.
     */
    private List getSelectedReportTypes() {
        def selectedReportTypes = []

        if(getXml().get()) {
            selectedReportTypes << ReportType.XML.format
        }
        if(getJson().get()) {
            selectedReportTypes << ReportType.JSON.format
        }
        if(getHtml().get()) {
            selectedReportTypes << ReportType.HTML.format
        }
        if(getPdf().get()) {
            selectedReportTypes << ReportType.PDF.format
        }

        selectedReportTypes
    }

    /**
     * Validates configuration before running the task.
     */
    private void validateConfiguration() {
        if(!isAtLeastOneReportTypeSelected()) {
            throw new InvalidUserDataException("No report type selected. Please pick at least one: ${ReportType.getAllFormats()}.")
        }
        else {
            logger.info "Selected report types = ${getSelectedReportTypes()}"
        }
    }

    /**
     * Writes reports.
     *
     * @param filter Optional filter
     */
    protected void writeReports(def xml, String filter, String testResultsDir = null, String testResultsInclude = null) {
        File cloverReportDir = getCloverReportsDir()

        if (getHistorical().get()) {
            createHistoryPoint(xml, testResultsDir, testResultsInclude)
        }

        if(getXml().get()) {
            writeReport(xml, new File(cloverReportDir, 'clover.xml'), ReportType.XML, filter, testResultsDir, testResultsInclude)
        }

        if(getJson().get()) {
            writeReport(xml, new File(cloverReportDir, 'json'), ReportType.JSON, filter, testResultsDir, testResultsInclude)
        }

        if(getHtml().get()) {
            writeReport(xml, new File(cloverReportDir, 'html'), ReportType.HTML, filter, testResultsDir, testResultsInclude)
        }

        if(getPdf().get()) {
            writeReport(xml, new File(cloverReportDir, 'clover.pdf'), ReportType.PDF, filter, testResultsDir, testResultsInclude)
        }
    }

    protected void createHistoryPoint(def xml, String testResultsDir, String testResultsInclude) {
        xml.'clover-historypoint'(initString: databasePath, historyDir: getHistoryDir().get().asFile.absolutePath, overwrite: 'true') {
            if (testResultsDir) {
                xml.testresults(dir: testResultsDir, includes: testResultsInclude)
            }
        }
    }

    /**
     * Writes the report with a given type.
     *
     * @param outfile Report output file
     * @param reportType Report type
     * @param filter Optional filter
     */
    protected void writeReport(def xml, File outfile, ReportType reportType, String filter, String testResultsDir, String testResultsInclude) {
        xml.'clover-report'(initString: databasePath) {
            def params = [
                outfile: outfile.absolutePath,
                title: getReportTitle().get(),
                alwaysReport: getAlwaysReport().get(),
                includeFailedTestCoverage: getIncludeFailedTestCoverage().get(),
                numThreads: getNumThreads().get(),
            ]
            if (getTimeoutInterval().getOrNull()) {
                params.timeout = getTimeoutInterval().get()
            }
            if (reportType == ReportType.PDF)
                params.summary = 'true'
            def formatParams = [ type: reportType.format ]
            if (filter) {
                formatParams.filter = filter
            }

            xml.current(params) {
                xml.format(formatParams)
                if (testResultsDir) {
                    xml.testresults(dir: testResultsDir, includes: testResultsInclude)
                }
                if (getAdditionalColumns().get()) {
                    xml.columns {
                        for (String jsonString in getAdditionalColumns().get()) {
                            CloverReportColumn col = CloverReportColumn.fromJson(jsonString)
                            xml."${col.getColumn()}"(col.getAttributes())
                        }
                    }
                }
            }

            // Historical report is supported only for HTML and PDF reports
            if (getHistorical().get() && (reportType == ReportType.HTML || reportType == ReportType.PDF)) {
                File historicalOutfile = reportType == ReportType.PDF ? new File(outfile.parentFile, 'historical.pdf') : outfile
                def historyParams = [ outfile: historicalOutfile.absolutePath, title: getReportTitle().get(),
                                      historyDir: getHistoryDir().get().asFile.absolutePath, historyIncludes: getHistoryIncludes().getOrNull() ]
                if (getPackageFilter().getOrNull()) {
                    historyParams.packageFilter = getPackageFilter().get()
                }
                if (getFrom().getOrNull()) {
                    historyParams.from = getFrom().get()
                }
                if (getTo().getOrNull()) {
                    historyParams.to = getTo().get()
                }

                xml.historical(historyParams) {
                    xml.format(formatParams)
                    xml.overview()
                    xml.coverage()
                    xml.metrics()

                    if (getAdded().getOrNull()) {
                        HistoricalAdded added = HistoricalAdded.fromJson(getAdded().get())
                        xml.added(range: added.range, interval: added.interval)
                    }
                    for (String jsonString : getMovers().getOrElse([])) {
                        HistoricalMover mover = HistoricalMover.fromJson(jsonString)
                        xml.movers(threshold: "${mover.threshold}%", range: mover.range, interval: mover.interval)
                    }
                }
            }
        }
    }

    @Internal
    protected String getDatabasePath() {
        return getDatabaseFile().canonicalPath
    }

    /**
     * Runs the given Ant target body with OpenClover's tasks available.
     */
    protected void runAnt(String name, Closure<?> body) {
        AntExecution.run(getExecOperations(), getAntClasspath().files, getJavaLauncher().getOrNull(), getTemporaryDir(),
            name, logger, LogLevel.INFO, body)
    }

    @TaskAction
    void start() {
        validateConfiguration()
        generateCodeCoverage()
    }

    abstract void generateCodeCoverage()

    @Internal
    abstract File getDatabaseFile()
}
