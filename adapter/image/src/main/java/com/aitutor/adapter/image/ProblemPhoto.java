package com.aitutor.adapter.image;

import com.aitutor.context.learning.LearningException;
import org.springframework.util.MimeType;
import org.springframework.util.MimeTypeUtils;

import java.nio.ByteBuffer;

final class ProblemPhoto {
    static final MimeType IMAGE_HEIF = new MimeType("image", "heif");

    private ProblemPhoto() { }

    static MimeType mediaType(byte[] bytes) {
        if (startsWith(bytes, 0xff, 0xd8, 0xff)) {
            return MimeTypeUtils.IMAGE_JPEG;
        }
        if (startsWith(bytes, 0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a)) {
            return MimeTypeUtils.IMAGE_PNG;
        }
        if (isHeif(bytes)) {
            return IMAGE_HEIF;
        }
        throw new LearningException(LearningException.Kind.UNSUPPORTED_PROBLEM_PHOTO,
            "JPEG, PNG, HEIC 또는 HEIF 사진을 올려 주세요.");
    }

    private static boolean isHeif(byte[] bytes) {
        return heifMajorBrandOffset(bytes) >= 0;
    }

    // Openize 26.5 gates decoding on the heic brand, even for HEVC images in other HEIF profiles.
    static byte[] withOpenizeBrand(byte[] bytes) {
        int majorBrandOffset = heifMajorBrandOffset(bytes);
        if (majorBrandOffset < 0) {
            throw new IllegalArgumentException("Invalid HEIF file type box");
        }
        if (ByteBuffer.wrap(bytes).getInt(majorBrandOffset) == 0x68656963) {
            return bytes;
        }
        byte[] decoderBytes = bytes.clone();
        ByteBuffer.wrap(decoderBytes).putInt(majorBrandOffset, 0x68656963);
        return decoderBytes;
    }

    private static int heifMajorBrandOffset(byte[] bytes) {
        if (bytes.length < 16) {
            return -1;
        }
        var fileTypeBox = ByteBuffer.wrap(bytes);
        long boxSize = Integer.toUnsignedLong(fileTypeBox.getInt());
        if (fileTypeBox.getInt() != 0x66747970) { // ftyp
            return -1;
        }
        if (boxSize == 1) {
            boxSize = fileTypeBox.getLong();
        }
        int brandOffset = fileTypeBox.position();
        if (boxSize < brandOffset + 8 || boxSize > bytes.length || (boxSize - brandOffset) % 4 != 0) {
            return -1;
        }
        boolean heif = false;
        for (int offset = brandOffset; offset < boxSize; offset += 4) {
            if (offset == brandOffset + 4) {
                continue; // The minor version is between the major and compatible brands.
            }
            switch (fileTypeBox.getInt(offset)) {
                case 0x61766966, 0x61766973 -> { return -1; } // avif, avis
                case 0x68656963, 0x68656978, 0x6865696d, 0x68656973, // heic, heix, heim, heis
                     0x68657663, 0x68657678, 0x6865766d, 0x68657673, // hevc, hevx, hevm, hevs
                     0x6d696631, 0x6d736631 -> heif = true; // mif1, msf1
                default -> { }
            }
        }
        return heif ? brandOffset : -1;
    }

    private static boolean startsWith(byte[] bytes, int... signature) {
        if (bytes.length < signature.length) return false;
        for (int i = 0; i < signature.length; i++) {
            if (Byte.toUnsignedInt(bytes[i]) != signature[i]) return false;
        }
        return true;
    }
}
