/*
 * Copyright (c) 2026 Ragalikx
 * MIT License - see the LICENSE file in the repository root.
 * If you use this code, please credit the author.
 */
package steambridge.dedicated;

import io.netty.buffer.ByteBuf;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelOutboundHandlerAdapter;
import io.netty.channel.ChannelPromise;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.function.Consumer;

/**
 * Reads the player name from the first bytes a guest sends (handshake + login start). Both
 * packets are plain, uncompressed and unencrypted in every version, so no minecraft code is
 * needed. Bytes pass through untouched, the handler drops out after the name or 2 KiB.
 */
public final class LoginSniffer extends ChannelOutboundHandlerAdapter {
    private static final int LIMIT = 2048;
    private final ByteArrayOutputStream seen = new ByteArrayOutputStream();
    private final Consumer<String> onName;
    private boolean finished;

    LoginSniffer(Consumer<String> onName) {
        this.onName = onName;
    }

    @Override
    public void write(ChannelHandlerContext ctx, Object msg, ChannelPromise promise)
            throws Exception {
        if (!finished && msg instanceof ByteBuf) {
            ByteBuf buf = (ByteBuf) msg;
            int length = Math.min(buf.readableBytes(), LIMIT - seen.size());
            byte[] chunk = new byte[length];
            buf.getBytes(buf.readerIndex(), chunk);
            seen.write(chunk, 0, length);
            String name = parse(seen.toByteArray());
            if (name != null || seen.size() >= LIMIT) finish(ctx, name);
        }
        super.write(ctx, msg, promise);
    }

    private void finish(ChannelHandlerContext ctx, String name) {
        finished = true;
        if (name != null && !name.isEmpty()) {
            try {
                onName.accept(name);
            } catch (RuntimeException ignored) {
            }
        }
        ctx.pipeline().remove(this);
    }

    /** null while more bytes are needed or the guest is not logging in */
    public static String parse(byte[] data) {
        Reader in = new Reader(data);
        int handshakeEnd = in.frameEnd();
        if (handshakeEnd < 0 || in.varInt() != 0) return null;
        in.varInt(); // protocol
        in.string(); // address
        in.pos += 2; // port
        int next = in.varInt();
        if (in.failed || in.pos > handshakeEnd || next != 2) return null;
        in.pos = handshakeEnd;
        int loginEnd = in.frameEnd();
        if (loginEnd < 0 || in.varInt() != 0) return null;
        String name = in.string();
        if (in.failed || in.pos > loginEnd || name == null) return null;
        return name.length() <= 16 ? name : null;
    }

    private static final class Reader {
        private final byte[] data;
        private int pos;
        private boolean failed;

        Reader(byte[] data) {
            this.data = data;
        }

        int frameEnd() {
            int length = varInt();
            if (failed || length <= 0 || pos + length > data.length) {
                failed = true;
                return -1;
            }
            return pos + length;
        }

        int varInt() {
            int value = 0;
            for (int shift = 0; shift < 35; shift += 7) {
                if (pos >= data.length) {
                    failed = true;
                    return -1;
                }
                byte b = data[pos++];
                value |= (b & 0x7F) << shift;
                if ((b & 0x80) == 0) return value;
            }
            failed = true;
            return -1;
        }

        String string() {
            int length = varInt();
            if (failed || length < 0 || length > 1024 || pos + length > data.length) {
                failed = true;
                return null;
            }
            String text = new String(data, pos, length, StandardCharsets.UTF_8);
            pos += length;
            return text;
        }
    }
}
