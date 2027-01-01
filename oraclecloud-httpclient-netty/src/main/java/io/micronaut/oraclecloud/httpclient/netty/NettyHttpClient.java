/*
 * Copyright 2017-2022 original authors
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

import tools.jackson.core.JacksonException;
import com.oracle.bmc.ClientConfiguration;
import com.oracle.bmc.http.client.ClientProperty;
import com.oracle.bmc.http.client.HttpClient;
import com.oracle.bmc.http.client.HttpRequest;
import com.oracle.bmc.http.client.HttpResponse;
import com.oracle.bmc.http.client.Method;
import com.oracle.bmc.http.client.RequestInterceptor;
import com.oracle.bmc.http.client.StandardClientProperties;
import io.micronaut.context.exceptions.ConfigurationException;
import io.micronaut.core.annotation.Internal;
import io.micronaut.core.order.OrderUtil;
import io.micronaut.http.client.DefaultHttpClientConfiguration;
import io.micronaut.http.client.HttpVersionSelection;
import io.micronaut.http.client.RawHttpClient;
import io.micronaut.http.client.exceptions.HttpClientException;
import io.micronaut.http.client.exceptions.ResponseClosedException;
import io.micronaut.http.client.netty.ConnectionManager;
import io.micronaut.http.client.netty.DefaultHttpClient;
import io.micronaut.json.JsonMapper;
import io.micronaut.oraclecloud.serde.OciSdkMicronautSerializer;
import io.netty.buffer.ByteBufAllocator;
import io.netty.channel.ChannelException;
import io.netty.handler.codec.PrematureChannelClosureException;
import io.netty.handler.ssl.SslHandshakeTimeoutException;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.net.ssl.SSLException;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.ProxySelector;
import java.net.SocketAddress;
import java.net.SocketException;
import java.net.URI;
import java.net.UnknownHostException;
import java.nio.channels.ClosedChannelException;
import java.time.Duration;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static io.micronaut.oraclecloud.httpclient.netty.NettyClientProperties.OCI_NETTY_CLIENT_FILTERS_KEY;

@Internal
final class NettyHttpClient implements HttpClient {
    /**
     * Limits the virtual threads for error responses that {@link #blockingIoExecutor} rejects, because each of them
     * holds a response.
     */
    static final Semaphore FALLBACK_PERMITS = new Semaphore(256);

    /**
     * Default settings of {@link ClientConfiguration}. They are set by BaseClient,
     * so we ignore them if they are the default value.
     */
    private static final Map<ClientProperty<?>, Object> EXPECTED_PROPERTIES;

    private static final boolean LEGACY_NETTY_CLIENT = Boolean.getBoolean("io.micronaut.oraclecloud.httpclient.netty.legacy-netty-client");

    private static final String PROXY_PROPERTY = "io.micronaut.oci.proxy";
    private static final String PROXY_HOST_PROPERTY = PROXY_PROPERTY + ".host";
    private static final String PROXY_PORT_PROPERTY = PROXY_PROPERTY + ".port";
    private static final String PROXY_USERNAME_PROPERTY = PROXY_PROPERTY + ".username";
    private static final String PROXY_PASSWORD_PROPERTY = PROXY_PROPERTY + ".password";
    private static final String PROXY_TYPE_PROPERTY = PROXY_PROPERTY + ".type";
    private static final String PROXY_NON_PROXY_HOSTS_PROPERTY = PROXY_PROPERTY + ".nonProxyHosts";

    private static final Logger LOG = LoggerFactory.getLogger(NettyHttpClient.class);

    /**
     * Part of the message of the {@link HttpClientException} that Micronaut wraps connect and TLS handshake failures in.
     */
    private static final String CONNECT_ERROR = "Connect Error: ";

    /**
     * Message of the exception from {@link io.netty.handler.ssl.SslHandler} when it can't write handshake data.
     */
    private static final String TLS_WRITE_FAILURE = "failure when writing TLS control frames";

    final boolean legacyNettyClient;
    final boolean hasContext;
    final boolean ownsThreadPool;
    final String baseUri;
    volatile ThreadLocal<URI> localBaseUri = null;
    final List<RequestInterceptor> requestInterceptors;
    final List<OciNettyClientFilter<?>> nettyClientFilter;
    final ExecutorService blockingIoExecutor;
    final boolean buffered;
    final ConnectionManager connectionManager;
    final RawHttpClient upstreamHttpClient;
    final JsonMapper jsonMapper;
    private final AtomicBoolean closed = new AtomicBoolean();

    static {
        ClientConfiguration cfg = ClientConfiguration.builder().build();
        EXPECTED_PROPERTIES = Map.of(
            StandardClientProperties.CONNECT_TIMEOUT, Duration.ofMillis(cfg.getConnectionTimeoutMillis()),
            StandardClientProperties.READ_TIMEOUT, Duration.ofMillis(cfg.getReadTimeoutMillis()),
            StandardClientProperties.ASYNC_POOL_SIZE, cfg.getMaxAsyncThreads()
        );
    }

    NettyHttpClient(NettyHttpClientBuilder builder) {
        baseUri = Objects.requireNonNull(builder.baseUri, "baseUri");
        this.legacyNettyClient = LEGACY_NETTY_CLIENT || (builder.managedProvider != null && builder.managedProvider.configuration.legacyNettyClient());
        RawHttpClient mnClient;
        if (builder.managedProvider == null) {
            hasContext = false;
            ownsThreadPool = true;
            DefaultHttpClientConfiguration cfg = new DefaultHttpClientConfiguration();
            // Configure proxy via system properties for OCI use-cases
            applyProxyFromSystemProperties(cfg, LOG);

            if (builder.properties.containsKey(StandardClientProperties.CONNECT_TIMEOUT)) {
                cfg.setConnectTimeout((Duration) builder.properties.get(StandardClientProperties.CONNECT_TIMEOUT));
            }
            if (builder.properties.containsKey(StandardClientProperties.READ_TIMEOUT)) {
                cfg.setReadTimeout((Duration) builder.properties.get(StandardClientProperties.READ_TIMEOUT));
            }
            mnClient = RawHttpClient.create(null, cfg);
            blockingIoExecutor = Executors.newCachedThreadPool();
            jsonMapper = OciSdkMicronautSerializer.getDefaultObjectMapper();
        } else {
            hasContext = true;
            for (Map.Entry<ClientProperty<?>, Object> entry : builder.properties.entrySet()) {
                if (!entry.getValue().equals(EXPECTED_PROPERTIES.get(entry.getKey())) && !entry.getKey().equals(OCI_NETTY_CLIENT_FILTERS_KEY)) {
                    LOG.debug("Ignoring invalid property {}:{} in the managed netty HTTP client. Please configure this setting through the micronaut HTTP client configuration instead. The service ID for the netty client is {}", entry.getKey(), entry.getValue(), ManagedNettyHttpProvider.SERVICE_ID);
                }
            }
            if (builder.managedProvider.mnHttpClient != null) {
                mnClient = builder.managedProvider.mnHttpClient;
            } else {
                mnClient = builder.managedProvider.mnHttpClientRegistry.getRawClient(
                    HttpVersionSelection.forClientConfiguration(new DefaultHttpClientConfiguration()),
                    builder.serviceId,
                    null
                );
            }
            if (builder.managedProvider.ioExecutor == null) {
                ownsThreadPool = true;
                blockingIoExecutor = Executors.newCachedThreadPool();
            } else {
                ownsThreadPool = false;
                blockingIoExecutor = builder.managedProvider.ioExecutor;
            }
            jsonMapper = builder.managedProvider.jsonMapper;
        }
        upstreamHttpClient = mnClient;
        connectionManager = legacyNettyClient ? ((DefaultHttpClient) mnClient).connectionManager() : null;
        requestInterceptors = builder.requestInterceptors.stream()
            .sorted(Comparator.comparingInt(p -> p.priority))
            .map(p -> p.value)
            .collect(Collectors.toList());

        if (builder.properties.containsKey(OCI_NETTY_CLIENT_FILTERS_KEY)) {
            nettyClientFilter = ((List<OciNettyClientFilter<?>>) builder.properties.get(OCI_NETTY_CLIENT_FILTERS_KEY)).stream().sorted(OrderUtil.COMPARATOR).toList();
        } else {
            nettyClientFilter = Collections.emptyList();
        }

        this.buffered = builder.buffered;
    }

    ByteBufAllocator alloc() {
        return connectionManager == null ? ByteBufAllocator.DEFAULT : connectionManager.alloc();
    }

    /**
     * Move the completion of a request off the event loop where the OCI SDK can block in its callbacks.
     *
     * @param stage        The response stage
     * @param syncExecutor The executor of the sync caller, or {@code null} for an async request
     * @return The stage to return to the SDK
     */
    CompletionStage<HttpResponse> offload(CompletionStage<HttpResponse> stage, @Nullable Executor syncExecutor) {
        if (syncExecutor == null) {
            CompletableFuture<HttpResponse> result = new CompletableFuture<>();
            stage.whenComplete((response, failure) -> {
                if (failure != null) {
                    result.completeExceptionally(failure);
                    return;
                }
                try {
                    int status = response.status();
                    // same definition of success as in the SDK
                    if ((status >= 200 && status < 300) || status == 304) {
                        complete(result, response);
                    } else {
                        // Load the body first, so that the SDK can handle the error in a single executor task. It does
                        // not have to wait for the body on the event loop.
                        ((BufferableHttpResponse) response).bufferBody()
                            .whenComplete((body, bodyFailure) -> completeOnExecutor(result, response));
                    }
                } catch (Throwable t) {
                    fail(result, response, t);
                }
            });
            return result;
        }
        // Failed stages must also use the sync caller: OCI retry callbacks can sleep.
        return stage.exceptionallyComposeAsync(CompletableFuture::failedFuture, syncExecutor);
    }

    /**
     * Complete an async call with an error response. The SDK handles the error in the callbacks of the future, and
     * refreshes the auth token with a blocking call after a 401, so they must not run on the event loop.
     *
     * @param result   The future to complete
     * @param response The error response, with a buffered body
     */
    private void completeOnExecutor(CompletableFuture<HttpResponse> result, HttpResponse response) {
        // Complete the future in the task, so that the callbacks cannot run on the current thread.
        Runnable task = () -> complete(result, response);
        try {
            try {
                blockingIoExecutor.execute(task);
            } catch (RejectedExecutionException e) {
                // the client was closed, or the executor is bounded and busy
                executeFallback(task);
            }
        } catch (Throwable t) {
            // Overloaded. This is not a 401 for the SDK, so it does not refresh the token.
            fail(result, response, t);
        }
    }

    private static void complete(CompletableFuture<HttpResponse> result, HttpResponse response) {
        if (!result.complete(response)) {
            // the call was cancelled, nobody else closes the response
            response.close();
        }
    }

    private static void fail(CompletableFuture<HttpResponse> result, HttpResponse response, Throwable failure) {
        result.completeExceptionally(failure);
        response.close();
    }

    static void executeFallback(Runnable task) {
        if (!FALLBACK_PERMITS.tryAcquire()) {
            throw new RejectedExecutionException("Too many error responses are being handled");
        }
        boolean started = false;
        try {
            Thread.ofVirtual().name("oci-client-callback").start(() -> {
                try {
                    task.run();
                } finally {
                    FALLBACK_PERMITS.release();
                }
            });
            started = true;
        } finally {
            if (!started) {
                FALLBACK_PERMITS.release();
            }
        }
    }

    String baseUri() {
        ThreadLocal<URI> localBaseUri = this.localBaseUri;
        if (localBaseUri != null) {
            URI loc = localBaseUri.get();
            if (loc != null) {
                return loc.toString();
            }
        }
        return baseUri;
    }

    @SuppressWarnings("deprecation")
    @Override
    public HttpRequest createRequest(Method method) {
        return legacyNettyClient ? new NettyHttpRequest(this, method) : new MicronautHttpRequest(this, method);
    }

    @Override
    public boolean isProcessingException(Exception e) {
        // these exceptions will allow the client to retry the request
        // Connect and TLS handshake failures are wrapped in a HttpClientException. The SDK retry code checks the causes
        // itself, but its circuit breaker only checks the outer exception.
        return isTransient(e) || (e instanceof HttpClientException && (isTransient(e.getCause()) || isConnectFailure(e)));
    }

    private static boolean isTransient(@Nullable Throwable e) {
        return e instanceof JacksonException ||
            e instanceof PrematureChannelClosureException ||
            e instanceof ChannelException ||
            // not SSLException in general, because e.g. an untrusted certificate is a permanent failure
            e instanceof SslHandshakeTimeoutException ||
            e instanceof io.micronaut.http.client.exceptions.ReadTimeoutException ||
            e instanceof ResponseClosedException ||
            e instanceof SocketException;
    }

    /**
     * Failures that are only transient if they come from connecting, when the request has not been sent yet. For
     * example, reading the request body from a closed file or reading the response can also fail with a
     * {@link ClosedChannelException}.
     */
    private static boolean isConnectFailure(Exception clientException) {
        // Micronaut Core before 5.3 has no specific type for connect errors. Since 5.3.0, UnprocessedRequestException with
        // the reason CONNECT can replace this check. The message can have the service ID as a prefix
        String message = clientException.getMessage();
        if (message == null || !message.contains(CONNECT_ERROR)) {
            return false;
        }
        Throwable e = clientException.getCause();
        return e instanceof UnknownHostException ||
            // closed during the TLS handshake
            e instanceof ClosedChannelException ||
            // reset while netty writes handshake data. Netty has no specific type for this, and other SSLExceptions with an
            // IOException as the cause can be permanent, e.g. a malformed OCSP response
            (e instanceof SSLException && TLS_WRITE_FAILURE.equals(e.getMessage()) && e.getCause() instanceof IOException);
    }

    @Override
    public void close() {
        if (closed.compareAndSet(false, true)) {
            try {
                if (!hasContext) {
                    upstreamHttpClient.close();
                }
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            } finally {
                if (ownsThreadPool) {
                    blockingIoExecutor.shutdown();
                }
            }
        }
    }

    @Override
    public void updateEndpoint(String baseTarget) {
        ThreadLocal<URI> localBaseUri = this.localBaseUri;
        if (localBaseUri == null) {
            synchronized (this) {
                localBaseUri = this.localBaseUri;
                if (localBaseUri == null) {
                    localBaseUri = new ThreadLocal<>();
                    this.localBaseUri = localBaseUri;
                }
            }
        }
        localBaseUri.set(URI.create(baseTarget));
    }

    /**
     * Apply proxy configuration from OCI-specific system properties to the given Micronaut HTTP client configuration.
     * Recognized properties:
     * - io.micronaut.oci.proxy (URI, e.g. http://user:pass@host:port or socks5://host:1080)
     * - io.micronaut.oci.proxy.host
     * - io.micronaut.oci.proxy.port
     * - io.micronaut.oci.proxy.username
     * - io.micronaut.oci.proxy.password
     * - io.micronaut.oci.proxy.type (http|socks|socks5)
     * - io.micronaut.oci.proxy.nonProxyHosts (comma-separated, supports * wildcard)
     * TLS connections to the proxy are not supported, so https is refused.
     */
    @SuppressWarnings("java:S3776")
    static void applyProxyFromSystemProperties(DefaultHttpClientConfiguration cfg, Logger log) {
        refuseHttpsProxy();
        try {
            final String proxyProp = System.getProperty(PROXY_PROPERTY);
            final String hostProp = System.getProperty(PROXY_HOST_PROPERTY);
            final String portProp = System.getProperty(PROXY_PORT_PROPERTY);
            final String userProp = System.getProperty(PROXY_USERNAME_PROPERTY);
            final String passProp = System.getProperty(PROXY_PASSWORD_PROPERTY);
            final String typeProp = System.getProperty(PROXY_TYPE_PROPERTY);
            final String nonProxyProp = System.getProperty(PROXY_NON_PROXY_HOSTS_PROPERTY);

            Proxy.Type proxyType = Proxy.Type.HTTP;
            if (typeProp != null) {
                if ("socks".equalsIgnoreCase(typeProp) || "socks5".equalsIgnoreCase(typeProp)) {
                    proxyType = Proxy.Type.SOCKS;
                } else {
                    proxyType = Proxy.Type.HTTP;
                }
            }

            String host = null;
            int port = -1;
            String user = null;
            String pass = null;

            if (proxyProp != null && !proxyProp.isBlank()) {
                URI pUri = URI.create(proxyProp.trim());
                if (pUri.getScheme() != null) {
                    if (pUri.getScheme().toLowerCase(Locale.ROOT).startsWith("socks")) {
                        proxyType = Proxy.Type.SOCKS;
                    } else {
                        proxyType = Proxy.Type.HTTP;
                    }
                }
                host = pUri.getHost();
                port = pUri.getPort();
                String ui = pUri.getUserInfo();
                if (ui != null) {
                    int idx = ui.indexOf(':');
                    if (idx >= 0) {
                        user = ui.substring(0, idx);
                        pass = ui.substring(idx + 1);
                    } else {
                        user = ui;
                    }
                }
                if (port < 0) {
                    port = proxyType == Proxy.Type.SOCKS ? 1080 : 80;
                }
            } else if (hostProp != null && !hostProp.isBlank()) {
                host = hostProp.trim();
                if (portProp != null) {
                    try {
                        port = Integer.parseInt(portProp.trim());
                    } catch (NumberFormatException ignored) {
                        port = -1;
                    }
                }
                if (port < 0) {
                    port = proxyType == Proxy.Type.SOCKS ? 1080 : 80;
                }
                user = userProp;
                pass = passProp;
            }

            if (host != null && !host.isBlank()) {
                InetSocketAddress address = new InetSocketAddress(host, port);
                cfg.setProxyType(proxyType);
                cfg.setProxyAddress(address);
                if (user != null && !user.isBlank()) {
                    cfg.setProxyUsername(user);
                }
                if (pass != null && !pass.isBlank()) {
                    cfg.setProxyPassword(pass);
                }
                if (nonProxyProp != null && !nonProxyProp.isBlank()) {
                    final var patterns = Arrays.stream(nonProxyProp.split(","))
                        .map(String::trim)
                        .filter(s -> !s.isEmpty())
                        .map(p -> p.replace(".", "\\.").replace("*", ".*"))
                        .map(Pattern::compile)
                        .toList();
                    final Proxy proxy = new Proxy(proxyType, address);
                    cfg.setProxySelector(new ProxySelector() {
                        @Override
                        public List<Proxy> select(URI uri) {
                            String h = uri.getHost();
                            if (h != null) {
                                for (Pattern pat : patterns) {
                                    if (pat.matcher(h).matches()) {
                                        return List.of(Proxy.NO_PROXY);
                                    }
                                }
                            }
                            return List.of(proxy);
                        }

                        @Override
                        public void connectFailed(URI uri, SocketAddress sa, IOException ioe) {
                            // no-op
                        }
                    });
                }
            }
        } catch (RuntimeException e) {
            if (log.isDebugEnabled()) {
                log.debug("Ignoring OCI proxy system properties due to error: {}", e.getMessage(), e);
            }
        }
    }

    /**
     * TLS connections to the proxy are not supported, so fail with a clear error. This looks at the raw property,
     * because invalid URIs are otherwise ignored. It has to be trimmed like it is for parsing.
     */
    private static void refuseHttpsProxy() {
        String uri = System.getProperty(PROXY_PROPERTY, "").trim().toLowerCase(Locale.ROOT);
        String type = System.getProperty(PROXY_TYPE_PROPERTY, "").toLowerCase(Locale.ROOT);
        // unknown types are used as http, so also catch values with stray whitespace
        if (uri.startsWith("https:") || type.contains("https")) {
            // Don't include the URI in the message, it can contain user info
            throw new ConfigurationException("TLS connections to the proxy are not supported. Use http or socks5 instead of https in the " + PROXY_PROPERTY + " and " + PROXY_TYPE_PROPERTY + " system properties.");
        }
    }
}
