package steambridge.steam;

import static java.lang.foreign.ValueLayout.*;

import steambridge.panama.SteamPlatform;

import java.lang.foreign.MemorySegment;

public final class SteamOffsets {
    private static final SteamPlatform PLATFORM = SteamPlatform.current();
    public static final long IDENTITY_BYTES = 136;
    public static final long CONNECTION_INFO_BYTES = 696;
    public static final long REALTIME_BYTES = 120;
    public static final long CALLBACK_BYTES = PLATFORM.callbackBytes();
    public static final long MESSAGE_BYTES = 216;

    public static final int IDENTITY_DATA = 8;
    public static final int IDENTITY_DATA_BYTES = 128;
    public static final int INFO_IDENTITY = 0;
    public static final int INFO_LISTEN = 144;
    public static final int INFO_ADDR_REMOTE = 148;
    public static final int INFO_ADDR_PORT = 164;
    public static final int INFO_POP_REMOTE = 168;
    public static final int INFO_POP_RELAY = 172;
    public static final int INFO_STATE = 176;
    public static final int INFO_END_REASON = 180;
    public static final int INFO_END_DEBUG = 184;
    public static final int INFO_DESCRIPTION = 312;
    public static final int INFO_FLAGS = 440;
    public static final int CALLBACK_CONNECTION = 0;
    public static final int CALLBACK_INFO = PLATFORM.callbackInfo();
    public static final int CALLBACK_OLD_STATE = PLATFORM.callbackOldState();
    public static final int MESSAGE_DATA = 0;
    public static final int MESSAGE_SIZE = 8;
    public static final int MESSAGE_CONNECTION = 12;
    public static final int REALTIME_PING = 4;
    public static final int REALTIME_PENDING_UNRELIABLE = 36;
    public static final int REALTIME_PENDING_RELIABLE = 40;
    public static final int REALTIME_SEND_BYTES = 20;
    public static final int REALTIME_RECEIVE_BYTES = 28;
    public static final int REALTIME_QUEUE_TIME = 48;
    public static final int REALTIME_SEND_RATE = 32;
    public static final int DISPATCH_BYTES = PLATFORM.dispatchBytes();
    public static final int DISPATCH_TYPE = 4;
    public static final int DISPATCH_PAYLOAD = 8;
    public static final int DISPATCH_SIZE = 16;
    public static final int INVITE_TEXT = 8;
    public static final int INVITE_TEXT_BYTES = 256;
    public static final int INVITE_BYTES = 264;
    public static final int RICH_PRESENCE_MIN_BYTES = 12;
    public static final int PERSONA_ID = 0;
    public static final int PERSONA_FLAGS = 8;
    public static final int AVATAR_ID = 0;
    public static final int ERROR_BYTES = 1024;
    public static final int PERSONA_MIN_BYTES = 12;
    public static final int AVATAR_MIN_BYTES = 20;
    public static final int DEBUG_STRING_BYTES = 128;

    private SteamOffsets() {}

    public static void validateLayout() {
        if (ADDRESS.byteSize() != 8)
            throw new UnsupportedOperationException("Steam ABI requires 64-bit pointers");
    }

    public static final class SteamNetworkingIdentity {
        public int m_eType;
        public final byte[] m_data = new byte[IDENTITY_DATA_BYTES];
    }

    public static final class SteamNetConnectionInfo {
        public final SteamNetworkingIdentity m_identityRemote = new SteamNetworkingIdentity();
        public int m_hListenSocket, m_idPOPRemote, m_idPOPRelay, m_eState, m_eEndReason, m_nFlags;
        public byte[] m_szEndDebug = new byte[128];
        public byte[] m_szConnectionDescription = new byte[128];
    }

    public static final class SteamNetConnectionStatusChangedCallback {
        public int m_hConn, m_eOldState;
        public SteamNetConnectionInfo m_info;
    }

    /** SteamNetworkingIPAddr: 16 byte ipv6 (ipv4 mapped) + little endian port, "" when unset */
    public static String readRemoteAddress(MemorySegment memory) {
        byte[] ip = memory.asSlice(INFO_ADDR_REMOTE, 16).toArray(JAVA_BYTE);
        int port = Short.toUnsignedInt(memory.get(JAVA_SHORT_UNALIGNED, INFO_ADDR_PORT));
        boolean empty = true;
        for (byte b : ip) if (b != 0) empty = false;
        if (empty) return "";
        boolean mapped = ip[10] == (byte) 0xFF && ip[11] == (byte) 0xFF;
        for (int i = 0; i < 10 && mapped; i++) if (ip[i] != 0) mapped = false;
        try {
            java.net.InetAddress address =
                    java.net.InetAddress.getByAddress(
                            mapped ? java.util.Arrays.copyOfRange(ip, 12, 16) : ip);
            String host = address.getHostAddress();
            return (mapped ? host : "[" + host + "]") + (port != 0 ? ":" + port : "");
        } catch (java.net.UnknownHostException impossible) {
            return "";
        }
    }

    /** SteamNetworkingPOPID packs up to 4 ascii chars, e.g. fra or sto2 */
    public static String popName(int id) {
        if (id == 0) return "";
        StringBuilder name = new StringBuilder();
        for (int shift = 24; shift >= 0; shift -= 8) {
            int c = (id >>> shift) & 0xFF;
            if (c >= 0x20 && c < 0x7F) name.append((char) c);
        }
        return name.toString();
    }

    public static SteamNetConnectionInfo readInfo(MemorySegment memory) {
        SteamNetConnectionInfo info = new SteamNetConnectionInfo();
        MemorySegment.copy(
                memory,
                JAVA_BYTE,
                INFO_IDENTITY + IDENTITY_DATA,
                info.m_identityRemote.m_data,
                0,
                IDENTITY_DATA_BYTES);
        info.m_identityRemote.m_eType = memory.get(JAVA_INT_UNALIGNED, INFO_IDENTITY);
        info.m_hListenSocket = memory.get(JAVA_INT, INFO_LISTEN);
        info.m_idPOPRemote = memory.get(JAVA_INT, INFO_POP_REMOTE);
        info.m_idPOPRelay = memory.get(JAVA_INT, INFO_POP_RELAY);
        info.m_eState = memory.get(JAVA_INT, INFO_STATE);
        info.m_eEndReason = memory.get(JAVA_INT, INFO_END_REASON);
        info.m_szEndDebug = memory.asSlice(INFO_END_DEBUG, DEBUG_STRING_BYTES).toArray(JAVA_BYTE);
        info.m_szConnectionDescription =
                memory.asSlice(INFO_DESCRIPTION, DEBUG_STRING_BYTES).toArray(JAVA_BYTE);
        info.m_nFlags = memory.get(JAVA_INT, INFO_FLAGS);
        return info;
    }

    public static SteamNetConnectionStatusChangedCallback readCallback(MemorySegment pointer) {
        return readCallback(pointer, PLATFORM);
    }

    public static SteamNetConnectionStatusChangedCallback readCallback(
            MemorySegment pointer, SteamPlatform platform) {
        MemorySegment memory = pointer.reinterpret(platform.callbackBytes());
        SteamNetConnectionStatusChangedCallback event =
                new SteamNetConnectionStatusChangedCallback();
        event.m_hConn = memory.get(JAVA_INT, CALLBACK_CONNECTION);
        event.m_info = readInfo(memory.asSlice(platform.callbackInfo(), CONNECTION_INFO_BYTES));
        event.m_eOldState = memory.get(JAVA_INT, platform.callbackOldState());
        return event;
    }
}
