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
    "io.micronaut.http.server.tck.tests.UnconsumedStreamingBodyTest",
    // Added to the TCK in Micronaut Core 5.3 for features the Fn function does not support yet,
    // so remove them from here once it does
    "io.micronaut.http.server.tck.tests.LoopbackHostCheckTest",
    "io.micronaut.http.server.tck.tests.NamedBodyAsyncTest",
    "io.micronaut.http.server.tck.tests.ReadableBodyTest",
    "io.micronaut.http.server.tck.tests.body.AsyncRequestBodyTest",
    "io.micronaut.http.server.tck.tests.exceptions.BodyWriterExceptionTest",
    "io.micronaut.http.server.tck.tests.filter.AsyncRequestBodyOfTest",
    "io.micronaut.http.server.tck.tests.filter.ControllerFilterInPlaceUriChangeTest",
    "io.micronaut.http.server.tck.tests.filter.ControllerFilterMutatedBodyTest",
    "io.micronaut.http.server.tck.tests.filter.ControllerFilterRequestChangesTest",
    "io.micronaut.http.server.tck.tests.filter.ControllerFilterWrapperTest",
    "io.micronaut.http.server.tck.tests.filter.FilterBodyAfterClearedBodyTest",
    "io.micronaut.http.server.tck.tests.filter.FilterBodyAfterRequestWrapperTest",
    "io.micronaut.http.server.tck.tests.filter.PreMatchingUriFilterTest",
    "io.micronaut.http.server.tck.tests.filter.RequestFilterCompletionStageTest",
    "io.micronaut.http.server.tck.tests.forms.FormArgumentsTest",
    "io.micronaut.http.server.tck.tests.forms.FormFilterTest",
    "io.micronaut.http.server.tck.tests.forms.UploadArrivalOrderTest",
    "io.micronaut.http.server.tck.tests.fuzz.HttpServerFuzzTest",
    "io.micronaut.http.server.tck.tests.raw.RawProxyTest",
    "io.micronaut.http.server.tck.tests.raw.TrailersRelayTest",
    "io.micronaut.http.server.tck.tests.raw.UpgradeRelayTest",
    "io.micronaut.http.server.tck.tests.routing.AsyncRequestBodyTest",
    "io.micronaut.http.server.tck.tests.routing.FilterInPlaceUriChangeTest",
    "io.micronaut.http.server.tck.tests.routing.FilterMutatedBodyTest",
    "io.micronaut.http.server.tck.tests.routing.FilterRequestChangesTest",
    "io.micronaut.http.server.tck.tests.routing.HandlerRouteAnyMethodMediaTypesTest",
    "io.micronaut.http.server.tck.tests.routing.HandlerRouteAnyMethodTest",
    "io.micronaut.http.server.tck.tests.routing.HandlerRouteBodyConditionsResolutionTest",
    "io.micronaut.http.server.tck.tests.routing.HandlerRouteBodyConditionsTest",
    "io.micronaut.http.server.tck.tests.routing.HandlerRouteBodyElementsTest",
    "io.micronaut.http.server.tck.tests.routing.HandlerRouteBodyStagesTest",
    "io.micronaut.http.server.tck.tests.routing.HandlerRouteFilterExecutorTest",
    "io.micronaut.http.server.tck.tests.routing.HandlerRouteGroupSettingsTest",
    "io.micronaut.http.server.tck.tests.routing.HandlerRouteLocatorMatchingTest",
    "io.micronaut.http.server.tck.tests.routing.HandlerRoutePathlessTest",
    "io.micronaut.http.server.tck.tests.routing.HandlerRoutePortPropertyTest",
    "io.micronaut.http.server.tck.tests.routing.HandlerRoutePortTest",
    "io.micronaut.http.server.tck.tests.routing.HandlerRouteResponseTypeTest",
    "io.micronaut.http.server.tck.tests.routing.HandlerRouteServerSentEventsGroupTest",
    "io.micronaut.http.server.tck.tests.routing.HandlerRouteServerSentEventsTest",
    "io.micronaut.http.server.tck.tests.routing.HandlerRouteTypedLocatorTest",
    "io.micronaut.http.server.tck.tests.routing.HandlerRoutesConcurrencyTest",
    "io.micronaut.http.server.tck.tests.routing.HandlerRoutesDocsParityTest",
    "io.micronaut.http.server.tck.tests.routing.HandlerRoutesTest",
    "io.micronaut.http.server.tck.tests.routing.PropagatedContextParityTest",
    "io.micronaut.http.server.tck.tests.routing.StaticResourcesRoutesTest",
    "io.micronaut.http.server.tck.tests.staticresources.PreCompressedStaticResourcesTest",
    "io.micronaut.http.server.tck.tests.staticresources.StaticResourceCacheTest",
    "io.micronaut.http.server.tck.tests.websocket.FunctionalWebSocketRouteTest",
    "io.micronaut.http.server.tck.tests.websocket.ServerWebSocketTest"
})
public class OracleCloudFunctionServerTestSuite {
}
