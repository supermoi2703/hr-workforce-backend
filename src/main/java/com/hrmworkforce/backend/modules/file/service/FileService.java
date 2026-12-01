package com.hrmworkforce.backend.modules.file.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.common.security.AuthenticatedUser;
import com.hrmworkforce.backend.infrastructure.storage.ObjectStorage;
import com.hrmworkforce.backend.infrastructure.storage.StorageProperties;
import com.hrmworkforce.backend.modules.file.dto.request.CreateUploadUrlRequest;
import com.hrmworkforce.backend.modules.file.dto.response.DownloadUrlResponse;
import com.hrmworkforce.backend.modules.file.dto.response.StoredFileResponse;
import com.hrmworkforce.backend.modules.file.dto.response.UploadUrlResponse;
import com.hrmworkforce.backend.modules.file.entity.StoredFile;
import com.hrmworkforce.backend.modules.file.enums.FilePurpose;
import com.hrmworkforce.backend.modules.file.enums.FileStatus;
import com.hrmworkforce.backend.modules.file.repository.StoredFileRepository;
import com.hrmworkforce.backend.modules.user.constant.PermissionCodes;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/*
 Service public của module file. Module khác (chấm công, đơn từ...) gọi service này, không gọi
 ObjectStorage hay StoredFileRepository.
 Ảnh chấm công kiểm quyền qua CheckinPhotoAccess. Các loại file còn lại dùng quyền chủ file hoặc file:read-all;
 trả 404 khi thiếu quyền để không lộ file tồn tại.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class FileService {

    // Ngày trong khóa object tính theo giờ Việt Nam để dễ tra trên kho.
    static final ZoneId KEY_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final DateTimeFormatter KEY_DATE = DateTimeFormatter.ofPattern("yyyy/MM/dd");
    private static final String UPLOAD_METHOD = "PUT";

    private final StoredFileRepository repository;
    private final ObjectStorage objectStorage;
    private final StorageProperties storageProperties;
    private final Clock clock;
    private final CheckinPhotoAccess checkinPhotoAccess;
    private final FaceEnrollmentPhotoAccess faceEnrollmentPhotoAccess;

    /*
     Backend tự ghi file (vd ảnh chấm công). File ở trạng thái ACTIVE ngay.
     Ghi object trước rồi mới lưu metadata: kho lỗi → không có dòng rác trong DB. Nếu transaction của nơi gọi
     rollback sau đó thì object bị mồ côi trên kho (chấp nhận; job dọn dẹp xử lý sau).

     @param ownerUserId tài khoản sở hữu file (vd nhân viên trong ảnh chấm công); có thể null
     */
    @Transactional
    public StoredFileResponse store(FilePurpose purpose, byte[] content, String contentType, UUID ownerUserId) {
        String type = normalizeContentType(contentType);
        validate(purpose, type, content.length);

        String key = buildObjectKey(purpose, type);
        objectStorage.put(key, content, type);

        StoredFile file = new StoredFile();
        file.setPurpose(purpose);
        file.setObjectKey(key);
        file.setContentType(type);
        file.setSizeBytes(content.length);
        file.setChecksumSha256(sha256Hex(content));
        file.setStatus(FileStatus.ACTIVE);
        file.setOwnerUserId(ownerUserId);
        file.setUploadedAt(clock.instant());
        return StoredFileResponse.from(repository.save(file));
    }

    // Bước 1 của luồng trình duyệt tự tải lên: tạo dòng PENDING và trả presigned URL.
    @Transactional
    public UploadUrlResponse createUploadUrl(AuthenticatedUser currentUser, CreateUploadUrlRequest request) {
        FilePurpose purpose = request.purpose();
        if (!purpose.isClientUpload()) {
            throw new BusinessException(ErrorCode.FILE_UPLOAD_NOT_ALLOWED);
        }
        String type = normalizeContentType(request.contentType());
        validate(purpose, type, request.sizeBytes());

        String key = buildObjectKey(purpose, type);
        var presigned = objectStorage.presignUpload(key, type, request.sizeBytes(), storageProperties.presignTtl());

        StoredFile file = new StoredFile();
        file.setPurpose(purpose);
        file.setObjectKey(key);
        file.setOriginalName(sanitizeFileName(request.fileName()));
        file.setContentType(type);
        file.setSizeBytes(request.sizeBytes());
        file.setStatus(FileStatus.PENDING);
        file.setOwnerUserId(currentUser.userId());
        StoredFile saved = repository.save(file);

        return new UploadUrlResponse(saved.getId(), presigned.url(), UPLOAD_METHOD, presigned.headers(),
                presigned.expiresAt());
    }

    /*
     Bước 2: trình duyệt báo đã PUT xong. Kiểm tra object có thật trên kho và đúng dung lượng rồi chuyển ACTIVE.
     Gọi lại khi đã ACTIVE thì trả kết quả cũ (idempotent).
     */
    @Transactional
    public StoredFileResponse completeUpload(AuthenticatedUser currentUser, UUID fileId) {
        StoredFile file = repository.findById(fileId)
                .filter(f -> f.isOwnedBy(currentUser.userId()))
                .orElseThrow(FileService::notFound);
        if (file.getPurpose() == FilePurpose.CHECKIN_PHOTO) {
            requireCheckinPhotoAccess(currentUser, file);
        }
        if (file.getStatus() == FileStatus.ACTIVE) {
            return StoredFileResponse.from(file);
        }
        if (file.getStatus() != FileStatus.PENDING) {
            throw notFound();
        }
        var info = objectStorage.head(file.getObjectKey())
                .orElseThrow(() -> new BusinessException(ErrorCode.FILE_UPLOAD_INCOMPLETE));
        if (info.sizeBytes() != file.getSizeBytes()) {
            throw new BusinessException(ErrorCode.FILE_UPLOAD_INCOMPLETE);
        }
        file.setStatus(FileStatus.ACTIVE);
        file.setUploadedAt(clock.instant());
        return StoredFileResponse.from(file);
    }

    @Transactional(readOnly = true)
    public StoredFileResponse get(AuthenticatedUser currentUser, UUID fileId) {
        return StoredFileResponse.from(findReadable(currentUser, fileId));
    }

    // URL đọc file có hạn ngắn. Chỉ file ACTIVE.
    @Transactional(readOnly = true)
    public DownloadUrlResponse createDownloadUrl(AuthenticatedUser currentUser, UUID fileId) {
        StoredFile file = findReadable(currentUser, fileId);
        if (file.getStatus() != FileStatus.ACTIVE) {
            throw notFound();
        }
        var presigned = objectStorage.presignDownload(file.getObjectKey(), storageProperties.presignTtl());
        return new DownloadUrlResponse(presigned.url(), presigned.expiresAt());
    }

    /*
     Dành cho module khác (vd bảng tin): file đã tải xong (ACTIVE) và đúng mục đích. Không kiểm tra quyền xem: module
     gọi tự kiểm tra (vd người đăng phải là chủ file) và chỉ được đưa file vào dữ liệu của mình sau khi kiểm tra.
     */
    @Transactional(readOnly = true)
    public Optional<StoredFileResponse> findActive(UUID fileId, FilePurpose purpose) {
        return repository.findById(fileId)
                .filter(f -> f.getPurpose() == purpose && f.getStatus() == FileStatus.ACTIVE)
                .map(StoredFileResponse::from);
    }

    // Xóa object trước để lỗi kho vẫn giữ được tham chiếu cho lần dọn sau. S3 cho phép xóa lại cùng khóa.
    @Transactional
    public Set<UUID> deleteCheckinPhotos(Collection<UUID> fileIds) {
        Set<UUID> deleted = new HashSet<>();
        int failed = 0;
        for (StoredFile file : repository.findAllById(fileIds)) {
            if (file.getPurpose() != FilePurpose.CHECKIN_PHOTO) {
                continue;
            }
            try {
                objectStorage.delete(file.getObjectKey());
            } catch (BusinessException ex) {
                if (ex.getErrorCode() != ErrorCode.STORAGE_UNAVAILABLE) {
                    throw ex;
                }
                failed++;
                continue;
            }
            file.setStatus(FileStatus.DELETED);
            deleted.add(file.getId());
        }
        if (failed > 0) {
            log.warn("Could not delete {} attendance photos from storage. Will retry on the next cleanup run.", failed);
        }
        return deleted;
    }

    /*
     Dành cho module khác: ký link xem (có hạn) cho nhiều file một lần. KHÔNG kiểm tra quyền xem: module gọi chỉ truyền
     file của dữ liệu mà người xem đã được phép xem (vd ảnh bìa của bài người đó đọc được).
     Kho chưa cấu hình hoặc lỗi thì trả tập rỗng và ghi log, không ném lỗi: trang của module gọi vẫn mở, chỉ thiếu ảnh.
     File không ACTIVE bị bỏ qua.
     */
    @Transactional(readOnly = true)
    public Map<UUID, String> downloadUrls(Collection<UUID> fileIds) {
        return sign(fileIds, false);
    }

    /*
     Như downloadUrls, link kèm tên file gốc khi lưu: ảnh và PDF mở xem trong trình duyệt (inline), loại khác tải
     xuống (attachment). Dùng cho file người dùng tải lên có tên, vd đính kèm task.
     */
    @Transactional(readOnly = true)
    public Map<UUID, String> namedDownloadUrls(Collection<UUID> fileIds) {
        return sign(fileIds, true);
    }

    /*
     Module khác bỏ file của mình (vd gỡ đính kèm task). Chỉ file đúng mục đích. Kho lỗi vẫn đánh dấu DELETED để file
     không còn dùng được; object còn trên kho thành mồ côi cho job dọn (mục 6 README).
     */
    @Transactional
    public void discard(UUID fileId, FilePurpose purpose) {
        StoredFile file = repository.findById(fileId).filter(f -> f.getPurpose() == purpose).orElse(null);
        if (file == null || file.getStatus() == FileStatus.DELETED) {
            return;
        }
        try {
            objectStorage.delete(file.getObjectKey());
        } catch (BusinessException ex) {
            if (ex.getErrorCode() != ErrorCode.STORAGE_UNAVAILABLE) {
                throw ex;
            }
            log.warn("Could not delete file {} from storage, left for cleanup", file.getId());
        }
        file.setStatus(FileStatus.DELETED);
    }

    private Map<UUID, String> sign(Collection<UUID> fileIds, boolean named) {
        if (fileIds == null || fileIds.isEmpty()) {
            return Map.of();
        }
        Map<UUID, String> urls = new HashMap<>();
        for (StoredFile file : repository.findAllById(new HashSet<>(fileIds))) {
            if (file.getStatus() != FileStatus.ACTIVE || file.getPurpose() == FilePurpose.CHECKIN_PHOTO) {
                continue;
            }
            try {
                var presigned = named
                        ? objectStorage.presignDownload(file.getObjectKey(), storageProperties.presignTtl(),
                                contentDisposition(file.getOriginalName(), file.getContentType()))
                        : objectStorage.presignDownload(file.getObjectKey(), storageProperties.presignTtl());
                urls.put(file.getId(), presigned.url().toString());
            } catch (RuntimeException ex) {
                log.warn("Cannot sign a download url for file {}: {}", file.getId(), ex.getMessage());
                return Map.of();
            }
        }
        return urls;
    }

    /*
     inline với ảnh và PDF (xem ngay trên trình duyệt), attachment với loại khác. Tên theo RFC 6266: filename là bản
     ASCII dự phòng, filename* giữ đủ tiếng Việt.
     */
    static String contentDisposition(String originalName, String contentType) {
        boolean inline = contentType != null && (contentType.startsWith("image/") || contentType.equals("application/pdf"));
        String kind = inline ? "inline" : "attachment";
        if (originalName == null || originalName.isBlank()) {
            return kind;
        }
        String ascii = originalName.replaceAll("[^\\x20-\\x7E]|[\"\\\\]", "_");
        String encoded = URLEncoder.encode(originalName, StandardCharsets.UTF_8).replace("+", "%20");
        return kind + "; filename=\"" + ascii + "\"; filename*=UTF-8''" + encoded;
    }

    private StoredFile findReadable(AuthenticatedUser currentUser, UUID fileId) {
        StoredFile file = repository.findById(fileId).orElseThrow(FileService::notFound);
        if (file.getPurpose() == FilePurpose.CHECKIN_PHOTO) {
            requireCheckinPhotoAccess(currentUser, file);
        } else if (file.getPurpose() == FilePurpose.FACE_ENROLLMENT) {
            if (file.getStatus() == FileStatus.DELETED || !file.isOwnedBy(currentUser.userId())
                    && !faceEnrollmentPhotoAccess.canRead(currentUser, file.getId())) {
                throw notFound();
            }
        } else if (!file.isOwnedBy(currentUser.userId()) && !currentUser.hasPermission(PermissionCodes.FILE_READ_ALL)) {
            throw notFound();
        }
        return file;
    }

    private void requireCheckinPhotoAccess(AuthenticatedUser currentUser, StoredFile file) {
        if (file.getStatus() == FileStatus.DELETED) {
            throw notFound();
        }
        if (!checkinPhotoAccess.canRead(currentUser, file.getId())) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
    }

    private static void validate(FilePurpose purpose, String contentType, long sizeBytes) {
        if (!purpose.allows(contentType)) {
            throw new BusinessException(ErrorCode.FILE_TYPE_NOT_ALLOWED);
        }
        if (sizeBytes <= 0 || sizeBytes > purpose.getMaxSizeBytes()) {
            throw new BusinessException(ErrorCode.FILE_TOO_LARGE);
        }
    }

    // <prefix>/yyyy/MM/dd/<uuid>.<ext>: không chứa tên người hay tên file gốc.
    String buildObjectKey(FilePurpose purpose, String contentType) {
        String date = LocalDate.ofInstant(clock.instant(), KEY_ZONE).format(KEY_DATE);
        return purpose.getKeyPrefix() + "/" + date + "/" + UUID.randomUUID() + "."
                + FilePurpose.extensionOf(contentType);
    }

    // "IMAGE/JPEG; charset=..." → "image/jpeg".
    static String normalizeContentType(String contentType) {
        if (contentType == null) {
            return null;
        }
        int semicolon = contentType.indexOf(';');
        String type = semicolon >= 0 ? contentType.substring(0, semicolon) : contentType;
        return type.trim().toLowerCase(Locale.ROOT);
    }

    // Bỏ đường dẫn và ký tự điều khiển, cắt còn 255 ký tự.
    static String sanitizeFileName(String fileName) {
        String name = fileName.replace('\\', '/');
        name = name.substring(name.lastIndexOf('/') + 1);
        name = name.replaceAll("\\p{Cntrl}", "").trim();
        return name.length() > 255 ? name.substring(0, 255) : name;
    }

    private static String sha256Hex(byte[] content) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 is not available", ex);
        }
    }

    private static BusinessException notFound() {
        return new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "File not found");
    }
}
