INSERT INTO face_consent_versions (version, content_vi, content_en)
SELECT 2,
       content_vi || E'\n\n' || $vi$Ảnh chấm công chỉ tôi và bộ phận Nhân sự được xem. Mỗi ngày hệ thống chỉ giữ ảnh lần chấm đầu và lần cuối, và xóa ảnh sau thời hạn lưu của công ty (mặc định 90 ngày). Giờ chấm công vẫn được giữ lại.$vi$,
       content_en || E'\n\n' || $en$Only Human Resources and I can view my attendance photos. Each day, the system keeps only the photos from the first and last punches and deletes them after the company's retention period (90 days by default). Attendance timestamps are retained.$en$
FROM face_consent_versions
WHERE version = 1;
