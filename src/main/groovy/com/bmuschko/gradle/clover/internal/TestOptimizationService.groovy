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

import java.util.concurrent.ConcurrentHashMap

import org.gradle.api.services.BuildService
import org.gradle.api.services.BuildServiceParameters

import groovy.transform.CompileStatic

/**
 * Holds, for the duration of a build, the test classes OpenClover selected for each optimized test task.
 */
@CompileStatic
abstract class TestOptimizationService implements BuildService<BuildServiceParameters.None> {
    static final String NAME = 'cloverTestOptimization'

    private final Map<String, Set<String>> includesByTask = new ConcurrentHashMap<>()

    void clear(String taskPath) {
        includesByTask.remove(taskPath)
    }

    void setIncludes(String taskPath, Set<String> includes) {
        includesByTask.put(taskPath, Collections.unmodifiableSet(new LinkedHashSet<String>(includes)))
    }

    /**
     * @return the selected test classes, or null when the task's test set has not been optimized in this build
     */
    Set<String> getIncludes(String taskPath) {
        includesByTask.get(taskPath)
    }
}
