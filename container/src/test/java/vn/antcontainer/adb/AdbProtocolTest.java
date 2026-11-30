package vn.antcontainer.adb;

import org.junit.Test;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class AdbProtocolTest {

    @Test
    public void generateConnectProducesValidHeaderAndChecksum() {
        byte[] packet = AdbProtocol.generateConnect();
        assertEquals(AdbProtocol.ADB_HEADER_LENGTH + AdbProtocol.CONNECT_PAYLOAD.length, packet.length);

        ByteBuffer buf = ByteBuffer.wrap(packet).order(ByteOrder.LITTLE_ENDIAN);
        assertEquals(AdbProtocol.CMD_CNXN, buf.getInt(0));
        assertEquals(AdbProtocol.CONNECT_VERSION, buf.getInt(4));
        assertEquals(AdbProtocol.CONNECT_MAXDATA, buf.getInt(8));
        assertEquals(AdbProtocol.CONNECT_PAYLOAD.length, buf.getInt(12));
        assertEquals(sumBytes(AdbProtocol.CONNECT_PAYLOAD), buf.getInt(16));
        assertEquals(AdbProtocol.CMD_CNXN ^ 0xFFFFFFFF, buf.getInt(20));

        byte[] actualPayload = new byte[AdbProtocol.CONNECT_PAYLOAD.length];
        buf.position(AdbProtocol.ADB_HEADER_LENGTH);
        buf.get(actualPayload);
        assertArrayEquals(AdbProtocol.CONNECT_PAYLOAD, actualPayload);
        assertTrue(AdbProtocol.validateMessage(ByteBuffer.wrap(packet)));
    }

    @Test
    public void generateOpenAppendsSingleNullTerminator() {
        byte[] withoutNull = AdbProtocol.generateOpen(7, "shell:id");
        byte[] withNull = AdbProtocol.generateOpen(7, "shell:id\0");

        assertArrayEquals(withoutNull, withNull);
        ByteBuffer buf = ByteBuffer.wrap(withoutNull).order(ByteOrder.LITTLE_ENDIAN);
        assertEquals(AdbProtocol.CMD_OPEN, buf.getInt(0));
        assertEquals(7, buf.getInt(4));
        assertEquals(0, buf.getInt(8));
        assertEquals(9, buf.getInt(12));
        assertEquals('\0', withoutNull[withoutNull.length - 1]);
    }

    @Test
    public void generateWriteUsesUnsignedByteChecksum() {
        byte[] highBytes = new byte[]{(byte) 0xFF, (byte) 0x80, 0x01};
        byte[] packet = AdbProtocol.generateWrite(12, 34, highBytes);

        ByteBuffer buf = ByteBuffer.wrap(packet).order(ByteOrder.LITTLE_ENDIAN);
        assertEquals(AdbProtocol.CMD_WRTE, buf.getInt(0));
        assertEquals(12, buf.getInt(4));
        assertEquals(34, buf.getInt(8));
        assertEquals(3, buf.getInt(12));
        assertEquals(0xFF + 0x80 + 0x01, buf.getInt(16));
        assertTrue(AdbProtocol.validateMessage(ByteBuffer.wrap(packet)));
    }

    @Test
    public void generateCloseAndReadyProduceZeroPayloadPackets() {
        byte[] close = AdbProtocol.generateClose(3, 9);
        byte[] ready = AdbProtocol.generateReady(3, 9);

        assertEquals(AdbProtocol.ADB_HEADER_LENGTH, close.length);
        assertEquals(AdbProtocol.ADB_HEADER_LENGTH, ready.length);
        assertEquals(AdbProtocol.CMD_CLSE, ByteBuffer.wrap(close).order(ByteOrder.LITTLE_ENDIAN).getInt(0));
        assertEquals(0, ByteBuffer.wrap(close).order(ByteOrder.LITTLE_ENDIAN).getInt(16));
        assertEquals(AdbProtocol.CMD_OKAY, ByteBuffer.wrap(ready).order(ByteOrder.LITTLE_ENDIAN).getInt(0));
        assertTrue(AdbProtocol.validateMessage(ByteBuffer.wrap(close)));
        assertTrue(AdbProtocol.validateMessage(ByteBuffer.wrap(ready)));
    }

    @Test
    public void validateMessageRejectsShortOrCorruptedHeader() {
        assertFalse(AdbProtocol.validateMessage(ByteBuffer.wrap(new byte[23])));

        byte[] auth = AdbProtocol.generateAuth(AdbProtocol.AUTH_TYPE_TOKEN,
                "token".getBytes(StandardCharsets.US_ASCII));
        assertTrue(AdbProtocol.validateMessage(ByteBuffer.wrap(auth)));

        byte[] corruptedMagic = auth.clone();
        corruptedMagic[20] ^= 0x01;
        assertFalse(AdbProtocol.validateMessage(ByteBuffer.wrap(corruptedMagic)));

        byte[] corruptedCmd = auth.clone();
        corruptedCmd[0] ^= 0x01;
        assertFalse(AdbProtocol.validateMessage(ByteBuffer.wrap(corruptedCmd)));
    }

    private static int sumBytes(byte[] bytes) {
        int sum = 0;
        for (byte b : bytes) {
            sum += (b & 0xFF);
        }
        return sum;
    }
}
