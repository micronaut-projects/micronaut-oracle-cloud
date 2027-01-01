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
import com.fnproject.fn.testing.FnTestingRule;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;

class PythonRuntimeClassesFeatureTest {

    @Test
    void aChildClassLoaderFindsTheClassesOfTheFunction() {
        FnTestingRule fn = FnTestingRule.createDefault();
        fn.addFeature(new PythonRuntimeClassesFeature());

        assertEquals("[]", classesOfAnotherClassLoader(fn));
    }

    @Test
    void withoutTheFeatureItFindsTheClassesOfTheTest() {
        FnTestingRule fn = FnTestingRule.createDefault();

        assertEquals(HostClassLookupFunction.CLASS_NAMES.toString(), classesOfAnotherClassLoader(fn));
    }

    @Test
    void theClassesAreOptional() {
        // a class path without the Python runtime
        FnTestingClassLoader classLoader = new FnTestingClassLoader(ClassLoader.getPlatformClassLoader(), List.of("java."));

        assertDoesNotThrow(() -> new PythonRuntimeClassesFeature().prepareFunctionClassLoader(classLoader));
    }

    private static String classesOfAnotherClassLoader(FnTestingRule fn) {
        fn.givenEvent().enqueue();
        fn.thenRun(HostClassLookupFunction.class, "classesOfAnotherClassLoader");
        return fn.getOnlyResult().getBodyAsString();
    }

    /**
     * Looks up the classes as the host class lookup of GraalPy does, through a child of the function classloader.
     */
    public static class HostClassLookupFunction {

        // the classes that the Python runtime of Micronaut Core looks up by name
        static final List<String> CLASS_NAMES = List.of(
            "io.micronaut.context.python.PythonHostMembers",
            "io.micronaut.context.python.PythonAsyncioRuntime",
            "io.micronaut.context.python.PythonAsyncioStreams",
            "io.micronaut.context.python.PythonJavaBases",
            "io.micronaut.context.python.PythonExceptions"
        );

        public String classesOfAnotherClassLoader() throws ClassNotFoundException {
            ClassLoader functionClassLoader = getClass().getClassLoader();
            ClassLoader hostClassLoader = new ClassLoader(functionClassLoader) {
            };
            List<String> names = new ArrayList<>();
            for (String name : CLASS_NAMES) {
                if (hostClassLoader.loadClass(name).getClassLoader() != functionClassLoader) {
                    names.add(name);
                }
            }
            return names.toString();
        }
    }
}
