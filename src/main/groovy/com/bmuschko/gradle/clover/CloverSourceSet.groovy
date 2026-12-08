package com.bmuschko.gradle.clover

import org.gradle.api.model.ObjectFactory
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity

import java.util.concurrent.Callable

import javax.inject.Inject

import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.FileCollection

import groovy.transform.CompileStatic

@CompileStatic
class CloverSourceSet {
    @Internal
    final UUID uuid = UUID.randomUUID()

    String name

    @InputFiles @PathSensitive(PathSensitivity.RELATIVE) Collection<File> srcDirs = new LinkedHashSet<File>()

    @Internal File classesDir
    void setClassesDir(File classesDir) {
        this.classesDir = classesDir
    }

    private final ConfigurableFileCollection classesDirInput

    /**
     * The classes directory as an input. A file collection tolerates a directory that does not exist yet
     * without checking for it, which keeps the configuration cache independent of the build directory's state.
     */
    @InputFiles @PathSensitive(PathSensitivity.RELATIVE)
    FileCollection getClassesDirInput() {
        return classesDirInput
    }

    @OutputDirectory File instrumentedClassesDir
    void setInstrumentedClassesDir(File instrumentedClassesDir) {
        this.instrumentedClassesDir = instrumentedClassesDir
    }

    private boolean groovy = false
    @Input boolean isGroovy() {
        groovy
    }
    void setGroovy(boolean groovy) {
        this.groovy = groovy
    }

    private final ConfigurableFileCollection compileClasspath

    @Inject
    CloverSourceSet(ObjectFactory objects) {
        compileClasspath = objects.fileCollection()
        classesDirInput = objects.fileCollection().from({ classesDir } as Callable<File>)
    }

    @InputFiles @PathSensitive(PathSensitivity.RELATIVE)
    ConfigurableFileCollection getCompileClasspath() {
        return compileClasspath
    }

    @Internal
    String getName() {
        return name == null ? uuid.toString() : name
    }


    static CloverSourceSet from(ObjectFactory objects, CloverSourceSet other) {
        CloverSourceSet newSourceSet = objects.newInstance(CloverSourceSet)
        newSourceSet.with {
            name = other.name
            groovy = other.groovy
            srcDirs = other.srcDirs
            classesDir = other.classesDir
        }
        return newSourceSet
    }

    @Override
    String toString() {
        return "CloverSourceSet{" +
                "name='" + name + '\'' +
                ", groovy=" + groovy +
                ", srcDirs=" + srcDirs +
                ", classesDir=" + classesDir +
                ", instrumentedClassesDir=" + instrumentedClassesDir +
                '}'
    }
}
