package com.hrmworkforce.backend.modules.ai.policyqa;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class PolicyDocumentLoaderTest {

    private static final String SAMPLE = """
            # Quy định thử

            > Chính sách giả định của công ty cho đồ án.
            > Viết cho nhân viên đọc.
            >
            > **Trạng thái: bản nháp.**

            Mở đầu ngắn.

            ## 1. Giới hạn

            Mỗi tuần tối đa `remote.max_personal_days_per_week` ngày. Xem `leave.md` và `office.md`.

            | Loại | Số ngày |
            |---|---|
            | A | 1 |
            | B | 2 |

            ### 1.1 Ngoại lệ

            Trường hợp khách quan không giới hạn.

            ## 2. Điểm chờ chốt (xóa mục này khi chốt xong)

            - Chưa chốt số ngày.

            ### 2.1 Chi tiết chưa chốt

            Nội dung này cũng bị bỏ.

            ## 3. Chưa áp dụng

            Việc chưa làm.
            """;

    @Test
    void theLeadingNoteBlockAndTheUnsettledSectionsAreLeftOut() {
        List<PolicyChunk> chunks = PolicyDocumentLoader.parse("sample.md", SAMPLE, 1200);

        String all = String.join("\n", chunks.stream().map(PolicyChunk::text).toList());
        assertThat(all).doesNotContain("Chính sách giả định", "bản nháp", "Chưa chốt", "cũng bị bỏ");
        assertThat(chunks).extracting(PolicyChunk::section).containsExactly(
                "Quy định thử",
                "Quy định thử › 1. Giới hạn",
                "Quy định thử › 1. Giới hạn › 1.1 Ngoại lệ",
                "Quy định thử › 3. Chưa áp dụng");
    }

    @Test
    void parameterKeysAreTakenFromBackticksAndFileNamesAreNotKeys() {
        List<PolicyChunk> chunks = PolicyDocumentLoader.parse("sample.md", SAMPLE, 1200);

        assertThat(chunks.get(1).parameterKeys()).containsExactly("remote.max_personal_days_per_week");
        assertThat(chunks.get(0).parameterKeys()).isEmpty();
    }

    @Test
    void aTableIsNeverCutInTheMiddle() {
        List<PolicyChunk> chunks = PolicyDocumentLoader.parse("sample.md", SAMPLE, 60);

        PolicyChunk withTable = chunks.stream().filter(c -> c.text().contains("| Loại")).findFirst().orElseThrow();
        assertThat(withTable.text()).contains("| A | 1 |", "| B | 2 |");
    }

    @Test
    void idsAreUniqueAndNameTheFile() {
        List<PolicyChunk> chunks = PolicyDocumentLoader.parse("sample.md", SAMPLE, 60);

        assertThat(chunks).extracting(PolicyChunk::id).doesNotHaveDuplicates().allMatch(id -> id.startsWith("sample#"));
        assertThat(chunks).extracting(PolicyChunk::file).containsOnly("sample.md");
    }

    @Test
    void theCatalogListsEachDocumentTitleWithItsSectionsWithoutNumbering() {
        PolicyChunk catalog = PolicyDocumentLoader.catalog(PolicyDocumentLoader.parse("sample.md", SAMPLE, 1200));

        assertThat(catalog.file()).isEqualTo(PolicyDocumentLoader.CATALOG_FILE);
        assertThat(catalog.id()).isEqualTo("catalog#1");
        assertThat(catalog.text()).contains("**Quy định thử**: Giới hạn; Chưa áp dụng")
                .doesNotContain("Điểm chờ chốt", "1.1 Ngoại lệ");
    }

    @Test
    void sectionHelpersDropTheDocumentTitleForKeywordsAndGroupPartsOfALongSection() {
        List<PolicyChunk> chunks = PolicyDocumentLoader.parse("sample.md", SAMPLE, 1200);

        assertThat(chunks.get(0).keywordText()).startsWith("Quy định thử\n");
        assertThat(chunks.get(1).keywordText()).startsWith("1. Giới hạn\n");
        assertThat(chunks.get(0).topSection()).isEmpty();
        assertThat(chunks.get(2).topSection()).isEqualTo(chunks.get(1).topSection())
                .isEqualTo("Quy định thử › 1. Giới hạn");
    }

    @Test
    void theRealPolicyDocumentsLoadWithoutTeamNotesOrUnsettledSections() {
        List<PolicyChunk> chunks = new PolicyDocumentLoader(
                new PolicyQaProperties(true, null, null, null, null, null, null, null, null, null, null, null, null)).load();

        assertThat(chunks.stream().map(PolicyChunk::file).distinct().toList()).containsExactlyInAnyOrder(
                "approval.md", "attendance.md", "benefits.md", "business-travel.md", "code-of-conduct.md",
                "confidentiality.md", "flexible-hours.md", "it-assets.md", "it-security.md", "leave.md",
                "onboarding-offboarding.md", "payroll-formula.md", "payroll.md", "remote-work.md", "skill.md",
                PolicyDocumentLoader.CATALOG_FILE);
        assertThat(chunks).extracting(PolicyChunk::id).doesNotHaveDuplicates();
        assertThat(chunks).noneMatch(c -> c.section().contains("Điểm chờ chốt") || c.section().contains("Cần đối chiếu"));
        assertThat(chunks).noneMatch(c -> c.text().contains("Chính sách giả định của công ty cho đồ án"));
        assertThat(chunks).hasSizeBetween(60, 400);
    }

    /** Giá trị hiện hành chỉ được lấy khi đoạn tìm được ghi tên tham số: thiếu tên thì HR đổi mà trợ lý không biết. */
    @Test
    void everyAllowedParameterIsNamedInSomeDocument() {
        List<String> named = new PolicyDocumentLoader(
                new PolicyQaProperties(true, null, null, null, null, null, null, null, null, null, null, null, null))
                .load().stream().flatMap(chunk -> chunk.parameterKeys().stream()).toList();

        assertThat(named).containsAll(PolicyParameterWhitelist.keys());
    }
}
