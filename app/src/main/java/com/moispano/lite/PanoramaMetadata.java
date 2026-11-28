package com.moispano.lite;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/** Adds the standard Google Photo Sphere XMP block to a JPEG without external libraries. */
public final class PanoramaMetadata {
    private static final byte[] XMP_HEADER = "http://ns.adobe.com/xap/1.0/\0".getBytes(StandardCharsets.UTF_8);

    private PanoramaMetadata() {
    }

    public static void writeGpano(File source, File destination, int width, int height) throws IOException {
        byte[] jpeg = readAll(source);
        byte[] result = injectGpano(jpeg, width, height);
        FileOutputStream output = new FileOutputStream(destination);
        try {
            output.write(result);
        } finally {
            output.close();
        }
    }

    static byte[] injectGpano(byte[] jpeg, int width, int height) throws IOException {
        if (jpeg.length < 4 || (jpeg[0] & 0xff) != 0xff || (jpeg[1] & 0xff) != 0xd8) {
            throw new IOException("不是有效的 JPEG 文件");
        }
        if (width <= 0 || height <= 0) {
            throw new IOException("全景图尺寸无效");
        }

        byte[] packet = gpanoPacket(width, height).getBytes(StandardCharsets.UTF_8);
        int segmentLength = 2 + XMP_HEADER.length + packet.length;
        if (segmentLength > 65535) {
            throw new IOException("XMP 元数据过大");
        }

        ByteArrayOutputStream output = new ByteArrayOutputStream(jpeg.length + segmentLength + 2);
        output.write(0xff);
        output.write(0xd8);
        writeApp1(output, segmentLength, packet);

        int cursor = 2;
        while (cursor < jpeg.length) {
            if ((jpeg[cursor] & 0xff) != 0xff || cursor + 1 >= jpeg.length) {
                throw new IOException("JPEG 标记结构损坏");
            }
            int markerStart = cursor;
            int marker = jpeg[cursor + 1] & 0xff;
            cursor += 2;
            if (marker == 0xda) {
                output.write(jpeg, markerStart, jpeg.length - markerStart);
                return output.toByteArray();
            }
            if (marker == 0xd9) {
                output.write(jpeg, markerStart, jpeg.length - markerStart);
                return output.toByteArray();
            }
            if (marker == 0x01 || (marker >= 0xd0 && marker <= 0xd7)) {
                output.write(jpeg, markerStart, 2);
                continue;
            }
            if (cursor + 2 > jpeg.length) {
                throw new IOException("JPEG 段长度缺失");
            }
            int length = ((jpeg[cursor] & 0xff) << 8) | (jpeg[cursor + 1] & 0xff);
            if (length < 2 || cursor + length > jpeg.length) {
                throw new IOException("JPEG 段长度无效");
            }
            boolean oldXmp = marker == 0xe1 && isXmpSegment(jpeg, cursor + 2, length - 2);
            if (!oldXmp) {
                output.write(jpeg, markerStart, length + 2);
            }
            cursor += length;
        }
        throw new IOException("JPEG 缺少图像数据");
    }

    private static void writeApp1(ByteArrayOutputStream output, int segmentLength, byte[] packet) throws IOException {
        output.write(0xff);
        output.write(0xe1);
        output.write((segmentLength >>> 8) & 0xff);
        output.write(segmentLength & 0xff);
        output.write(XMP_HEADER);
        output.write(packet);
    }

    private static boolean isXmpSegment(byte[] data, int offset, int length) {
        if (length < XMP_HEADER.length) {
            return false;
        }
        for (int i = 0; i < XMP_HEADER.length; i++) {
            if (data[offset + i] != XMP_HEADER[i]) {
                return false;
            }
        }
        return true;
    }

    private static String gpanoPacket(int width, int height) {
        return String.format(Locale.US,
                "<?xpacket begin=\"\" end=\"w\"?>" +
                        "<x:xmpmeta xmlns:x=\"adobe:ns:meta/\">" +
                        "<rdf:RDF xmlns:rdf=\"http://www.w3.org/1999/02/22-rdf-syntax-ns#\">" +
                        "<rdf:Description xmlns:GPano=\"http://ns.google.com/photos/1.0/panorama/\" " +
                        "GPano:UsePanoramaViewer=\"True\" GPano:ProjectionType=\"equirectangular\" " +
                        "GPano:FullPanoWidthPixels=\"%1$d\" GPano:FullPanoHeightPixels=\"%2$d\" " +
                        "GPano:CroppedAreaImageWidthPixels=\"%1$d\" GPano:CroppedAreaImageHeightPixels=\"%2$d\" " +
                        "GPano:CroppedAreaLeftPixels=\"0\" GPano:CroppedAreaTopPixels=\"0\" " +
                        "GPano:PoseHeadingDegrees=\"0\"/>" +
                        "</rdf:RDF></x:xmpmeta>",
                width, height);
    }

    private static byte[] readAll(File file) throws IOException {
        InputStream input = new FileInputStream(file);
        try {
            ByteArrayOutputStream output = new ByteArrayOutputStream((int) Math.min(file.length(), Integer.MAX_VALUE));
            byte[] buffer = new byte[64 * 1024];
            int count;
            while ((count = input.read(buffer)) != -1) {
                output.write(buffer, 0, count);
            }
            return output.toByteArray();
        } finally {
            input.close();
        }
    }
}
