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
package io.micronaut.oraclecloud.httpclient.netty;

import io.micronaut.context.annotation.Bean;
import io.micronaut.context.annotation.BootstrapContextCompatible;
import io.micronaut.context.annotation.ConfigurationProperties;
import io.micronaut.core.annotation.Internal;
import io.micronaut.http.client.DefaultHttpClientConfiguration;
import io.micronaut.runtime.ApplicationConfiguration;
import jakarta.inject.Inject;

/**
 * Configuration of OCI clients whose service ID has no configuration of its own. It has the global
 * {@code micronaut.http.client} settings, except that redirects are never followed. It is only exposed as its own type,
 * so that it does not interfere with lookups of the global configuration.
 */
@Internal
@ConfigurationProperties("")
@Bean(typed = UnconfiguredServiceConfiguration.class)
@BootstrapContextCompatible
final class UnconfiguredServiceConfiguration extends DefaultHttpClientConfiguration {
    @Inject
    UnconfiguredServiceConfiguration(
        DefaultConnectionPoolConfiguration connectionPoolConfiguration,
        DefaultWebSocketCompressionConfiguration webSocketCompressionConfiguration,
        DefaultHttp2ClientConfiguration http2Configuration,
        ApplicationConfiguration applicationConfiguration
    ) {
        super(connectionPoolConfiguration, webSocketCompressionConfiguration, http2Configuration, applicationConfiguration);
    }

    @Override
    public boolean isFollowRedirects() {
        return false;
    }
}
