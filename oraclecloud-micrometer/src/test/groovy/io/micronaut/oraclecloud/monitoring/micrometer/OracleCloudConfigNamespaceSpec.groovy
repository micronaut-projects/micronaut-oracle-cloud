package io.micronaut.oraclecloud.monitoring.micrometer

import io.micrometer.core.instrument.config.validate.ValidationException
import spock.lang.Specification

class OracleCloudConfigNamespaceSpec extends Specification {

    void "the namespace #namespace is accepted"() {
        when:
        configWith(namespace).requireValid()

        then:
        noExceptionThrown()

        where:
        namespace << ["orders", "orders_2", "ab", "ocidemo", "my_oci_orders"]
    }

    void "the namespace #namespace is rejected because #reason"() {
        when:
        configWith(namespace).requireValid()

        then:
        ValidationException e = thrown()
        e.validation.failures()*.property == ["oraclecloud.namespace"]
        e.message.contains(message)

        where:
        namespace    | reason                         | message
        "oci_orders" | "its prefix is reserved"       | "reserved for Oracle Cloud services"
        "oci_1"      | "its prefix is reserved"       | "reserved for Oracle Cloud services"
        "Orders"     | "it has an uppercase letter"   | "must match pattern"
        "my-orders"  | "it has a hyphen"              | "must match pattern"
        "2_orders"   | "it starts with a digit"       | "must match pattern"
        "orders_"    | "it ends with an underscore"   | "must match pattern"
        "a"          | "it has only one character"    | "must match pattern"
    }

    private static OracleCloudConfig configWith(String namespace) {
        Map<String, String> properties = ["oraclecloud.namespace": namespace]
        return { String key -> properties[key] } as OracleCloudConfig
    }
}
