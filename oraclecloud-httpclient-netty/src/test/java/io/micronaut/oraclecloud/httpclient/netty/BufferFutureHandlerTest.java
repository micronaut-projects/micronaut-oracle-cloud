package io.micronaut.oraclecloud.httpclient.netty;

import io.micronaut.http.exceptions.ContentLengthExceededException;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.channel.embedded.EmbeddedChannel;
import io.netty.handler.codec.http.DefaultHttpContent;
import io.netty.handler.codec.http.DefaultLastHttpContent;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.io.EOFException;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

@Deprecated
class BufferFutureHandlerTest {
    @Test
    public void normal() throws Exception {
        EmbeddedChannel embeddedChannel = new EmbeddedChannel();
        BufferFutureHandler handler = new BufferFutureHandler(embeddedChannel.alloc(), Integer.MAX_VALUE);
        AtomicBoolean released = new AtomicBoolean();
        embeddedChannel.pipeline().addLast(handler.new HandlerImpl(() -> released.set(true)));

        Assertions.assertFalse(handler.future.isDone());
        embeddedChannel.writeInbound(new DefaultHttpContent(Unpooled.wrappedBuffer("foo".getBytes(StandardCharsets.UTF_8))));
        Assertions.assertFalse(handler.future.isDone());
        embeddedChannel.writeInbound(new DefaultHttpContent(Unpooled.wrappedBuffer("bar".getBytes(StandardCharsets.UTF_8))));
        Assertions.assertFalse(handler.future.isDone());
        Assertions.assertFalse(released.get());
        embeddedChannel.writeInbound(new DefaultLastHttpContent());
        Assertions.assertTrue(handler.future.isDone());
        Assertions.assertTrue(released.get());
        Assertions.assertEquals(Unpooled.wrappedBuffer("foobar".getBytes(StandardCharsets.UTF_8)), handler.future.get());
    }

    @Test
    public void exception() throws Exception {
        EmbeddedChannel embeddedChannel = new EmbeddedChannel();
        BufferFutureHandler handler = new BufferFutureHandler(embeddedChannel.alloc(), Integer.MAX_VALUE);
        AtomicBoolean released = new AtomicBoolean();
        embeddedChannel.pipeline().addLast(handler.new HandlerImpl(() -> released.set(true)));

        Assertions.assertFalse(handler.future.isDone());
        embeddedChannel.writeInbound(Unpooled.wrappedBuffer("foo".getBytes(StandardCharsets.UTF_8)));
        Assertions.assertFalse(handler.future.isDone());
        Assertions.assertFalse(released.get());
        embeddedChannel.pipeline().fireExceptionCaught(new RuntimeException("test"));
        Assertions.assertTrue(handler.future.isDone());
        Assertions.assertTrue(released.get());
        embeddedChannel.writeInbound(new DefaultLastHttpContent());
        Assertions.assertTrue(handler.future.isDone());

        try {
            handler.future.get();
            Assertions.fail();
        } catch (ExecutionException e) {
            Assertions.assertEquals("test", e.getCause().getMessage());
        }
    }

    @Test
    public void doubleException() throws Exception {
        EmbeddedChannel embeddedChannel = new EmbeddedChannel();
        BufferFutureHandler handler = new BufferFutureHandler(embeddedChannel.alloc(), Integer.MAX_VALUE);
        AtomicBoolean released = new AtomicBoolean();
        embeddedChannel.pipeline().addLast(handler.new HandlerImpl(() -> released.set(true)));

        Assertions.assertFalse(released.get());
        Assertions.assertFalse(handler.future.isDone());
        embeddedChannel.pipeline().fireExceptionCaught(new RuntimeException("foo"));
        Assertions.assertTrue(released.get());
        Assertions.assertTrue(handler.future.isDone());
        embeddedChannel.pipeline().fireExceptionCaught(new RuntimeException("bar"));

        try {
            handler.future.get();
            Assertions.fail();
        } catch (ExecutionException e) {
            Assertions.assertEquals("foo", e.getCause().getMessage());
        }

        try {
            embeddedChannel.checkException();
            Assertions.fail();
        } catch (RuntimeException e) {
            Assertions.assertEquals("bar", e.getMessage());
        }
    }

    @Test
    public void cancel() throws Exception {
        EmbeddedChannel embeddedChannel = new EmbeddedChannel();
        BufferFutureHandler handler = new BufferFutureHandler(embeddedChannel.alloc(), Integer.MAX_VALUE);
        AtomicBoolean released = new AtomicBoolean();
        DecidedBodyHandler.HandlerImpl handlerImpl = handler.new HandlerImpl(() -> released.set(true));
        embeddedChannel.pipeline().addLast(handlerImpl);

        Assertions.assertFalse(handler.future.isDone());
        embeddedChannel.writeInbound(Unpooled.wrappedBuffer("foo".getBytes(StandardCharsets.UTF_8)));
        Assertions.assertFalse(handler.future.isDone());
        Assertions.assertFalse(released.get());
        embeddedChannel.pipeline().remove(handlerImpl);
        Assertions.assertTrue(handler.future.isDone());
        Assertions.assertTrue(released.get());

        try {
            handler.future.get();
            Assertions.fail();
        } catch (ExecutionException e) {
            // should happen
            Assertions.assertTrue(e.getCause() instanceof EOFException);
        }
    }

    @Test
    public void bodyAtLimit() throws Exception {
        EmbeddedChannel channel = new EmbeddedChannel();
        BufferFutureHandler handler = new BufferFutureHandler(channel.alloc(), 6);
        channel.pipeline().addLast(handler.new HandlerImpl(() -> { }));
        channel.writeInbound(
            new DefaultHttpContent(Unpooled.copiedBuffer("foo", StandardCharsets.UTF_8)),
            new DefaultLastHttpContent(Unpooled.copiedBuffer("bar", StandardCharsets.UTF_8)));

        ByteBuf body = handler.future.get(1, TimeUnit.SECONDS);
        Assertions.assertEquals("foobar", body.toString(StandardCharsets.UTF_8));
        body.release();
        Assertions.assertTrue(channel.isOpen());
        channel.finishAndReleaseAll();
    }

    @Test
    public void bodyOverLimit() {
        EmbeddedChannel channel = new EmbeddedChannel();
        BufferFutureHandler handler = new BufferFutureHandler(channel.alloc(), 5);
        AtomicInteger released = new AtomicInteger();
        channel.pipeline().addLast(handler.new HandlerImpl(released::incrementAndGet));
        ByteBuf first = Unpooled.copiedBuffer("foo", StandardCharsets.UTF_8);
        ByteBuf second = Unpooled.copiedBuffer("bar", StandardCharsets.UTF_8);
        channel.writeInbound(new DefaultHttpContent(first));
        Assertions.assertFalse(handler.future.isDone());
        channel.writeInbound(new DefaultHttpContent(second));

        ExecutionException e = Assertions.assertThrows(ExecutionException.class, () -> handler.future.get(1, TimeUnit.SECONDS));
        Assertions.assertInstanceOf(ContentLengthExceededException.class, e.getCause());
        Assertions.assertEquals(0, first.refCnt());
        Assertions.assertEquals(0, second.refCnt());
        Assertions.assertFalse(channel.isOpen());
        // the connection is returned to the pool handling exactly once
        Assertions.assertEquals(1, released.get());
        channel.finishAndReleaseAll();
    }

    @Test
    public void lateContentOverLimitIsReleased() {
        EmbeddedChannel channel = new EmbeddedChannel();
        BufferFutureHandler handler = new BufferFutureHandler(channel.alloc(), 2);
        ByteBuf first = Unpooled.copiedBuffer("foo", StandardCharsets.UTF_8);
        ByteBuf last = Unpooled.copiedBuffer("bar", StandardCharsets.UTF_8);
        // content that arrived before the user asked for the body, so the handler is not in the pipeline yet
        handler.onContent(new DefaultHttpContent(first));
        handler.onContent(new DefaultLastHttpContent(last));

        Assertions.assertTrue(handler.future.isCompletedExceptionally());
        Assertions.assertEquals(0, first.refCnt());
        Assertions.assertEquals(0, last.refCnt());
        channel.finishAndReleaseAll();
    }
}
