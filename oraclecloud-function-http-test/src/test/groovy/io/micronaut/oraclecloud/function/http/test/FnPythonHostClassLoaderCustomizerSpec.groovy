package io.micronaut.oraclecloud.function.http.test

import com.fnproject.fn.testing.FnTestingClassLoader
import org.graalvm.polyglot.Context
import org.graalvm.polyglot.HostAccess
import spock.lang.Specification

class FnPythonHostClassLoaderCustomizerSpec extends Specification {

    // GraalVM itself is shared, so that the function and the test use the same Context.Builder
    private final ClassLoader function = new FnTestingClassLoader(getClass().classLoader, ['java.', 'org.graalvm.'])

    void "Python code of a function sees the classes of the function"() {
        given:
        Context.Builder builder = newBuilder()

        when:
        customize(function, builder)

        then:
        hostClass(builder).classLoader.is(function)
    }

    void "without the customizer it sees the classes of the test"() {
        expect:
        hostClass(newBuilder()).is(HostType)
    }

    void "it leaves the class loader alone outside the Fn testing library"() {
        given:
        Context.Builder builder = newBuilder()

        when:
        customize(getClass().classLoader, builder)

        then:
        hostClass(builder).is(HostType)
    }

    private static Context.Builder newBuilder() {
        Context.newBuilder('python')
            .allowHostAccess(HostAccess.ALL)
            .allowHostClassLookup(name -> true)
            .option('engine.WarnInterpreterOnly', 'false')
    }

    private static void customize(ClassLoader classLoader, Context.Builder builder) {
        classLoader.loadClass(FnPythonHostClassLoaderCustomizer.name).getDeclaredConstructor().newInstance().customize(builder)
    }

    private static Class<?> hostClass(Context.Builder builder) {
        try (Context context = builder.build()) {
            return context.eval('python', "import java; java.type('$HostType.name')").asHostObject() as Class<?>
        }
    }

    static class HostType {
    }
}
