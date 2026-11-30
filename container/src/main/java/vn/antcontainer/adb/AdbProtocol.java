package vn.antcontainer.adb;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;

public final class AdbProtocol {
    public static final int ADB_HEADER_LENGTH = 24;

    public static final int CMD_SYNC = 0x434e5953;
    public static final int CMD_CNXN = 0x4e584e43;
    public static final int CMD_AUTH = 0x48545541;
    public static final int CMD_OPEN = 0x4e45504f;
    public static final int CMD_OKAY = 0x59414b4f;
    public static final int CMD_CLSE = 0x45534c43;
    public static final int CMD_WRTE = 0x45545257;

    public static final int CONNECT_VERSION = 0x01000000;
    public static final int CONNECT_MAXDATA = 4096;
    public static final byte[] CONNECT_PAYLOAD = "host::AntContainer\0".getBytes(StandardCharsets.UTF_8);

    public static final int AUTH_TYPE_TOKEN = 1;
    public static final int AUTH_TYPE_SIGNATURE = 2;
    public static final int AUTH_TYPE_RSAPUBLICKEY = 3;

    public static byte[] generateMessage(int cmd, int arg0, int arg1, byte[] payload) {
        int length = payload != null ? payload.length : 0;
        ByteBuffer message = ByteBuffer.allocate(ADB_HEADER_LENGTH + length).order(ByteOrder.LITTLE_ENDIAN);
        message.putInt(cmd);
        message.putInt(arg0);
        message.putInt(arg1);
        message.putInt(length);
        message.putInt(getPayloadChecksum(payload));
        message.putInt(cmd ^ 0xFFFFFFFF);
        if (payload != null) {
            message.put(payload);
        }
        return message.array();
    }

    public static byte[] generateConnect() {
        return generateMessage(CMD_CNXN, CONNECT_VERSION, CONNECT_MAXDATA, CONNECT_PAYLOAD);
    }

    public static byte[] generateAuth(int type, byte[] data) {
        return generateMessage(CMD_AUTH, type, 0, data);
    }

    public static byte[] generateOpen(int localId, String destination) {
        byte[] dest = (destination.endsWith("\0") ? destination : destination + "\0")
                .getBytes(StandardCharsets.UTF_8);
        return generateMessage(CMD_OPEN, localId, 0, dest);
    }

    public static byte[] generateWrite(int localId, int remoteId, byte[] data) {
        return generateMessage(CMD_WRTE, localId, remoteId, data);
    }

    public static byte[] generateClose(int localId, int remoteId) {
        return generateMessage(CMD_CLSE, localId, remoteId, null);
    }

    public static byte[] generateReady(int localId, int remoteId) {
        return generateMessage(CMD_OKAY, localId, remoteId, null);
    }

    private static int getPayloadChecksum(byte[] payload) {
        if (payload == null) return 0;
        int checksum = 0;
        for (byte b : payload) {
            checksum += (b & 0xFF);
        }
        return checksum;
    }

    public static boolean validateMessage(ByteBuffer b) {
        if (b.remaining() < ADB_HEADER_LENGTH) return false;
        b.order(ByteOrder.LITTLE_ENDIAN);
        int cmd = b.getInt(0);
        int magic = b.getInt(20);
        return (cmd ^ 0xFFFFFFFF) == magic;
    }
}
