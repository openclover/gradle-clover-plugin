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

import groovy.transform.CompileStatic
import groovy.xml.MarkupBuilder
import org.gradle.api.GradleException
import org.gradle.api.logging.LogLevel
import org.gradle.api.logging.Logger
import org.gradle.jvm.toolchain.JavaLauncher
import org.gradle.process.ExecOperations
import org.gradle.process.ExecResult
import org.gradle.process.JavaExecSpec

import java.nio.charset.Charset

/**
 * Runs OpenClover's Ant tasks in a separate Ant process.
 *
 * <p>Gradle 9.9 deprecates its built-in Ant integration ({@code AntBuilder} and friends) and Gradle 10
 * removes it. OpenClover's integration is its Ant tasks, so rather than relying on Gradle's copy of
 * Ant, the plugin brings its own (see the {@code cloverAnt} configuration) and runs
 * {@code org.apache.tools.ant.Main} on a build file written for the occasion. The process classpath
 * holds Ant, OpenClover and, when compiling Groovy, the project's own Groovy, so nothing from
 * Gradle's runtime (in particular its embedded Groovy) leaks into instrumentation.</p>
 *
 * <p>The equivalent manual call is:
 * {@code java -cp <ant+clover jars> org.apache.tools.ant.Main -f <build>.xml run}.
 * The generated build file is kept in the task's temporary directory for troubleshooting.</p>
 */
@CompileStatic
final class AntExecution {
    static final String ANT_MAIN = 'org.apache.tools.ant.Main'
    static final String TARGET = 'run'

    private AntExecution() {}

    /**
     * Writes an Ant build file and runs it.
     *
     * @param execOperations Gradle's process launcher
     * @param classpath Ant, OpenClover and anything else the Ant tasks need to load
     * @param javaLauncher the JVM to run Ant with, or null for the one running Gradle
     * @param workDir directory for the build file; it is also Ant's basedir
     * @param name a name for the build file and for messages
     * @param logger where to send Ant's output
     * @param outputLevel the level at which Ant's standard output is logged
     * @param body writes the content of the target; it is given the {@link MarkupBuilder} to write with
     */
    static void run(ExecOperations execOperations, Iterable<File> classpath, JavaLauncher javaLauncher, File workDir,
                    String name, Logger logger, LogLevel outputLevel, Closure<?> body) {
        File buildFile = writeBuildFile(workDir, name, body)

        LineLoggingOutputStream out = new LineLoggingOutputStream(logger, outputLevel)
        LineLoggingOutputStream err = new LineLoggingOutputStream(logger, LogLevel.WARN)
        ExecResult result
        try {
            result = execOperations.javaexec { JavaExecSpec spec ->
                if (javaLauncher != null) {
                    spec.executable = javaLauncher.executablePath.asFile.absolutePath
                }
                spec.classpath(classpath)
                spec.mainClass.set(ANT_MAIN)
                spec.workingDir = workDir
                // Report generation uses AWT (PDF reports); headless, the JVM opens no window and on
                // macOS takes no Dock icon or focus, and it needs no display on CI
                spec.systemProperty('java.awt.headless', 'true')
                List<String> args = ['-noinput', '-emacs', '-logger', 'org.apache.tools.ant.NoBannerLogger',
                                     '-buildfile', buildFile.absolutePath]
                if (logger.isDebugEnabled()) {
                    args << '-verbose'
                }
                args << TARGET
                spec.args(args)
                spec.standardOutput = out
                spec.errorOutput = err
                spec.ignoreExitValue = true
            }
        } finally {
            out.close()
            err.close()
        }
        if (result.exitValue != 0) {
            throw new GradleException("OpenClover failed during '${name}' (Ant exited with ${result.exitValue}). " +
                "See the Ant output above; the Ant build file is ${buildFile}.")
        }
    }

    static File writeBuildFile(File workDir, String name, Closure<?> body) {
        workDir.mkdirs()
        File buildFile = new File(workDir, "${name}.xml")
        buildFile.withWriter('UTF-8') { Writer writer ->
            writer.write('<?xml version="1.0" encoding="UTF-8"?>\n')
            MarkupBuilder xml = new MarkupBuilder(new IndentPrinter(writer, '  ', true))
            xml.omitNullAttributes = true
            xml.doubleQuotes = true
            // The body names its elements through the builder parameter (xml.fileset(...)), so a call it makes
            // to one of its owner's methods is never mistaken for an element.
            xml.invokeMethod('project', [[name: name, default: TARGET, basedir: workDir.absolutePath], {
                xml.invokeMethod('taskdef', [[resource: 'cloverlib.xml']] as Object[])
                xml.invokeMethod('target', [[name: TARGET], { body.call(xml) }] as Object[])
            }] as Object[])
        }
        buildFile
    }

    /**
     * Sends each line written to it to a Gradle logger, dropping Ant's own banner lines.
     */
    @CompileStatic
    static final class LineLoggingOutputStream extends OutputStream {
        private static final List<String> NOISE = ['BUILD SUCCESSFUL', 'Total time:', 'Buildfile:']

        private final Logger logger
        private final LogLevel level
        private final ByteArrayOutputStream buffer = new ByteArrayOutputStream()

        LineLoggingOutputStream(Logger logger, LogLevel level) {
            this.logger = logger
            this.level = level
        }

        @Override
        void write(int b) {
            if (b == ('\n' as char) as int) {
                flushLine()
            } else if (b != ('\r' as char) as int) {
                buffer.write(b)
            }
        }

        @Override
        void close() {
            flushLine()
        }

        private void flushLine() {
            if (buffer.size() == 0) {
                return
            }
            String line = buffer.toString(Charset.defaultCharset().name())
            buffer.reset()
            if (!line.isBlank() && !NOISE.any { String noise -> line.startsWith(noise) }) {
                logger.log(level, line)
            }
        }
    }
}
