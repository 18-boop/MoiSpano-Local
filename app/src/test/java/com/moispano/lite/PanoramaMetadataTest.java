package com.moispano.lite;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;

public final class PanoramaMetadataTest {
    private static final byte[] SAMPLE_JPEG = new byte[]{
            (byte) 0xff, (byte) 0xd8,
            (byte) 0xff, (byte) 0xe0, 0x00, 0x04, 0x01, 0x02,
            (byte) 0xff, (byte) 0xda, 0x00, 0x02, 0x11, 0x22,
            (byte) 0xff, (byte) 0xd9
    };

    @Test
    public void addsGpanoAndPreservesImagePayload() throws Exception {
        byte[] result = PanoramaMetadata.injectGpano(SAMPLE_JPEG, 4096, 2048);
        String text = new String(result, StandardCharsets.UTF_8);
        assertTrue(text.contains("GPano:ProjectionType=\"equirectangular\""));
        assertTrue(text.contains("GPano:FullPanoWidthPixels=\"4096\""));
        assertEquals(1, occurrences(result, "http://ns.adobe.com/xap/1.0/"));
        assertArrayEquals(new byte[]{0x11, 0x22, (byte) 0xff, (byte) 0xd9},
                Arrays.copyOfRange(result, result.length - 4, result.length));
    }

    @Test
    public void replacesExistingXmpInsteadOfDuplicatingIt() throws Exception {
        byte[] once = PanoramaMetadata.injectGpano(SAMPLE_JPEG, 4096, 2048);
        byte[] twice = PanoramaMetadata.injectGpano(once, 8192, 4096);
        assertEquals(1, occurrences(twice, "http://ns.adobe.com/xap/1.0/"));
        assertEquals(1, occurrences(twice, "GPano:FullPanoWidthPixels="));
        String text = new String(twice, StandardCharsets.UTF_8);
        assertTrue(text.contains("GPano:FullPanoWidthPixels=\"8192\""));
    }

    @Test(expected = java.io.IOException.class)
    public void rejectsNonJpegInput() throws Exception {
        PanoramaMetadata.injectGpano(new byte[]{1, 2, 3, 4}, 100, 50);
    }

    private static int occurrences(byte[] data, String needle) {
        byte[] token = needle.getBytes(StandardCharsets.UTF_8);
        int count = 0;
        for (int i = 0; i <= data.length - token.length; i++) {
            boolean match = true;
            for (int j = 0; j < token.length; j++) {
                if (data[i + j] != token[j]) {
                    match = false;
                    break;
                }
            }
            if (match) {
                count++;
            }
        }
        return count;
    }
}
