package com.aitutor.adapter.image;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.io.ByteArrayInputStream;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;

class HeifConversionTest {
    @ParameterizedTest
    @ValueSource(strings = {"rotated.heic", "exif-oriented.heic"})
    void appliesOrientationToJpegPixels(String filename) throws Exception {
        var converter = new OpenizeHeifConverter();
        // Each source stores red and blue side by side and describes a clockwise turn in its metadata.
        try (var heic = Objects.requireNonNull(getClass().getResourceAsStream("/photos/" + filename))) {
            byte[] jpeg = converter.convertToJpeg(heic.readAllBytes());
            assertThat(jpeg).startsWith((byte) 0xff, (byte) 0xd8, (byte) 0xff);
            var portrait = ImageIO.read(new ByteArrayInputStream(jpeg));
            assertThat(portrait.getWidth()).isEqualTo(64);
            assertThat(portrait.getHeight()).isEqualTo(128);
            var top = new Color(portrait.getRGB(32, 32));
            var bottom = new Color(portrait.getRGB(32, 96));
            assertThat(top.getRed()).isGreaterThan(top.getBlue());
            assertThat(bottom.getBlue()).isGreaterThan(bottom.getRed());
        }
    }
}
