package io.micronaut.oraclecloud.httpclient.netty;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.channel.embedded.EmbeddedChannel;
import io.netty.handler.codec.http.DefaultHttpResponse;
import io.netty.handler.codec.http.DefaultLastHttpContent;
import io.netty.handler.codec.http.HttpResponseStatus;
import io.netty.handler.codec.http.HttpVersion;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Deprecated
class NettyHttpResponseTest {
    @Test
    void bufferedBodyDoesNotHoldNettyBuffers() throws Exception {
        EmbeddedChannel channel = new EmbeddedChannel();
        LimitedBufferingBodyHandler limited = new LimitedBufferingBodyHandler(4096);
        UndecidedBodyHandler undecided = new UndecidedBodyHandler(() -> channel.pipeline().remove(limited), channel.alloc());
        channel.pipeline().addLast(limited).addLast(undecided);
        NettyHttpResponse response = new NettyHttpResponse(
            null, new DefaultHttpResponse(HttpVersion.HTTP_1_1, HttpResponseStatus.UNAUTHORIZED), limited, undecided, null);

        CompletableFuture<?> buffered = response.bufferBody();
        channel.runPendingTasks();
        ByteBuf content = Unpooled.copiedBuffer("expired", StandardCharsets.UTF_8);
        channel.writeInbound(new DefaultLastHttpContent(content));

        // released before anybody reads or closes the response
        assertTrue(buffered.isDone());
        assertEquals(0, content.refCnt());
        assertEquals("expired", response.textBody().toCompletableFuture().get(1, TimeUnit.SECONDS));
        assertArrayEquals("expired".getBytes(StandardCharsets.UTF_8),
            response.streamBody().toCompletableFuture().get(1, TimeUnit.SECONDS).readAllBytes());
        response.close();
        channel.finishAndReleaseAll();
    }
}
