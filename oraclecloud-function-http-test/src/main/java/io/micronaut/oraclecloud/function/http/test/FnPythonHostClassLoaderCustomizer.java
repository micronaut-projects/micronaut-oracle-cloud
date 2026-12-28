/*
 * Copyright 2017-2025 original authors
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

import io.micronaut.context.python.GraalPyContextCustomizer;
import io.micronaut.core.annotation.Internal;
import org.graalvm.polyglot.Context;

/**
 * Makes the Python code of a function under test see the classes of the function.
 *
 * <p>The Fn testing library runs a function in a class loader of its own, which overrides only
 * {@link ClassLoader#loadClass(String)}. GraalVM looks up host classes through
 * {@link ClassLoader#loadClass(String, boolean)}, which that class loader inherits: it finds the classes the
 * function loaded before, and takes any other one from the class loader of the test. A Java method of such a class
 * then rejects the values of the function's Python context, which are of another {@code Value} class.</p>
 *
 * @since 6.3.0
 */
@Internal
public final class FnPythonHostClassLoaderCustomizer implements GraalPyContextCustomizer {

    // compared by name, as the function under test sees its own copy of the class
    private static final String FN_TESTING_CLASS_LOADER = "com.fnproject.fn.testing.FnTestingClassLoader";

    @Override
    public void customize(Context.Builder builder) {
        ClassLoader classLoader = FnPythonHostClassLoaderCustomizer.class.getClassLoader();
        if (classLoader != null && FN_TESTING_CLASS_LOADER.equals(classLoader.getClass().getName())) {
            builder.hostClassLoader(new FunctionClassLoader(classLoader));
        }
    }

    /**
     * Looks up every class through the method the class loader of the function overrides.
     */
    private static final class FunctionClassLoader extends ClassLoader {

        private final ClassLoader function;

        FunctionClassLoader(ClassLoader function) {
            super(function);
            this.function = function;
        }

        @Override
        protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
            return function.loadClass(name);
        }
    }
}
