/*
 * Copyright 2017-2024 original authors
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

import io.micronaut.context.annotation.BootstrapContextCompatible;
import io.micronaut.context.event.BeanCreatedEvent;
import io.micronaut.context.event.BeanCreatedEventListener;
import io.micronaut.core.annotation.Internal;
import io.micronaut.core.value.PropertyResolver;
import io.micronaut.http.client.ServiceHttpClientConfiguration;
import jakarta.inject.Singleton;

/**
 * Disables redirects for clients configured through {@code micronaut.http.services.oci}, unless that configuration
 * sets {@code follow-redirects}. The {@code oci.client} configuration has its own default.
 */
@BootstrapContextCompatible
@Singleton
@Internal
final class OciServiceRedirectConfigurer implements BeanCreatedEventListener<ServiceHttpClientConfiguration> {
    private static final String FOLLOW_REDIRECTS =
        ServiceHttpClientConfiguration.PREFIX + "." + ManagedNettyHttpProvider.SERVICE_ID + ".follow-redirects";

    private final PropertyResolver propertyResolver;

    OciServiceRedirectConfigurer(PropertyResolver propertyResolver) {
        this.propertyResolver = propertyResolver;
    }

    @Override
    public ServiceHttpClientConfiguration onCreated(BeanCreatedEvent<ServiceHttpClientConfiguration> event) {
        ServiceHttpClientConfiguration configuration = event.getBean();
        if (ManagedNettyHttpProvider.SERVICE_ID.equals(configuration.getServiceId()) && !propertyResolver.containsProperty(FOLLOW_REDIRECTS)) {
            configuration.setFollowRedirects(false);
        }
        return configuration;
    }
}
