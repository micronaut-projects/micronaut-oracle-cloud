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

import io.micronaut.core.annotation.Internal;
import io.micronaut.core.annotation.Nullable;
import io.micronaut.core.io.buffer.ReadBufferFactory;
import io.micronaut.core.type.Argument;
import io.micronaut.http.ByteBodyHttpResponse;
import io.micronaut.http.body.AvailableByteBody;
import io.micronaut.http.body.ByteBody;
import io.micronaut.http.body.CloseableAvailableByteBody;
import io.micronaut.http.body.stream.AvailableByteArrayBody;
import io.micronaut.json.JsonMapper;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Executor;
import java.util.function.Function;

@Internal
final class MicronautHttpResponse implements BufferableHttpResponse {
    private final JsonMapper jsonMapper;
    private final io.micronaut.http.HttpResponse<?> mnResponse;
    private final Executor offloadExecutor;
    private LimitedBufferingSubscriber limitedBufferingSubscriber;
    private CompletionStage<String> textBody;
    /**
     * Set by {@link #bufferBody()}, released by {@link #close()}.
     */
    @Nullable
    private CompletableFuture<? extends CloseableAvailableByteBody> bufferedBody;
    /**
     * Copy of the body if it was requested without {@link #bufferBody()}. The SDK does not close a successful response
     * after it has read the body, so this must not be a buffer that has to be released.
     */
    @Nullable
    private CompletableFuture<byte[]> bodyBytes;

    MicronautHttpResponse(JsonMapper jsonMapper, io.micronaut.http.HttpResponse<?> mnResponse, Executor offloadExecutor) {
        this.jsonMapper = jsonMapper;
        this.mnResponse = mnResponse;
        this.offloadExecutor = offloadExecutor;
    }

    @Override
    public int status() {
        return mnResponse.code();
    }

    @Override
    public Map<String, List<String>> headers() {
        return new MicronautHeaderMap(mnResponse.getHeaders());
    }

    private ByteBody byteBody() {
        if (!(mnResponse instanceof ByteBodyHttpResponse<?> bbhr)) {
            throw new UnsupportedOperationException("A micronaut client filter replaced the HTTP response. This is not supported for the micronaut-oracle-cloud HTTP client.");
        }
        return bbhr.byteBody();
    }

    @Override
    public CompletableFuture<Void> bufferBody() {
        if (bodyBytes != null) {
            // a filter has already read the body
            return bodyBytes.thenAccept(bytes -> { });
        }
        bufferedBody = byteBody().buffer();
        return bufferedBody.thenAccept(body -> { });
    }

    @Override
    public CompletionStage<InputStream> streamBody() {
        if (bufferedBody != null || bodyBytes != null) {
            return readBody(AvailableByteBody::toInputStream);
        }
        ByteBody byteBody = byteBody();
        // keep the start of the body, in case it is requested again as another type
        limitedBufferingSubscriber = new LimitedBufferingSubscriber(4096);
        byteBody.split(ByteBody.SplitBackpressureMode.SLOWEST).toByteBufferPublisher().subscribe(limitedBufferingSubscriber);
        bodyBytes = limitedBufferingSubscriber.future;
        return CompletableFuture.completedFuture(byteBody.toInputStream());
    }

    /**
     * Read the whole body. Can be called repeatedly.
     *
     * @param reader Function that consumes the body it gets
     */
    private <T> CompletionStage<T> readBody(Function<AvailableByteBody, T> reader) {
        if (bufferedBody != null) {
            return thenApply(bufferedBody, body -> reader.apply(body.split()));
        }
        if (bodyBytes == null) {
            bodyBytes = byteBody().buffer().thenApply(AvailableByteBody::toByteArray);
        }
        return thenApply(bodyBytes, bytes -> reader.apply(AvailableByteArrayBody.create(ReadBufferFactory.getJdkFactory().adapt(bytes))));
    }

    @Override
    public <T> CompletionStage<T> body(Class<T> type) {
        return readBody(body -> {
            boolean empty = body.length() == 0;
            try (InputStream stream = body.toInputStream()) {
                if (empty) {
                    /* This is a bit weird. jax-rs Response.readEntity says:
                     * "for a zero-length response entities returns a corresponding Java object
                     * that represents zero-length data."
                     * This appears to refer to types like byte[] and String, which return an empty
                     * array or string when the body is empty.
                     *
                     * For complex types, this behavior comes from jackson, and is explicitly
                     * against the jax-rs standard:
                     * https://github.com/FasterXML/jackson-jaxrs-providers/issues/49
                     * Basically, by default (which oci-sdk uses), jackson returns null when the
                     * body is empty.
                     *
                     * We replicate the jackson behavior here. We don't replicate the behavior for
                     * byte[] and String, those should usually go through textBody or other body
                     * methods anyway.
                     */
                    return null;
                }

                return jsonMapper.readValue(stream, type);
            } catch (IOException e) {
                throw new CompletionException(e);
            }
        });
    }

    @Override
    public <T> CompletionStage<List<T>> listBody(Class<T> type) {
        Argument<List<T>> listArgument = Argument.listOf(type);
        return readBody(body -> {
            try (InputStream stream = body.toInputStream()) {
                return jsonMapper.readValue(stream, listArgument);
            } catch (IOException e) {
                throw new CompletionException(e);
            }
        });
    }

    @Override
    public CompletionStage<String> textBody() {
        if (textBody == null) {
            textBody = readBody(body -> body.toString(StandardCharsets.UTF_8));
        }
        return textBody;
    }

    private <T, U> CompletionStage<U> thenApply(CompletionStage<T> stage, Function<? super T, ? extends U> fn) {
        if (offloadExecutor == null) {
            return stage.thenApply(fn);
        } else {
            return stage.thenApplyAsync(fn, offloadExecutor);
        }
    }

    @Override
    public void close() {
        if (limitedBufferingSubscriber != null) {
            limitedBufferingSubscriber.close();
        }
        if (bufferedBody != null) {
            // also releases a body that arrives later
            bufferedBody.thenAccept(CloseableAvailableByteBody::close);
        }
        if (mnResponse instanceof ByteBodyHttpResponse<?> c) {
            c.close();
        }
    }
}
