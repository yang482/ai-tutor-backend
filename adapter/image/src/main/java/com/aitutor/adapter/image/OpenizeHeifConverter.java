package com.aitutor.adapter.image;

import com.aitutor.context.learning.LearningException;

import openize.heic.decoder.ExifDirectoryType;
import openize.heic.decoder.HeicImage;
import openize.heic.decoder.PixelFormat;
import openize.io.IOFileStream;
import openize.io.IOMode;
import openize.isobmff.BoxType;
import org.springframework.stereotype.Component;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import java.awt.Color;
import java.awt.RenderingHints;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.List;

@Component
public class OpenizeHeifConverter {
    private static final int MAX_SOURCE_PIXELS = 24_000_000;
    private static final int MAX_SOURCE_EDGE = 12_000;
    private static final int MAX_JPEG_EDGE = 2_400;
    private static final int MAX_JPEG_BYTES = 5 * 1024 * 1024;
    private static final int OPENIZE_BUFFER_BYTES = 4_096;
    private static final int EXIF_ORIENTATION_TAG = 0x0112;

    public byte[] convertToJpeg(byte[] heifBytes) {
        try {
            Path input = Files.createTempFile("ai-tutor-heif-", ".heic");
            try {
                writeDecoderInput(input, heifBytes);
                return encodeJpeg(decode(input));
            } finally {
                Files.deleteIfExists(input);
            }
        } catch (IOException e) {
            throw new LearningException(LearningException.Kind.PHOTO_CONVERSION_UNAVAILABLE, "사진 변환을 사용할 수 없어요.", e);
        }
    }

    private void writeDecoderInput(Path input, byte[] heifBytes) throws IOException {
        try {
            Files.write(input, ProblemPhoto.withOpenizeBrand(heifBytes));
        } catch (IllegalArgumentException e) {
            throw unreadablePhoto(e);
        }
        if (heifBytes.length <= OPENIZE_BUFFER_BYTES) {
            // Openize 26.5 can stop scanning boxes when its first buffer reaches EOF.
            // A trailing ISO BMFF free box keeps all original item offsets intact.
            byte[] freeBox = ByteBuffer.allocate(OPENIZE_BUFFER_BYTES)
                .putInt(OPENIZE_BUFFER_BYTES).putInt(0x66726565).array();
            Files.write(input, freeBox, StandardOpenOption.APPEND);
        }
    }

    private BufferedImage decode(Path input) {
        try (var stream = new IOFileStream(input, IOMode.READ)) {
            HeicImage heicImage = HeicImage.load(stream);
            long width = heicImage.getWidth();
            long height = heicImage.getHeight();
            if (width <= 0 || height <= 0 || width > MAX_SOURCE_EDGE || height > MAX_SOURCE_EDGE
                || width * height > MAX_SOURCE_PIXELS) {
                throw new IllegalArgumentException("HEIF image dimensions exceed the conversion limit");
            }

            // Openize already applies the primary item's HEIF rotation and mirroring to its pixel array.
            int orientation = exifOrientation(heicImage);
            int[] pixels = heicImage.getInt32Array(PixelFormat.Argb32);
            var image = new BufferedImage((int) width, (int) height, BufferedImage.TYPE_INT_ARGB);
            image.setRGB(0, 0, (int) width, (int) height, pixels, 0, (int) width);
            return renderForJpeg(image, orientation);
        } catch (RuntimeException e) {
            throw unreadablePhoto(e);
        }
    }

    private int exifOrientation(HeicImage heicImage) {
        var primaryProperties = heicImage.getHeader().getMeta().getiprp().getProperties()
            .getOrDefault(heicImage.getDefaultFrame().getID(), List.of());
        if (primaryProperties.stream()
            .anyMatch(property -> property.type == BoxType.irot || property.type == BoxType.imir)) {
            return 1;
        }
        var exif = heicImage.getExif();
        if (exif == null) {
            return 1;
        }
        Object orientation = exif.getExifRawData(ExifDirectoryType.ExifIfd0Directory, EXIF_ORIENTATION_TAG);
        return orientation instanceof Number value ? value.intValue() : 1;
    }

    private BufferedImage renderForJpeg(BufferedImage image, int orientation) {
        int width = image.getWidth();
        int height = image.getHeight();
        boolean swapsAxes = orientation >= 5 && orientation <= 8;
        int orientedWidth = swapsAxes ? height : width;
        int orientedHeight = swapsAxes ? width : height;
        double scale = Math.min(1.0, (double) MAX_JPEG_EDGE / Math.max(width, height));
        int jpegWidth = Math.max(1, (int) Math.round(orientedWidth * scale));
        int jpegHeight = Math.max(1, (int) Math.round(orientedHeight * scale));
        var jpegImage = new BufferedImage(jpegWidth, jpegHeight, BufferedImage.TYPE_INT_RGB);
        var graphics = jpegImage.createGraphics();
        try {
            graphics.setColor(Color.WHITE);
            graphics.fillRect(0, 0, jpegWidth, jpegHeight);
            graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            graphics.scale((double) jpegWidth / orientedWidth, (double) jpegHeight / orientedHeight);
            graphics.drawImage(image, orientationTransform(orientation, width, height), null);
        } finally {
            graphics.dispose();
        }
        return jpegImage;
    }

    private AffineTransform orientationTransform(int orientation, int width, int height) {
        return switch (orientation) {
            case 2 -> new AffineTransform(-1, 0, 0, 1, width, 0);
            case 3 -> new AffineTransform(-1, 0, 0, -1, width, height);
            case 4 -> new AffineTransform(1, 0, 0, -1, 0, height);
            case 5 -> new AffineTransform(0, 1, 1, 0, 0, 0);
            case 6 -> new AffineTransform(0, 1, -1, 0, height, 0);
            case 7 -> new AffineTransform(0, -1, -1, 0, height, width);
            case 8 -> new AffineTransform(0, -1, 1, 0, 0, width);
            default -> new AffineTransform();
        };
    }

    private byte[] encodeJpeg(BufferedImage jpegImage) throws IOException {
        var jpegWriter = ImageIO.getImageWritersByFormatName("jpeg").next();
        var jpegBytes = new ByteArrayOutputStream();
        try (var output = new MemoryCacheImageOutputStream(jpegBytes)) {
            jpegWriter.setOutput(output);
            var parameters = jpegWriter.getDefaultWriteParam();
            parameters.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
            parameters.setCompressionQuality(0.9f);
            jpegWriter.write(null, new IIOImage(jpegImage, null, null), parameters);
        } finally {
            jpegWriter.dispose();
        }
        if (jpegBytes.size() > MAX_JPEG_BYTES) {
            throw unreadablePhoto(null);
        }
        return jpegBytes.toByteArray();
    }

    private LearningException unreadablePhoto(Throwable cause) {
        return new LearningException(LearningException.Kind.UNREADABLE_PROBLEM_PHOTO,
            "HEIC 또는 HEIF 사진을 읽을 수 없어요. 다른 사진을 올려 주세요.", cause);
    }
}
