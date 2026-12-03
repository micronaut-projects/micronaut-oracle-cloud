package io.micronaut.oraclecloud.httpclient.netty;

import com.oracle.bmc.http.client.HttpClient;
import com.oracle.bmc.http.client.Method;
import io.netty.resolver.AddressResolver;
import io.netty.resolver.AddressResolverGroup;
import io.netty.resolver.InetNameResolver;
import io.netty.resolver.InetSocketAddressResolver;
import io.netty.util.concurrent.EventExecutor;
import io.netty.util.concurrent.Promise;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import javax.net.ssl.SSLHandshakeException;
import java.net.ConnectException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NoRouteToHostException;
import java.net.SocketException;
import java.net.URI;
import java.net.UnknownHostException;
import java.nio.channels.ClosedChannelException;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutionException;

public class TlsTest {
    @Test
    public void badSsl() {
        for (String uri : Arrays.asList(
                "https://expired.badssl.com/",
                "https://wrong.host.badssl.com/",
                "https://self-signed.badssl.com/",
                "https://untrusted-root.badssl.com/",
                //"https://revoked.badssl.com/", not implemented
                //"https://pinning-test.badssl.com/", not implemented
                "https://no-subject.badssl.com/",
                "https://reversed-chain.badssl.com/",
                "https://rc4-md5.badssl.com/",
                "https://rc4.badssl.com/",
                "https://3des.badssl.com/",
                "https://null.badssl.com/",
                "https://dh480.badssl.com/",
                "https://dh512.badssl.com/",
                "https://dh1024.badssl.com/",
                "https://dh-small-subgroup.badssl.com/",
                "https://dh-composite.badssl.com/"
        )) {
            ExecutionException e = null;
            for (int i = 0; i < 5; i++) {
                try (HttpClient client = new NettyHttpProvider().newBuilder()
                    .baseUri(URI.create(uri))
                    .build()) {
                    e = Assertions.assertThrows(
                        ExecutionException.class,
                        () -> client.createRequest(Method.GET).execute().toCompletableFuture().get(),
                        uri);
                    if (!isNetworkFailure(e)) {
                        break;
                    }
                    e.printStackTrace();
                }
            }
            // badssl.com is an external host; skip rather than fail when the TLS handshake could not be reached
            ExecutionException failure = e;
            Assumptions.assumeFalse(isNetworkFailure(failure), () -> uri + " unreachable: " + causeChain(failure));
            Assertions.assertTrue(failure.getCause().getCause() instanceof SSLHandshakeException, () -> uri + ": " + causeChain(failure));
        }
    }

    /**
     * Whether the request failed before TLS certificate validation, e.g. because the runner network
     * timed out, refused or closed the connection.
     */
    private static boolean isNetworkFailure(Throwable e) {
        boolean network = false;
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (t instanceof SSLHandshakeException) {
                return false;
            }
            if (t instanceof ConnectException || t instanceof UnknownHostException || t instanceof NoRouteToHostException
                || t instanceof ClosedChannelException || t instanceof SocketException) {
                network = true;
            }
        }
        return network;
    }

    private static String causeChain(Throwable e) {
        StringBuilder sb = new StringBuilder();
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (!sb.isEmpty()) {
                sb.append(" <- ");
            }
            sb.append(t);
        }
        return sb.toString();
    }

    /**
     * AddressResolverGroup that returns a fixed address for a fixed host. The tests use this to make *.example.com
     * resolve to 127.0.0.1
     */
    private static class MockAddressResolverGroup extends AddressResolverGroup<InetSocketAddress> {
        private final String expectedHost;
        private final InetAddress address;

        MockAddressResolverGroup(String expectedHost, InetAddress address) {
            this.expectedHost = expectedHost;
            this.address = address;
        }

        @Override
        protected AddressResolver<InetSocketAddress> newResolver(EventExecutor executor) {
            return new InetSocketAddressResolver(executor, new InetNameResolver(executor) {
                @Override
                protected void doResolve(String inetHost, Promise<InetAddress> promise) {
                    Assertions.assertEquals(expectedHost, inetHost);
                    promise.setSuccess(address);
                }

                @Override
                protected void doResolveAll(String inetHost, Promise<List<InetAddress>> promise) {
                    Assertions.assertEquals(expectedHost, inetHost);
                    promise.setSuccess(Collections.singletonList(address));
                }
            });
        }
    }
}
