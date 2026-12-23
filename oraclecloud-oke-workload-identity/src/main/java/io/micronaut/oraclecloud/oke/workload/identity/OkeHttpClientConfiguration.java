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
package io.micronaut.oraclecloud.oke.workload.identity;

import io.micronaut.context.annotation.BootstrapContextCompatible;
import io.micronaut.context.annotation.ConfigurationProperties;
import io.micronaut.http.client.DefaultHttpClientConfiguration;

/**
 * The HTTP client configuration for OKE Workload Identity client.
 */
@ConfigurationProperties(OkeHttpClientConfiguration.PREFIX)
@BootstrapContextCompatible
public class OkeHttpClientConfiguration extends DefaultHttpClientConfiguration {
    public static final String PREFIX = "micronaut.http.oci-oke.client";

    /**
     * Creates a configuration that does not follow redirects by default, like the other OCI clients.
     */
    public OkeHttpClientConfiguration() {
        setFollowRedirects(false);
    }

}
