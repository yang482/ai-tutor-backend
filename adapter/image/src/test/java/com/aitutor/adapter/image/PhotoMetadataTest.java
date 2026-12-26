package com.aitutor.adapter.image;

import com.aitutor.context.learning.LearningException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;
import java.util.zip.CRC32;

import static java.nio.charset.StandardCharsets.ISO_8859_1;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PhotoMetadataTest {
    private static final String SECRET = "GPS-37.5665,126.9780";
    private final ProblemPhotoNormalizer normalizer = new ProblemPhotoNormalizer(new OpenizeHeifConverter());

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void removesJpegMetadataAndKeepsPixelsAndOrientation(boolean progressive) throws Exception {
        byte[] plain = jpeg(progressive);
        byte[] exif = concat("Exif\0\0".getBytes(ISO_8859_1), tiff(6));
        byte[] photo = concat(Arrays.copyOf(plain, 2), segment(0xE1, exif),
            segment(0xE1, ("http://ns.adobe.com/xap/1.0/\0" + SECRET).getBytes(ISO_8859_1)),
            segment(0xED, SECRET.getBytes(ISO_8859_1)), segment(0xFE, SECRET.getBytes(ISO_8859_1)),
            Arrays.copyOfRange(plain, 2, plain.length), SECRET.getBytes(ISO_8859_1));

        byte[] stripped = normalizer.normalize(photo).bytes();

        assertThat(new String(stripped, ISO_8859_1)).doesNotContain("GPS", "37.5665").contains("Exif");
        assertSamePixels(stripped, plain);
        // 남긴 EXIF에는 회전 방향만 있으며, 다시 처리해도 같다.
        assertThat(stripped).hasSize(plain.length + 36);
        assertThat(ByteBuffer.wrap(stripped).getShort(2 + 4 + 6 + 8 + 2 + 8)).isEqualTo((short) 6);
        assertThat(normalizer.normalize(stripped).bytes()).isEqualTo(stripped);
    }

    @Test
    void leavesPhotosWithoutMetadataUnchanged() throws Exception {
        byte[] jpeg = jpeg(false);
        byte[] png = png();
        assertThat(normalizer.normalize(jpeg).bytes()).isEqualTo(jpeg);
        assertThat(normalizer.normalize(png).bytes()).isEqualTo(png);
    }

    @Test
    void removesPngMetadataAndKeepsPixelsAndOrientation() throws Exception {
        byte[] plain = png();
        int afterHeader = 8 + 25;
        byte[] photo = concat(Arrays.copyOf(plain, afterHeader), chunk("tEXt", SECRET.getBytes(ISO_8859_1)),
            chunk("iTXt", SECRET.getBytes(ISO_8859_1)), chunk("eXIf", tiff(8)),
            Arrays.copyOfRange(plain, afterHeader, plain.length), SECRET.getBytes(ISO_8859_1));

        byte[] stripped = normalizer.normalize(photo).bytes();

        assertThat(new String(stripped, ISO_8859_1)).doesNotContain("GPS", "tEXt", "iTXt").contains("eXIf");
        assertThat(stripped).hasSize(plain.length + 12 + 26);
        assertSamePixels(stripped, plain);
    }

    @Test
    void rejectsBrokenPhotosBeforeStoringThem() throws Exception {
        byte[] brokenPng = Arrays.copyOf(png(), 40);
        for (byte[] broken : new byte[][] {{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF}, brokenPng}) {
            assertThatThrownBy(() -> normalizer.normalize(broken)).isInstanceOfSatisfying(LearningException.class,
                e -> assertThat(e.kind()).isEqualTo(LearningException.Kind.UNREADABLE_PROBLEM_PHOTO));
        }
    }

    private static void assertSamePixels(byte[] actual, byte[] expected) throws Exception {
        var first = ImageIO.read(new ByteArrayInputStream(actual));
        var second = ImageIO.read(new ByteArrayInputStream(expected));
        int width = second.getWidth();
        int height = second.getHeight();
        assertThat(first.getRGB(0, 0, width, height, null, 0, width))
            .isEqualTo(second.getRGB(0, 0, width, height, null, 0, width));
    }

    private static BufferedImage image() {
        var image = new BufferedImage(48, 32, BufferedImage.TYPE_INT_RGB);
        for (int x = 0; x < 48; x++) {
            for (int y = 0; y < 32; y++) {
                image.setRGB(x, y, new Color(x * 5, y * 7, (x * y) % 256).getRGB());
            }
        }
        return image;
    }

    private static byte[] jpeg(boolean progressive) throws Exception {
        var bytes = new ByteArrayOutputStream();
        var writer = ImageIO.getImageWritersByFormatName("jpeg").next();
        try (var output = new MemoryCacheImageOutputStream(bytes)) {
            writer.setOutput(output);
            var parameters = writer.getDefaultWriteParam();
            parameters.setProgressiveMode(progressive
                ? ImageWriteParam.MODE_DEFAULT : ImageWriteParam.MODE_DISABLED);
            writer.write(null, new IIOImage(image(), null, null), parameters);
        } finally {
            writer.dispose();
        }
        return bytes.toByteArray();
    }

    private static byte[] png() throws Exception {
        var bytes = new ByteArrayOutputStream();
        ImageIO.write(image(), "png", bytes);
        return bytes.toByteArray();
    }

    /** 휴대전화처럼 리틀 엔디언이고, 회전 방향과 다른 항목이 함께 있는 EXIF. */
    private static byte[] tiff(int orientation) {
        return ByteBuffer.allocate(38 + SECRET.length()).order(ByteOrder.LITTLE_ENDIAN)
            .putShort((short) 0x4949).putShort((short) 42).putInt(8)
            .putShort((short) 2)
            .putShort((short) 0x010F).putShort((short) 2).putInt(SECRET.length()).putInt(38)
            .putShort((short) 0x0112).putShort((short) 3).putInt(1).putShort((short) orientation).putShort((short) 0)
            .putInt(0)
            .put(SECRET.getBytes(ISO_8859_1))
            .array();
    }

    private static byte[] segment(int marker, byte[] payload) {
        return ByteBuffer.allocate(4 + payload.length).put((byte) 0xFF).put((byte) marker)
            .putShort((short) (2 + payload.length)).put(payload).array();
    }

    private static byte[] chunk(String type, byte[] data) {
        byte[] typeAndData = concat(type.getBytes(ISO_8859_1), data);
        var crc = new CRC32();
        crc.update(typeAndData);
        return ByteBuffer.allocate(8 + typeAndData.length).putInt(data.length).put(typeAndData)
            .putInt((int) crc.getValue()).array();
    }

    private static byte[] concat(byte[]... parts) {
        var output = new ByteArrayOutputStream();
        for (byte[] part : parts) {
            output.writeBytes(part);
        }
        return output.toByteArray();
    }
}
