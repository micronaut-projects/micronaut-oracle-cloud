/*
 * Copyright 2017-2026 original authors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.micronaut.oraclecloud.function.http.test;

import com.fnproject.fn.testing.FnTestingClassLoader;
import com.fnproject.fn.testing.FnTestingRuleFeature;

import java.io.PrintStream;
import java.util.List;

/**
 * Loads the classes that the Python runtime of Micronaut Core looks up by name in the classloader of the function.
 * <p>
 * {@link FnTestingClassLoader} only overrides {@code loadClass(String)}. The host class lookup of GraalPy goes
 * through a child classloader, which calls {@code loadClass(String, boolean)}: that finds a class the function has
 * already loaded, and otherwise takes the class of the test classloader. The polyglot types of its methods are then
 * not those of the function, and calling them from Python fails with
 * {@code TypeError: invalid instantiation of foreign object}.
 */
final class PythonRuntimeClassesFeature implements FnTestingRuleFeature {

    private static final List<String> CLASS_NAMES = List.of(
        "io.micronaut.context.python.PythonHostMembers",
        "io.micronaut.context.python.PythonAsyncioRuntime",
        "io.micronaut.context.python.PythonAsyncioStreams",
        "io.micronaut.context.python.PythonJavaBases",
        "io.micronaut.context.python.PythonExceptions"
    );

    @Override
    public void prepareTest(ClassLoader functionClassLoader, PrintStream stderr, String cls, String method) {
        // nothing to prepare
    }

    @Override
    public void prepareFunctionClassLoader(FnTestingClassLoader functionClassLoader) {
        for (String className : CLASS_NAMES) {
            try {
                functionClassLoader.loadClass(className);
            } catch (ClassNotFoundException _) {
                // not a Python function, or a version of Micronaut Core without this class
            }
        }
    }

    @Override
    public void afterTestComplete() {
        // nothing to clean up
    }
}
