/*
 * Copyright (c) 2026 Ragalikx
 * MIT License - see the LICENSE file in the repository root.
 * If you use this code, please credit the author.
 */
package steambridge.dedicated;

import io.netty.bootstrap.Bootstrap;
import io.netty.channel.ChannelFuture;
import io.netty.channel.ChannelInitializer;
import io.netty.channel.ChannelOption;
import io.netty.channel.nio.NioEventLoopGroup;
import io.netty.channel.socket.SocketChannel;
import io.netty.channel.socket.nio.NioSocketChannel;
import java.io.File;
import java.net.InetSocketAddress;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.IntConsumer;
import steambridge.steam.LoopbackBridge;
import steambridge.steam.SteamBanStore;
import steambridge.steam.SteamRuntime;
import steambridge.steam.SteamServerBase;

/** steam guests are piped into the server's own tcp port, like lan players */
final class ServerHost extends SteamServerBase {
    private static final org.apache.logging.log4j.Logger LOG =
            org.apache.logging.log4j.LogManager.getLogger("steambridge");
    private static final NioEventLoopGroup GROUP =
            new NioEventLoopGroup(
                    2,
                    new java.util.concurrent.ThreadFactory() {
                        private final AtomicInteger next = new AtomicInteger();

                        @Override
                        public Thread newThread(Runnable task) {
                            Thread thread = new Thread(task, "SteamBridge-Bridge-" + next.incrementAndGet());
                            thread.setDaemon(true);
                            return thread;
                        }
                    });

    static final class Bans extends SteamBanStore {
        static final Bans INSTANCE = new Bans();

        @Override
        protected File resolveStorageFile() {
            return new File("steambridge/bans.json");
        }
    }

    private final String address;

    ServerHost(AccessPolicy access, String address, int port) {
        super(access, "server");
        this.address = address;
        setMcPort(port);
    }

    boolean start() {
        return startHost();
    }

    @Override
    protected SteamRuntime<?, ?> runtime() {
        return ServerSteam.INSTANCE;
    }

    @Override
    protected SteamBanStore bans() {
        return Bans.INSTANCE;
    }

    @Override
    protected String displayName(long steamId) {
        try {
            com.codedisaster.steamworks.SteamFriends friends = ServerSteam.INSTANCE.getFriends();
            if (friends != null) {
                String name =
                        friends.getFriendPersonaName(
                                com.codedisaster.steamworks.SteamID.createFromNativeHandle(steamId));
                if (name != null && !name.isEmpty() && !"[unknown]".equals(name)) return name;
            }
        } catch (RuntimeException | LinkageError ignored) {
        }
        return Long.toString(steamId);
    }

    @Override
    protected void executeOnClient(Runnable task) {
        task.run();
    }

    @Override
    protected boolean integratedServerAvailable() {
        return true;
    }

    @Override
    protected boolean createLoopbackBridge(int handle, long steamId, int port, IntConsumer bound) {
        LoopbackBridge bridge = new LoopbackBridge(handle, ServerSteam.INSTANCE);
        ServerSteam.INSTANCE.registerLoopback(handle, bridge);
        Bootstrap bootstrap =
                new Bootstrap()
                        .group(GROUP)
                        .channel(NioSocketChannel.class)
                        .option(ChannelOption.TCP_NODELAY, true)
                        .handler(
                                new ChannelInitializer<SocketChannel>() {
                                    @Override
                                    protected void initChannel(SocketChannel channel) {
                                        channel.pipeline()
                                                .addLast(
                                                        "login",
                                                        new LoginSniffer(
                                                                name ->
                                                                        attachMinecraftPlayer(
                                                                                (InetSocketAddress)
                                                                                        channel
                                                                                                .localAddress(),
                                                                                name)));
                                        channel.pipeline().addLast("bridge", bridge);
                                    }
                                });
        try {
            ChannelFuture future = bootstrap.connect(address, port).syncUninterruptibly();
            if (future.isSuccess()) {
                InetSocketAddress local = (InetSocketAddress) future.channel().localAddress();
                if (bound != null) bound.accept(local.getPort());
                return true;
            }
        } catch (Exception failure) {
            LOG.error(
                    "[SteamBridge] Can not reach the server at {}:{} ({})",
                    address,
                    port,
                    failure.getMessage());
        }
        bridge.closeLocalOnly("Local connection failed");
        return false;
    }
}
