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

import com.oracle.bmc.http.client.HttpClientBuilder;
import com.oracle.bmc.http.client.HttpProvider;
import com.oracle.bmc.http.client.Serializer;
import io.micronaut.core.annotation.Internal;
import io.micronaut.oraclecloud.serde.OciSdkMicronautSerializer;
import org.jspecify.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Netty-based implementation of {@link HttpProvider}. This is only used for SPI
 * ({@link HttpProvider#getDefault()}), there is also {@link ManagedNettyHttpProvider}.
 */
public final class NettyHttpProvider implements HttpProvider {

    private static final AtomicReference<ManagedNettyHttpProvider> MANAGED_NETTY_HTTP_PROVIDER_ATOMIC_REFERENCE = new AtomicReference<>();
    private static final ThreadLocal<ClientScope> CLIENT_SCOPE = new ThreadLocal<>();

    /**
     * Construct a netty-based {@link HttpProvider}.
     */
    public NettyHttpProvider() {
    }

    @Override
    public HttpClientBuilder newBuilder() {
        return new NettyHttpClientBuilder(MANAGED_NETTY_HTTP_PROVIDER_ATOMIC_REFERENCE.get(),
            NettyHttpProvider::registerClient);
    }

    private static void registerClient(NettyHttpClient client) {
        ClientScope scope = CLIENT_SCOPE.get();
        if (scope != null) {
            scope.clients.push(client);
        }
    }

    @Override
    public Serializer getSerializer() {
        ManagedNettyHttpProvider p = MANAGED_NETTY_HTTP_PROVIDER_ATOMIC_REFERENCE.get();
        if (p != null) {
            return p.getSerializer();
        }
        return OciSdkMicronautSerializer.getDefaultSerializer();
    }

    @Internal
    static void setManagedHttpProvider(@Nullable ManagedNettyHttpProvider managedHttpProvider) {
        NettyHttpProvider.MANAGED_NETTY_HTTP_PROVIDER_ATOMIC_REFERENCE.set(managedHttpProvider);
    }

    /**
     * Owns clients created through the SDK's default Netty provider during a synchronous operation.
     * This includes SDK-internal clients, such as the instance principal federation transport,
     * whose owning SDK object may have no close method. Use one try-with-resources block on the
     * thread that creates and uses the clients.
     *
     * @return The scope to close after the operation and its other resources have finished
     */
    @Internal
    public static ClientScope openClientScope() {
        ClientScope scope = new ClientScope(CLIENT_SCOPE.get());
        CLIENT_SCOPE.set(scope);
        return scope;
    }

    /** Owns the SDK transports created within one scope. Close nested scopes in reverse order. */
    @Internal
    public static final class ClientScope implements AutoCloseable {
        @Nullable
        private final ClientScope parent;
        private final Deque<NettyHttpClient> clients = new ArrayDeque<>();
        private boolean closed;

        private ClientScope(@Nullable ClientScope parent) {
            this.parent = parent;
            this.closed = false;
        }

        @Override
        public void close() {
            if (closed) {
                return;
            }
            if (CLIENT_SCOPE.get() != this) {
                throw new IllegalStateException("Close Netty client scopes in reverse order on the thread that opened them");
            }
            closed = true;
            if (parent == null) {
                CLIENT_SCOPE.remove();
            } else {
                CLIENT_SCOPE.set(parent);
            }
            RuntimeException failure = null;
            while (!clients.isEmpty()) {
                try {
                    clients.pop().close();
                } catch (RuntimeException e) {
                    if (failure == null) {
                        failure = e;
                    } else {
                        failure.addSuppressed(e);
                    }
                }
            }
            if (failure != null) {
                throw failure;
            }
        }
    }
}
