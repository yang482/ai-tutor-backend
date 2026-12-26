package com.aitutor.adapter.image;

import com.aitutor.context.learning.LearningException;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.BufferUnderflowException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;
import java.util.Set;
import java.util.zip.CRC32;

import static java.nio.charset.StandardCharsets.ISO_8859_1;

/**
 * JPEG와 PNG에서 촬영 위치, 기기, 설명 같은 메타데이터를 지운다. 픽셀은 다시 인코딩하지 않는다.
 * 표시에 필요한 항목만 골라 남기며, EXIF에서는 회전 방향만 새 EXIF에 옮긴다.
 */
final class PhotoMetadata {
    private static final byte[] EXIF_HEADER = "Exif\0\0".getBytes(ISO_8859_1);
    private static final int ORIENTATION_TAG = 0x0112;
    private static final int UPRIGHT = 1;
    private static final int PNG_SIGNATURE_LENGTH = 8;
    /** 색과 투명도, 화소 비율을 정하는 보조 청크. 대문자로 시작하는 필수 청크는 모두 남긴다. */
    private static final Set<String> PNG_DISPLAY_CHUNKS = Set.of(
        "tRNS", "cHRM", "gAMA", "iCCP", "sBIT", "sRGB", "cICP", "bKGD", "pHYs");

    private PhotoMetadata() { }

    static byte[] stripJpeg(byte[] photo) {
        try {
            var input = ByteBuffer.wrap(photo);
            var body = new ByteArrayOutputStream(photo.length);
            int orientation = UPRIGHT;
            input.getShort(); // SOI
            while (true) {
                int marker = nextMarker(input);
                if (marker == 0xD9) { // EOI. 뒤에 붙은 미리보기와 동영상도 버린다.
                    break;
                }
                int start = input.position();
                int length = Short.toUnsignedInt(input.getShort());
                if (length < 2) {
                    throw unreadable(null);
                }
                byte[] payload = new byte[length - 2];
                input.get(payload);
                if (marker == 0xE1 && startsWith(payload, EXIF_HEADER)) {
                    orientation = orientation(ByteBuffer.wrap(payload, EXIF_HEADER.length,
                        payload.length - EXIF_HEADER.length).slice());
                }
                if (!keepsJpegSegment(marker, payload)) {
                    continue;
                }
                body.write(0xFF);
                body.write(marker);
                body.write(photo, start, length);
                if (marker == 0xDA) {
                    int scan = input.position();
                    skipScan(input);
                    body.write(photo, scan, input.position() - scan);
                    if (!input.hasRemaining()) { // 끝이 잘린 사진도 읽을 수 있는 데까지 쓴다.
                        break;
                    }
                }
            }
            var output = new ByteArrayOutputStream(body.size() + 64);
            output.write(0xFF);
            output.write(0xD8);
            if (orientation != UPRIGHT) {
                byte[] exif = orientationExif(orientation);
                output.write(0xFF);
                output.write(0xE1);
                output.writeBytes(ByteBuffer.allocate(2)
                    .putShort((short) (2 + EXIF_HEADER.length + exif.length)).array());
                output.writeBytes(EXIF_HEADER);
                output.writeBytes(exif);
            }
            body.writeTo(output);
            output.write(0xFF);
            output.write(0xD9);
            return output.toByteArray();
        } catch (BufferUnderflowException | IOException e) {
            throw unreadable(e);
        }
    }

    static byte[] stripPng(byte[] photo) {
        try {
            var input = ByteBuffer.wrap(photo).position(PNG_SIGNATURE_LENGTH);
            var output = new ByteArrayOutputStream(photo.length);
            output.write(photo, 0, PNG_SIGNATURE_LENGTH);
            String type;
            do {
                int length = input.getInt();
                if (length < 0 || length > input.remaining() - 8) {
                    throw unreadable(null);
                }
                byte[] typeAndData = new byte[4 + length];
                input.get(typeAndData);
                int crc = input.getInt();
                type = new String(typeAndData, 0, 4, ISO_8859_1);
                if (Character.isUpperCase(type.charAt(0)) || PNG_DISPLAY_CHUNKS.contains(type)) {
                    writeChunk(output, typeAndData, crc);
                } else if (type.equals("eXIf")) {
                    int orientation = orientation(ByteBuffer.wrap(typeAndData, 4, length).slice());
                    if (orientation != UPRIGHT) {
                        byte[] exif = orientationExif(orientation);
                        byte[] chunk = ByteBuffer.allocate(4 + exif.length).put("eXIf".getBytes(ISO_8859_1))
                            .put(exif).array();
                        var checksum = new CRC32();
                        checksum.update(chunk);
                        writeChunk(output, chunk, (int) checksum.getValue());
                    }
                }
            } while (!type.equals("IEND"));
            return output.toByteArray();
        } catch (BufferUnderflowException e) {
            throw unreadable(e);
        }
    }

    private static void writeChunk(ByteArrayOutputStream output, byte[] typeAndData, int crc) {
        output.writeBytes(ByteBuffer.allocate(4).putInt(typeAndData.length - 4).array());
        output.writeBytes(typeAndData);
        output.writeBytes(ByteBuffer.allocate(4).putInt(crc).array());
    }

    private static int nextMarker(ByteBuffer input) {
        if (Byte.toUnsignedInt(input.get()) != 0xFF) {
            throw unreadable(null);
        }
        int marker;
        do {
            marker = Byte.toUnsignedInt(input.get());
        } while (marker == 0xFF);
        return marker;
    }

    private static boolean keepsJpegSegment(int marker, byte[] payload) {
        return switch (marker) {
            case 0xE0 -> startsWith(payload, "JFIF\0".getBytes(ISO_8859_1));
            case 0xE2 -> startsWith(payload, "ICC_PROFILE\0".getBytes(ISO_8859_1));
            case 0xEE -> startsWith(payload, "Adobe".getBytes(ISO_8859_1)); // 색 변환 방식
            case 0xFE -> false; // 설명
            default -> marker < 0xE0 || marker > 0xEF;
        };
    }

    /** 압축된 화소를 지나 다음 마커 앞에서 멈춘다. */
    private static void skipScan(ByteBuffer input) {
        while (input.remaining() >= 2) {
            int position = input.position();
            if (Byte.toUnsignedInt(input.get(position)) == 0xFF) {
                int next = Byte.toUnsignedInt(input.get(position + 1));
                boolean restart = next >= 0xD0 && next <= 0xD7;
                if (next != 0 && next != 0xFF && !restart) {
                    return;
                }
            }
            input.position(position + 1);
        }
        input.position(input.limit());
    }

    private static int orientation(ByteBuffer tiff) {
        try {
            tiff.order(tiff.getShort(0) == 0x4949 ? ByteOrder.LITTLE_ENDIAN : ByteOrder.BIG_ENDIAN);
            int directory = tiff.getInt(4);
            int entries = Short.toUnsignedInt(tiff.getShort(directory));
            for (int i = 0; i < entries; i++) {
                int entry = directory + 2 + i * 12;
                if (Short.toUnsignedInt(tiff.getShort(entry)) == ORIENTATION_TAG) {
                    int value = Short.toUnsignedInt(tiff.getShort(entry + 8));
                    return value >= 1 && value <= 8 ? value : UPRIGHT;
                }
            }
        } catch (IndexOutOfBoundsException e) {
            // 깨진 EXIF는 회전 정보가 없는 것으로 본다.
        }
        return UPRIGHT;
    }

    /** 회전 방향 하나만 담은 EXIF. */
    private static byte[] orientationExif(int orientation) {
        return ByteBuffer.allocate(26)
            .putShort((short) 0x4D4D).putShort((short) 42).putInt(8)
            .putShort((short) 1)
            .putShort((short) ORIENTATION_TAG).putShort((short) 3).putInt(1)
            .putShort((short) orientation).putShort((short) 0)
            .putInt(0)
            .array();
    }

    private static boolean startsWith(byte[] bytes, byte[] prefix) {
        return bytes.length >= prefix.length
            && Arrays.equals(bytes, 0, prefix.length, prefix, 0, prefix.length);
    }

    private static LearningException unreadable(Throwable cause) {
        return new LearningException(LearningException.Kind.UNREADABLE_PROBLEM_PHOTO,
            "사진을 읽을 수 없어요. 다른 사진을 올려 주세요.", cause);
    }
}
