package com.aitutor.adapter.storage.local;

import com.aitutor.context.learning.problem.ProblemImageStoragePort;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.util.MimeType;
import org.springframework.util.MimeTypeUtils;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Optional;
import java.util.UUID;

@Component
@ConditionalOnProperty(name = "aitutor.storage.type", havingValue = "local", matchIfMissing = true)
public class LocalProblemImageStorage implements ProblemImageStoragePort {
    private final Path root;

    public LocalProblemImageStorage(@Value("${aitutor.storage.root}") String root) {
        this.root = Path.of(root).toAbsolutePath().normalize();
    }

    @Override
    public String save(Image image) {
        String extension = switch (image.mediaType().toString()) {
            case "image/jpeg" -> ".jpg";
            case "image/png" -> ".png";
            default -> throw new IllegalArgumentException("Unsupported stored image type");
        };
        String key = UUID.randomUUID() + extension;
        try {
            Files.createDirectories(root);
            Path temporary = Files.createTempFile(root, "upload-", ".tmp");
            try {
                Files.write(temporary, image.bytes());
                Files.move(temporary, path(key), StandardCopyOption.ATOMIC_MOVE);
            } finally {
                Files.deleteIfExists(temporary);
            }
            return key;
        } catch (IOException exception) {
            throw new UncheckedIOException("Could not save problem image", exception);
        }
    }

    // save가 저장한 형식에 맞춰 키에 확장자를 붙이므로 확장자로 형식을 정한다.
    private static MimeType mediaType(String key) {
        if (key.endsWith(".jpg")) {
            return MimeTypeUtils.IMAGE_JPEG;
        }
        if (key.endsWith(".png")) {
            return MimeTypeUtils.IMAGE_PNG;
        }
        throw new IllegalArgumentException("Unsupported stored image key");
    }

    @Override
    public Optional<Image> read(String key) {
        try {
            byte[] bytes = Files.readAllBytes(path(key));
            return Optional.of(new Image(mediaType(key), bytes));
        } catch (NoSuchFileException exception) {
            return Optional.empty();
        } catch (IOException exception) {
            throw new UncheckedIOException("Could not read problem image", exception);
        }
    }

    @Override
    public void delete(String key) {
        try {
            Files.deleteIfExists(path(key));
        } catch (IOException exception) {
            throw new UncheckedIOException("Could not delete problem image", exception);
        }
    }

    private Path path(String key) {
        if (!key.matches("[a-f0-9-]{36}\\.(jpg|png)")) {
            throw new IllegalArgumentException("Invalid problem image key");
        }
        return root.resolve(key);
    }
}
