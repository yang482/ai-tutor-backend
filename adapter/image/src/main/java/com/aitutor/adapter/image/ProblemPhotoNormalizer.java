package com.aitutor.adapter.image;

import com.aitutor.context.learning.problem.ProblemImageStoragePort.Image;
import com.aitutor.context.learning.problem.ProblemPhotoNormalizerPort;
import org.springframework.stereotype.Component;
import org.springframework.util.MimeTypeUtils;

@Component
class ProblemPhotoNormalizer implements ProblemPhotoNormalizerPort {
    private final OpenizeHeifConverter heifConverter;

    ProblemPhotoNormalizer(OpenizeHeifConverter heifConverter) {
        this.heifConverter = heifConverter;
    }

    @Override
    public Image normalize(byte[] photo) {
        var mediaType = ProblemPhoto.mediaType(photo);
        if (ProblemPhoto.IMAGE_HEIF.equals(mediaType)) {
            return new Image(MimeTypeUtils.IMAGE_JPEG, heifConverter.convertToJpeg(photo));
        }
        return new Image(mediaType, MimeTypeUtils.IMAGE_JPEG.equals(mediaType)
            ? PhotoMetadata.stripJpeg(photo) : PhotoMetadata.stripPng(photo));
    }
}
