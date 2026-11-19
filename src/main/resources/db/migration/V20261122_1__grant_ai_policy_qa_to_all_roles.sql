-- Mở trợ lý hỏi đáp chính sách (AI-2) cho MANAGER và EMPLOYEE sau khi qua cổng đánh giá ngày 18/11/2026
-- (docs/ai-eval/policy-qa.md mục 5). Quyền chỉ mở chức năng: trợ lý chỉ trả lời từ tài liệu chính sách và các tham số
-- trong danh sách trắng, không đọc dữ liệu của ai. Muốn đóng lại: migration mới xóa hai dòng này, hoặc tắt
-- app.ai.policy-qa.enabled.
INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id
FROM roles r
         JOIN permissions p ON p.code = 'ai:policy-qa'
WHERE r.code IN ('MANAGER', 'EMPLOYEE')
  AND NOT EXISTS (SELECT 1 FROM role_permissions rp WHERE rp.role_id = r.id AND rp.permission_id = p.id);
