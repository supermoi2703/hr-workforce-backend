package com.hrmworkforce.backend.modules.face.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;

// Đọc ảnh từ request multipart (controller của face và attendance dùng chung).
public final class FaceImages {

    private FaceImages() {
    }

    public static byte[] bytesOf(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new BusinessException(ErrorCode.FACE_IMAGE_INVALID, "Empty image");
        }
        try {
            return file.getBytes();
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }

    public static List<byte[]> bytesOf(List<MultipartFile> files) {
        return files.stream().map(FaceImages::bytesOf).toList();
    }
}
