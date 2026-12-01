package com.hrmworkforce.backend.infrastructure.storage;

import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;

/*
 Thao tác mức thấp trên kho object: chỉ biết khóa object và byte, không biết nghiệp vụ.
 Nghiệp vụ (loại file, chủ sở hữu, quyền xem) nằm ở module file; module khác gọi FileService,
 không gọi thẳng interface này.
 Lỗi kết nối tới kho → BusinessException(STORAGE_UNAVAILABLE).
 */
public interface ObjectStorage {

    // Tải nội dung lên từ phía server (ví dụ ảnh chấm công đã được backend xử lý).
    void put(String key, byte[] content, String contentType);

    /*
     URL để trình duyệt tự PUT file lên kho, không đi qua backend.
     Content-Type và Content-Length được ký vào URL: trình duyệt gửi khác đi thì kho từ chối.
     */
    PresignedUpload presignUpload(String key, String contentType, long contentLength, Duration ttl);

    // URL để trình duyệt tải (hoặc hiển thị) file trong thời hạn ngắn.
    PresignedDownload presignDownload(String key, Duration ttl);

    /*
     Như trên, kho trả thêm header Content-Disposition đã ký trong URL: tên file khi lưu, mở xem (inline) hay tải xuống
     (attachment). Kho không hỗ trợ thì bỏ qua và dùng mặc định.
     */
    default PresignedDownload presignDownload(String key, Duration ttl, String contentDisposition) {
        return presignDownload(key, ttl);
    }

    // Thông tin object nếu có; rỗng nếu chưa tồn tại (vd trình duyệt chưa tải lên xong).
    Optional<ObjectInfo> head(String key);

    void delete(String key);

    // headers: header trình duyệt BẮT BUỘC gửi kèm khi PUT (đã được ký), không gồm host.
    record PresignedUpload(URI url, Map<String, String> headers, Instant expiresAt) {
    }

    record PresignedDownload(URI url, Instant expiresAt) {
    }

    record ObjectInfo(long sizeBytes, String contentType) {
    }
}
