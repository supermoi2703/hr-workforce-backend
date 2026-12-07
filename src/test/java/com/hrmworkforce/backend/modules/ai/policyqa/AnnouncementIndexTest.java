package com.hrmworkforce.backend.modules.ai.policyqa;

import com.hrmworkforce.backend.modules.ai.llm.DisabledGateways;
import com.hrmworkforce.backend.modules.ai.policyqa.AnnouncementIndex.NewsResult;
import com.hrmworkforce.backend.modules.announcement.dto.AnnouncementDtos.SearchableAnnouncement;
import com.hrmworkforce.backend.modules.announcement.service.AnnouncementService;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Tìm bài bảng tin chỉ bằng từ khóa (không embedding), để thấy đúng phần hệ thống tự hiểu được câu hỏi. */
class AnnouncementIndexTest {

    private static final String PARTY = "Tiệc tất niên 2026";
    private static final String TRIP = "Du lịch hè 2026";
    private static final String HEALTH = "Khám sức khỏe định kỳ";

    private final Clock clock = Clock.fixed(Instant.parse("2026-12-07T03:00:00Z"), ZoneOffset.UTC);
    private final PolicyQaProperties properties =
            new PolicyQaProperties(true, null, null, null, null, null, null, null, null, null, null, null, null);

    private final List<SearchableAnnouncement> posts = new ArrayList<>(List.of(
            post(PARTY, "Công ty tổ chức tất niên lúc 18h ngày 25/12/2026 tại khách sạn Daewoo.", "Sự kiện",
                    "2026-12-01"),
            post(TRIP, "Cả công ty đi Cửa Lò từ ngày 12/06/2026 đến 14/06/2026.", "Sự kiện", "2026-05-20"),
            post(HEALTH, "Khám sức khỏe tại bệnh viện Hồng Ngọc ngày 15/11/2026.", "Sức khỏe", "2026-11-01")));

    private static SearchableAnnouncement post(String title, String content, String category, String day) {
        return new SearchableAnnouncement(UUID.randomUUID(), title, content, category, null,
                Instant.parse(day + "T02:00:00Z"));
    }

    private NewsResult search(String question) {
        AnnouncementService service = mock(AnnouncementService.class);
        when(service.searchableForCurrentUser(any(), anyInt())).thenReturn(posts);
        return new AnnouncementIndex(service, new DisabledGateways.Embedding(), properties, clock)
                .search(question, question, null);
    }

    private static List<String> titles(NewsResult result) {
        return result.chunks().stream()
                .map(n -> n.chunk().section().substring(AnnouncementIndex.SECTION_PREFIX.length())).toList();
    }

    private String first(String question) {
        return titles(search(question)).stream().findFirst().orElse("(none)");
    }

    @Test
    void wordsAboutTimeDoNotHideThePost() {
        assertThat(first("lịch tất niên cuối năm nay")).isEqualTo(PARTY);
        assertThat(first("lịch tất niên 2026")).isEqualTo(PARTY);
        assertThat(first("lich tat nien")).isEqualTo(PARTY);
    }

    @Test
    void theUsualSynonymsFindTheSamePost() {
        assertThat(first("tiệc cuối năm tổ chức ở đâu")).isEqualTo(PARTY);
        assertThat(first("year end party ở đâu")).isEqualTo(PARTY);
        assertThat(first("bao giờ công ty đi team building")).isEqualTo(TRIP);
        assertThat(first("health check ở đâu")).isEqualTo(HEALTH);
    }

    @Test
    void askingForNewsAboutATopicSearchesTheTopic() {
        NewsResult result = search("có thông báo mới về tất niên không");

        assertThat(result.listing()).isFalse();
        assertThat(titles(result)).first().isEqualTo(PARTY);
        assertThat(search("chính sách nghỉ phép có gì mới").listing()).isFalse();
    }

    @Test
    void askingWhatIsNewListsTheNewestPosts() {
        NewsResult result = search("Có thông báo gì mới không?");

        assertThat(result.listing()).isTrue();
        assertThat(titles(result)).containsExactly(PARTY, HEALTH, TRIP);
        assertThat(result.incomplete()).isFalse();
    }

    @Test
    void aListQuestionFiltersByCategoryAndPeriod() {
        assertThat(titles(search("sắp tới có sự kiện gì"))).containsExactly(PARTY, TRIP);
        assertThat(titles(search("tháng 6 công ty có sự kiện gì"))).containsExactly(TRIP);
        assertThat(titles(search("năm ngoái có những hoạt động nào"))).isEmpty();
    }

    @Test
    void aListThatDoesNotFitSaysSo() {
        for (int i = 0; i < AnnouncementIndex.MAX_LISTED; i++) {
            posts.add(post("Giải bóng đá " + i, "Đá bóng chiều thứ Sáu.", "Sự kiện", "2026-10-01"));
        }

        NewsResult result = search("sắp tới có sự kiện gì");

        assertThat(result.chunks()).hasSize(AnnouncementIndex.MAX_LISTED);
        assertThat(result.incomplete()).isTrue();
    }

    @Test
    void theOtherWaysOfAskingToSeeTheBoardListIt() {
        for (String question : List.of("trên bảng tin có những gì", "có những bài đăng nào", "cho tôi xem thông báo",
                "liệt kê các thông báo", "tóm tắt bảng tin", "bảng tin", "thông báo gần nhất",
                "what is on the bulletin board")) {
            NewsResult result = search(question);

            assertThat(result.boardOnly()).as(question).isTrue();
            assertThat(titles(result)).as(question).containsExactly(PARTY, HEALTH, TRIP);
        }
        assertThat(titles(search("tháng này có gì"))).containsExactly(PARTY);
        assertThat(titles(search("sắp tới có gì vui"))).containsExactly(PARTY, HEALTH, TRIP);
        assertThat(titles(search("có lịch gì sắp tới"))).containsExactly(PARTY, HEALTH, TRIP);
    }

    @Test
    void askingWhatTheAssistantDoesShowsThePostsAndStaysOnTheBoardWhenItIsNamed() {
        NewsResult aboutBoard = search("tôi hỏi gì được về bảng tin");
        assertThat(titles(aboutBoard)).containsExactly(PARTY, HEALTH, TRIP);
        assertThat(aboutBoard.boardOnly()).isTrue();

        for (String question : List.of("bạn giúp được gì", "bạn là ai", "xin chào", "tôi hỏi được gì")) {
            NewsResult general = search(question);

            assertThat(titles(general)).as(question).containsExactly(PARTY, HEALTH, TRIP);
            assertThat(general.boardOnly()).as(question).isFalse();
        }
    }

    @Test
    void aQuestionWithATopicIsStillASearch() {
        for (String question : List.of("tôi muốn hỏi gì đó về tất niên", "thông báo về tất niên", "chào mừng tất niên")) {
            NewsResult result = search(question);

            assertThat(result.listing()).as(question).isFalse();
            assertThat(titles(result)).as(question).first().isEqualTo(PARTY);
        }
    }

    @Test
    void aQuestionAboutNothingPostedFindsNothing() {
        assertThat(search("xyzzy quantum banana pudding").chunks()).isEmpty();
    }
}
