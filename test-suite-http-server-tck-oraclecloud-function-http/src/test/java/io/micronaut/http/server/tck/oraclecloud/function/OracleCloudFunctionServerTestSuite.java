/*
 * Copyright 2017-2023 original authors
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
package io.micronaut.http.server.tck.oraclecloud.function;

import org.junit.platform.suite.api.ExcludeClassNamePatterns;
import org.junit.platform.suite.api.ExcludeTags;
import org.junit.platform.suite.api.SelectPackages;
import org.junit.platform.suite.api.Suite;
import org.junit.platform.suite.api.SuiteDisplayName;

@Suite
@SelectPackages({
    "io.micronaut.http.server.tck.tests"
})
@SuiteDisplayName("HTTP Server TCK for Oracle Cloud Function")
// The Fn function does not enforce micronaut.server.max-request-size and assumes a request without a content length has a body
@ExcludeTags({"max-request-size", "body-without-content-length"})
@ExcludeClassNamePatterns({
    "io.micronaut.http.server.tck.tests.MiscTest",
    "io.micronaut.http.server.tck.tests.BodyTest",
    "io.micronaut.http.server.tck.tests.ErrorHandlerFluxTest", // ErrorHandlerFluxTest. testErrorHandlerWithFluxChunkedSignaledDelayedError()
    "io.micronaut.http.server.tck.tests.forms.FormsJacksonAnnotationsTest", // FormsJacksonAnnotationsTest. httpClientFormSubmissionsDoesNotSupportJacksonAnnotations()
    "io.micronaut.http.server.tck.tests.jsonview.JsonViewsTest",
    // 9 (5%) tests of 188 fail
    "io.micronaut.http.server.tck.tests.hateoas.JsonErrorTest", // Client cannot parse the JsonError type - getBody(VndError.class) returns empty optional
    "io.micronaut.http.server.tck.tests.hateoas.VndErrorTest", // Client cannot parse the VndError type - getBody(VndError.class) returns empty optional
    "io.micronaut.http.server.tck.tests.hateoas.JsonErrorSerdeTest", // Client cannot parse the JsonError type - getBody(VndError.class) returns empty optional
    "io.micronaut.http.server.tck.tests.FilterProxyTest", // See https://github.com/micronaut-projects/micronaut-core/issues/9725
    "io.micronaut.http.server.tck.tests.filter.RequestFilterTest", // See https://github.com/micronaut-projects/micronaut-oracle-cloud/issues/926
    "io.micronaut.http.server.tck.tests.constraintshandler.ControllerConstraintHandlerTest", // See https://github.com/micronaut-projects/micronaut-oracle-cloud/issues/925
    "io.micronaut.http.server.tck.tests.forms.UploadTest",
    "io.micronaut.http.server.tck.tests.cors.CorsSimpleRequestTest",
    "io.micronaut.http.server.tck.tests.forms.FormBindingDeadlockTest",
    "io.micronaut.http.server.tck.tests.filter.FilterMutatedRequestTest", // the mutable request view a filter continues with loses the connection and the body
    // Fn buffers the whole request body before invoking the function, so it cannot reject a request
    // before the client has sent the rest of the body, which this test only sends after the rejection
    "io.micronaut.http.server.tck.tests.UnconsumedStreamingBodyTest"
})
public class OracleCloudFunctionServerTestSuite {
}
