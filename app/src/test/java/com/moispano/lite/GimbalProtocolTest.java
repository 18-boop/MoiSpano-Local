package com.moispano.lite;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public final class GimbalProtocolTest {
    @Test
    public void eighteenDegreesUsesExpectedTick() {
        assertEquals(205, GimbalProtocol.angleTick(18.0));
        assertEquals(114, GimbalProtocol.angleTick(10.0));
        assertEquals(171, GimbalProtocol.angleTick(15.0));
        assertEquals(256, GimbalProtocol.angleTick(22.5));
    }

    @Test
    public void commandMatchesCapturedFrame() {
        byte[] frame = GimbalProtocol.command(18.0, 0, GimbalProtocol.SPEED_20S);
        assertArrayEquals(new byte[]{
                0x11, 0x01, 0x55, 0x01, 0x02, 0x08,
                0x00, (byte) 0xCD, 0x00, 0x00,
                (byte) 0x88, (byte) 0x88, 0x00, 0x00, 0x00, 0x0D, 0x0A
        }, frame);
    }

    @Test
    public void parsesIdleNotification() {
        byte[] frame = new byte[]{
                0x11, 0x10, 0x11, 0x01, 0x02, 0x08,
                0x00, (byte) 0xCD, 0x01, 0x01, 0x02,
                (byte) 0x88, 0x00, 0x00, 0x00, 0x0D, 0x0A,
                0x00, 0x00, 0x00
        };
        GimbalProtocol.Status status = GimbalProtocol.parseStatus(frame);
        assertNotNull(status);
        assertTrue(status.isIdle());
        assertEquals(18.0, status.angleDegrees(), 0.02);
        assertEquals(18.0, GimbalProtocol.tickAngle(205), 0.02);
    }

    @Test
    public void rejectsWrongHeader() {
        byte[] frame = new byte[17];
        frame[0] = 0x12;
        frame[1] = 0x10;
        assertEquals(null, GimbalProtocol.parseStatus(frame));
    }
}
