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

import com.oracle.bmc.http.client.HttpClientBuilder;
import com.oracle.bmc.http.client.HttpProvider;
import com.oracle.bmc.http.client.Serializer;
import io.micronaut.context.BeanContext;
import io.micronaut.context.annotation.BootstrapContextCompatible;
import io.micronaut.context.annotation.Context;
import io.micronaut.core.annotation.AnnotationClassValue;
import io.micronaut.core.annotation.AnnotationMetadata;
import io.micronaut.core.annotation.Internal;
import io.micronaut.core.annotation.Nullable;
import io.micronaut.core.annotation.Order;
import io.micronaut.core.order.Ordered;
import io.micronaut.core.value.PropertyResolver;
import io.micronaut.http.client.DefaultHttpClientConfiguration;
import io.micronaut.http.client.HttpClient;
import io.micronaut.http.client.HttpClientConfiguration;
import io.micronaut.http.client.HttpVersionSelection;
import io.micronaut.http.client.RawHttpClient;
import io.micronaut.http.client.RawHttpClientRegistry;
import io.micronaut.http.client.ServiceHttpClientConfiguration;
import io.micronaut.http.client.annotation.Client;
import io.micronaut.http.client.netty.DefaultNettyHttpClientRegistry;
import io.micronaut.inject.annotation.MutableAnnotationMetadata;
import io.micronaut.inject.qualifiers.Qualifiers;
import io.micronaut.json.JsonMapper;
import io.micronaut.oraclecloud.serde.OciSdkMicronautSerializer;
import io.micronaut.oraclecloud.serde.OciSerdeConfiguration;
import io.micronaut.oraclecloud.serde.OciSerializationConfiguration;
import io.micronaut.scheduling.TaskExecutors;
import io.micronaut.serde.ObjectMapper;
import jakarta.annotation.PreDestroy;
import jakarta.inject.Inject;
import jakarta.inject.Named;
import jakarta.inject.Singleton;

import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;

import static io.micronaut.oraclecloud.httpclient.netty.NettyHttpProvider.setManagedHttpProvider;

/**
 * {@link HttpProvider} implementation similar to {@link NettyHttpProvider}, but managed by an
 * {@link io.micronaut.context.ApplicationContext}.
 *
 * @since 3.0.0
 * @author Jonas Konrad
 */
@Singleton
@Context
@Internal
@BootstrapContextCompatible
@Order(Ordered.HIGHEST_PRECEDENCE)
public class ManagedNettyHttpProvider implements HttpProvider {
    static final String SERVICE_ID = "oci";

    final RawHttpClientRegistry mnHttpClientRegistry;
    final RawHttpClient mnHttpClient;
    final List<OciNettyClientFilter<?>> nettyClientFilters;

    /**
     * {@code null} in bootstrap context.
     */
    @Nullable
    final ExecutorService ioExecutor;
    final JsonMapper jsonMapper;
    final OciNettyConfiguration configuration;
    @Nullable
    private final BeanContext beanContext;

    public ManagedNettyHttpProvider(
        RawHttpClientRegistry mnHttpClientRegistry,
        @Nullable ExecutorService ioExecutor,
        ObjectMapper jsonMapper,
        OciSerdeConfiguration ociSerdeConfiguration,
        OciSerializationConfiguration ociSerializationConfiguration,
        @Nullable List<OciNettyClientFilter<?>> nettyClientFilters,
        @Nullable OciNettyConfiguration configuration
    ) {
        this(mnHttpClientRegistry, ioExecutor, jsonMapper, ociSerdeConfiguration, ociSerializationConfiguration, nettyClientFilters, configuration, null);
    }

    @Inject
    public ManagedNettyHttpProvider(
        RawHttpClientRegistry mnHttpClientRegistry,
        @Named(TaskExecutors.BLOCKING) @Nullable ExecutorService ioExecutor,
        ObjectMapper jsonMapper,
        OciSerdeConfiguration ociSerdeConfiguration,
        OciSerializationConfiguration ociSerializationConfiguration,
        @Nullable List<OciNettyClientFilter<?>> nettyClientFilters,
        @Nullable OciNettyConfiguration configuration,
        @Nullable BeanContext beanContext
    ) {
        this.beanContext = beanContext;
        this.mnHttpClientRegistry = mnHttpClientRegistry;
        this.configuration = configuration == null ? new OciNettyConfiguration(false, false) : configuration;
        this.mnHttpClient = null;
        this.ioExecutor = ioExecutor;
        this.jsonMapper = jsonMapper.cloneWithConfiguration(ociSerdeConfiguration, ociSerializationConfiguration, null);
        this.nettyClientFilters = nettyClientFilters == null ? Collections.emptyList() : nettyClientFilters;
        if (this.configuration.useManagedProviderGlobally()) {
            setManagedHttpProvider(this);
        }
    }

    // For OKE: this constructor is used only with the Kubernetes client in OKE and must not
    // call setManagedHttpProvider(this), since it should not be registered globally.
    @Internal
    public ManagedNettyHttpProvider(
        HttpClient mnHttpClient,
        ExecutorService ioExecutor,
        @Nullable List<OciNettyClientFilter<?>> nettyClientFilters
    ) {
        this.beanContext = null;
        this.mnHttpClientRegistry = null;
        this.mnHttpClient = (RawHttpClient) mnHttpClient;
        this.ioExecutor = ioExecutor;
        this.jsonMapper = OciSdkMicronautSerializer.getDefaultObjectMapper();
        this.nettyClientFilters = nettyClientFilters == null ? Collections.emptyList() : nettyClientFilters;
        this.configuration = new OciNettyConfiguration(false, false);
    }

    /**
     * Get the client for a service ID. OCI requests are signed for one host and path, so it does not follow
     * redirects unless its own configuration enables them.
     *
     * @param serviceId The service ID
     * @return The client
     */
    RawHttpClient getRawClient(String serviceId) {
        DefaultHttpClientConfiguration defaults = new DefaultHttpClientConfiguration();
        boolean useGlobalConfiguration = false;
        // An application's own client bean is used as it is
        if (beanContext != null && !beanContext.containsBean(HttpClient.class, Qualifiers.byName(serviceId))) {
            HttpClientConfiguration serviceConfiguration = beanContext
                .findBean(HttpClientConfiguration.class, Qualifiers.byName(serviceId)).orElse(null);
            useGlobalConfiguration = serviceConfiguration == null;
            // oci.client and oci.clients.* have their own default
            if (serviceConfiguration instanceof ServiceHttpClientConfiguration && !hasRedirectSetting(beanContext, serviceId)) {
                serviceConfiguration.setFollowRedirects(false);
            }
        }
        // Other registries, such as the one of the JDK client, only return raw clients from getRawClient
        if (beanContext == null || !(mnHttpClientRegistry instanceof DefaultNettyHttpClientRegistry nettyRegistry)) {
            return mnHttpClientRegistry.getRawClient(HttpVersionSelection.forClientConfiguration(defaults), serviceId, null);
        }

        // Same as an injection point with @Client(id = serviceId, ...)
        Map<CharSequence, Object> client = new HashMap<>();
        client.put(AnnotationMetadata.VALUE_MEMBER, serviceId);
        client.put("plaintextMode", defaults.getPlaintextMode().name());
        client.put("alpnModes", defaults.getAlpnModes().toArray(new String[0]));
        if (useGlobalConfiguration) {
            // With the global configuration, the client would be shared with other users of this ID
            client.put("configuration", new AnnotationClassValue<>(UnconfiguredServiceConfiguration.class));
        }
        MutableAnnotationMetadata metadata = new MutableAnnotationMetadata();
        metadata.addDeclaredAnnotation(Client.class.getName(), client);
        return nettyRegistry.getClient(metadata);
    }

    private static boolean hasRedirectSetting(BeanContext beanContext, String serviceId) {
        return beanContext instanceof PropertyResolver properties
            && properties.containsProperty(ServiceHttpClientConfiguration.PREFIX + "." + serviceId + ".follow-redirects");
    }

    @Override
    public HttpClientBuilder newBuilder() {
        return new NettyHttpClientBuilder(this);
    }

    @Override
    public Serializer getSerializer() {
        return new OciSdkMicronautSerializer(jsonMapper);
    }

    /**
     * Lifecycle hook invoked on context shutdown to deregister this instance as the
     * globally managed HTTP provider.
     */
    @PreDestroy
    public void close() {
        if (configuration.useManagedProviderGlobally()) {
            setManagedHttpProvider(null);
        }
    }
}
