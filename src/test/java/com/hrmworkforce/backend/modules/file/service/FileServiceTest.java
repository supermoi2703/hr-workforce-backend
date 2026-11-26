package com.hrmworkforce.backend.modules.file.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.common.security.AuthenticatedUser;
import com.hrmworkforce.backend.infrastructure.storage.ObjectStorage;
import com.hrmworkforce.backend.infrastructure.storage.ObjectStorage.ObjectInfo;
import com.hrmworkforce.backend.infrastructure.storage.ObjectStorage.PresignedUpload;
import com.hrmworkforce.backend.infrastructure.storage.StorageProperties;
import com.hrmworkforce.backend.modules.file.dto.request.CreateUploadUrlRequest;
import com.hrmworkforce.backend.modules.file.entity.StoredFile;
import com.hrmworkforce.backend.modules.file.enums.FilePurpose;
import com.hrmworkforce.backend.modules.file.enums.FileStatus;
import com.hrmworkforce.backend.modules.file.repository.StoredFileRepository;
import com.hrmworkforce.backend.modules.user.constant.PermissionCodes;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class FileServiceTest {

    // 2026-10-19 18:30 UTC = 2026-10-20 01:30 giờ Việt Nam → khóa object phải mang ngày 20.
    private static final Instant NOW = Instant.parse("2026-10-19T18:30:00Z");

    private final StoredFileRepository repository = mock(StoredFileRepository.class);
    private final ObjectStorage storage = mock(ObjectStorage.class);
    private final StorageProperties properties = new StorageProperties(
            true, "http://localhost:9000", null, "us-east-1", "key", "secret", "hrm-files", true,
            Duration.ofMinutes(10), false);
    private FileService service;

    private final UUID ownerId = UUID.randomUUID();
    private final AuthenticatedUser owner = user(ownerId);
    private final FaceEnrollmentPhotoAccess faceAccess = mock(FaceEnrollmentPhotoAccess.class);

    @BeforeEach
    void setUp() {
        service = new FileService(repository, storage, properties, Clock.fixed(NOW, ZoneOffset.UTC),
                mock(CheckinPhotoAccess.class), faceAccess);
        when(repository.save(any(StoredFile.class))).thenAnswer(inv -> {
            StoredFile f = inv.getArgument(0);
            if (f.getId() == null) {
                f.setId(UUID.randomUUID());
            }
            return f;
        });
    }

    @Test
    void storeWritesObjectThenSavesActiveFileWithChecksum() {
        byte[] content = {1, 2, 3};

        var result = service.store(FilePurpose.CHECKIN_PHOTO, content, "image/webp", ownerId);

        ArgumentCaptor<String> key = ArgumentCaptor.forClass(String.class);
        verify(storage).put(key.capture(), eq(content), eq("image/webp"));
        assertThat(key.getValue()).matches("attendance/checkin/2026/10/20/[0-9a-f-]{36}\\.webp");
        assertThat(result.status()).isEqualTo(FileStatus.ACTIVE);
        assertThat(result.sizeBytes()).isEqualTo(3);
        assertThat(result.uploadedAt()).isEqualTo(NOW);

        ArgumentCaptor<StoredFile> saved = ArgumentCaptor.forClass(StoredFile.class);
        verify(repository).save(saved.capture());
        assertThat(saved.getValue().getChecksumSha256())
                .isEqualTo("039058c6f2c0cb492c533b0a4d14ef77cc0f78abccced5287d84a1a2011cfb81");
        assertThat(saved.getValue().getObjectKey()).isEqualTo(key.getValue());
    }

    @Test
    void storeRejectsWrongTypeAndTooLargeWithoutTouchingStorage() {
        assertThatThrownBy(() -> service.store(FilePurpose.CHECKIN_PHOTO, new byte[10], "image/png", ownerId))
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.FILE_TYPE_NOT_ALLOWED);

        byte[] tooLarge = new byte[(int) FilePurpose.CHECKIN_PHOTO.getMaxSizeBytes() + 1];
        assertThatThrownBy(() -> service.store(FilePurpose.CHECKIN_PHOTO, tooLarge, "image/jpeg", ownerId))
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.FILE_TOO_LARGE);

        verify(storage, never()).put(anyString(), any(), anyString());
        verify(repository, never()).save(any());
    }

    @Test
    void contentTypeIsNormalized() {
        service.store(FilePurpose.CHECKIN_PHOTO, new byte[5], "IMAGE/JPEG; charset=binary", ownerId);

        verify(storage).put(anyString(), any(), eq("image/jpeg"));
    }

    @Test
    void createUploadUrlSavesPendingFileOwnedByCaller() {
        when(storage.presignUpload(anyString(), anyString(), anyLong(), any())).thenReturn(new PresignedUpload(
                URI.create("http://localhost:9000/hrm-files/x"), Map.of("content-type", "application/pdf"),
                NOW.plusSeconds(600)));

        var response = service.createUploadUrl(owner, new CreateUploadUrlRequest(
                FilePurpose.LEAVE_ATTACHMENT, "C:\\fakepath\\giay-kham.pdf", "application/pdf", 2048));

        assertThat(response.method()).isEqualTo("PUT");
        assertThat(response.headers()).containsEntry("content-type", "application/pdf");
        ArgumentCaptor<StoredFile> saved = ArgumentCaptor.forClass(StoredFile.class);
        verify(repository).save(saved.capture());
        StoredFile file = saved.getValue();
        assertThat(file.getStatus()).isEqualTo(FileStatus.PENDING);
        assertThat(file.getOwnerUserId()).isEqualTo(ownerId);
        assertThat(file.getOriginalName()).isEqualTo("giay-kham.pdf");
        assertThat(file.getUploadedAt()).isNull();
        verify(storage).presignUpload(eq(file.getObjectKey()), eq("application/pdf"), eq(2048L),
                eq(Duration.ofMinutes(10)));
    }

    @Test
    void createUploadUrlRejectsServerOnlyPurpose() {
        assertThatThrownBy(() -> service.createUploadUrl(owner, new CreateUploadUrlRequest(
                FilePurpose.CHECKIN_PHOTO, "a.webp", "image/webp", 100)))
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.FILE_UPLOAD_NOT_ALLOWED);
    }

    @Test
    void completeUploadActivatesWhenObjectMatchesDeclaredSize() {
        StoredFile file = pendingFile(ownerId, 2048);
        when(repository.findById(file.getId())).thenReturn(Optional.of(file));
        when(storage.head(file.getObjectKey())).thenReturn(Optional.of(new ObjectInfo(2048, "application/pdf")));

        var result = service.completeUpload(owner, file.getId());

        assertThat(result.status()).isEqualTo(FileStatus.ACTIVE);
        assertThat(file.getUploadedAt()).isEqualTo(NOW);
    }

    @Test
    void completeUploadFailsWhenObjectMissingOrSizeDiffers() {
        StoredFile file = pendingFile(ownerId, 2048);
        when(repository.findById(file.getId())).thenReturn(Optional.of(file));

        when(storage.head(file.getObjectKey())).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.completeUpload(owner, file.getId()))
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.FILE_UPLOAD_INCOMPLETE);

        when(storage.head(file.getObjectKey())).thenReturn(Optional.of(new ObjectInfo(10, "application/pdf")));
        assertThatThrownBy(() -> service.completeUpload(owner, file.getId()))
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.FILE_UPLOAD_INCOMPLETE);
        assertThat(file.getStatus()).isEqualTo(FileStatus.PENDING);
    }

    @Test
    void completeUploadByAnotherUserLooksLikeNotFound() {
        StoredFile file = pendingFile(ownerId, 2048);
        when(repository.findById(file.getId())).thenReturn(Optional.of(file));

        assertThatThrownBy(() -> service.completeUpload(user(UUID.randomUUID()), file.getId()))
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.RESOURCE_NOT_FOUND);
    }

    @Test
    void downloadUrlAllowedForOwnerAndReadAllButNotOthers() {
        StoredFile file = pendingFile(ownerId, 100);
        file.setStatus(FileStatus.ACTIVE);
        when(repository.findById(file.getId())).thenReturn(Optional.of(file));
        when(storage.presignDownload(eq(file.getObjectKey()), any())).thenReturn(
                new ObjectStorage.PresignedDownload(URI.create("http://localhost:9000/x"), NOW.plusSeconds(600)));

        assertThat(service.createDownloadUrl(owner, file.getId()).url()).isNotNull();
        AuthenticatedUser hr = new AuthenticatedUser(UUID.randomUUID(), "hr@test.com", Set.of("HR"),
                Set.of(PermissionCodes.FILE_READ_ALL));
        assertThat(service.createDownloadUrl(hr, file.getId()).url()).isNotNull();
        assertThatThrownBy(() -> service.createDownloadUrl(user(UUID.randomUUID()), file.getId()))
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.RESOURCE_NOT_FOUND);
    }

    // F1-1 (rà soát A1 #1): ảnh mẫu khuôn mặt không mở bằng file:read-all, chỉ theo cổng của module khuôn mặt.
    @Test
    void faceEnrollmentPhotoNeedsTheFaceGateEvenWithReadAll() {
        StoredFile file = new StoredFile();
        file.setId(UUID.randomUUID());
        file.setPurpose(FilePurpose.FACE_ENROLLMENT);
        file.setObjectKey("face/enrollment/2026/11/20/" + UUID.randomUUID() + ".webp");
        file.setStatus(FileStatus.ACTIVE);
        file.setOwnerUserId(ownerId);
        when(repository.findById(file.getId())).thenReturn(Optional.of(file));
        when(storage.presignDownload(eq(file.getObjectKey()), any())).thenReturn(
                new ObjectStorage.PresignedDownload(URI.create("http://localhost:9000/x"), NOW.plusSeconds(600)));
        AuthenticatedUser otherOfficeHr = new AuthenticatedUser(UUID.randomUUID(), "hr@test.com", Set.of("HR"),
                Set.of(PermissionCodes.FILE_READ_ALL));
        AuthenticatedUser sameOfficeHr = new AuthenticatedUser(UUID.randomUUID(), "hr2@test.com", Set.of("HR"),
                Set.of(PermissionCodes.FILE_READ_ALL));
        when(faceAccess.canRead(sameOfficeHr, file.getId())).thenReturn(true);

        assertThatThrownBy(() -> service.createDownloadUrl(otherOfficeHr, file.getId()))
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.RESOURCE_NOT_FOUND);
        assertThat(service.createDownloadUrl(sameOfficeHr, file.getId()).url()).isNotNull();
    }

    @Test
    void downloadUrlNotAvailableWhilePending() {
        StoredFile file = pendingFile(ownerId, 100);
        when(repository.findById(file.getId())).thenReturn(Optional.of(file));

        assertThatThrownBy(() -> service.createDownloadUrl(owner, file.getId()))
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.RESOURCE_NOT_FOUND);
    }

    @Test
    void cleanupLeavesFailedPhotoActiveAndContinuesWithTheNextPhoto() {
        StoredFile failed = checkinPhoto();
        StoredFile removed = checkinPhoto();
        var ids = List.of(failed.getId(), removed.getId());
        when(repository.findAllById(ids)).thenReturn(List.of(failed, removed));
        doThrow(new BusinessException(ErrorCode.STORAGE_UNAVAILABLE)).when(storage).delete(failed.getObjectKey());

        assertThat(service.deleteCheckinPhotos(ids)).containsExactly(removed.getId());
        assertThat(failed.getStatus()).isEqualTo(FileStatus.ACTIVE);
        assertThat(removed.getStatus()).isEqualTo(FileStatus.DELETED);
        verify(storage).delete(removed.getObjectKey());
    }

    @Test
    void sanitizeFileNameDropsPathAndControlCharacters() {
        assertThat(FileService.sanitizeFileName("../../etc/pa\nss.pdf")).isEqualTo("pass.pdf");
        assertThat(FileService.sanitizeFileName("C:\\Users\\a\\don.pdf")).isEqualTo("don.pdf");
    }

    // ===== Cho module khác (bảng tin) =====

    @Test
    void findActiveOnlyReturnsAFinishedFileOfThePurpose() {
        StoredFile cover = coverFile(FileStatus.ACTIVE);
        StoredFile unfinished = coverFile(FileStatus.PENDING);
        StoredFile attachment = pendingFile(ownerId, 100);
        attachment.setStatus(FileStatus.ACTIVE);
        for (StoredFile file : new StoredFile[]{cover, unfinished, attachment}) {
            when(repository.findById(file.getId())).thenReturn(Optional.of(file));
        }

        assertThat(service.findActive(cover.getId(), FilePurpose.ANNOUNCEMENT_COVER)).isPresent();
        assertThat(service.findActive(unfinished.getId(), FilePurpose.ANNOUNCEMENT_COVER)).isEmpty(); // chưa tải xong
        assertThat(service.findActive(attachment.getId(), FilePurpose.ANNOUNCEMENT_COVER)).isEmpty(); // sai mục đích
        assertThat(service.findActive(UUID.randomUUID(), FilePurpose.ANNOUNCEMENT_COVER)).isEmpty(); // không tồn tại
    }

    @Test
    void downloadUrlsSignsEachFinishedFileOnceAndSkipsTheRest() {
        StoredFile cover = coverFile(FileStatus.ACTIVE);
        StoredFile unfinished = coverFile(FileStatus.PENDING);
        when(repository.findAllById(any())).thenReturn(java.util.List.of(cover, unfinished));
        when(storage.presignDownload(eq(cover.getObjectKey()), any())).thenReturn(
                new ObjectStorage.PresignedDownload(URI.create("http://localhost:9000/cover"), NOW.plusSeconds(600)));

        assertThat(service.downloadUrls(Set.of(cover.getId(), unfinished.getId())))
                .containsOnlyKeys(cover.getId()).containsEntry(cover.getId(), "http://localhost:9000/cover");
        assertThat(service.downloadUrls(Set.of())).isEmpty();
    }

    @Test
    void downloadUrlsReturnsNothingInsteadOfFailingWhenTheStorageIsDown() {
        StoredFile cover = coverFile(FileStatus.ACTIVE);
        when(repository.findAllById(any())).thenReturn(java.util.List.of(cover));
        when(storage.presignDownload(anyString(), any())).thenThrow(new BusinessException(ErrorCode.STORAGE_UNAVAILABLE));

        assertThat(service.downloadUrls(Set.of(cover.getId()))).isEmpty();
    }

    private static StoredFile coverFile(FileStatus status) {
        StoredFile file = new StoredFile();
        file.setId(UUID.randomUUID());
        file.setPurpose(FilePurpose.ANNOUNCEMENT_COVER);
        file.setObjectKey("announcement/covers/2026/11/12/" + UUID.randomUUID() + ".webp");
        file.setContentType("image/webp");
        file.setSizeBytes(100);
        file.setStatus(status);
        return file;
    }

    private static StoredFile checkinPhoto() {
        StoredFile file = new StoredFile();
        file.setId(UUID.randomUUID());
        file.setPurpose(FilePurpose.CHECKIN_PHOTO);
        file.setObjectKey("attendance/checkin/2026/10/20/" + UUID.randomUUID() + ".webp");
        file.setStatus(FileStatus.ACTIVE);
        return file;
    }

    private static StoredFile pendingFile(UUID owner, long size) {
        StoredFile file = new StoredFile();
        file.setId(UUID.randomUUID());
        file.setPurpose(FilePurpose.LEAVE_ATTACHMENT);
        file.setObjectKey("leave/attachments/2026/10/20/" + UUID.randomUUID() + ".pdf");
        file.setContentType("application/pdf");
        file.setSizeBytes(size);
        file.setStatus(FileStatus.PENDING);
        file.setOwnerUserId(owner);
        return file;
    }

    private static AuthenticatedUser user(UUID id) {
        return new AuthenticatedUser(id, id + "@test.com", Set.of("EMPLOYEE"), Set.of());
    }
}
