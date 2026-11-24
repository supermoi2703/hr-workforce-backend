package com.hrmworkforce.backend.modules.kpi.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.common.security.CurrentUserProvider;
import com.hrmworkforce.backend.modules.employee.dto.EmployeeSummary;
import com.hrmworkforce.backend.modules.kpi.dto.KpiDtos.MyRatings;
import com.hrmworkforce.backend.modules.kpi.dto.KpiDtos.ProjectRatings;
import com.hrmworkforce.backend.modules.kpi.dto.KpiDtos.RatingRequest;
import com.hrmworkforce.backend.modules.kpi.dto.KpiDtos.RatingResponse;
import com.hrmworkforce.backend.modules.kpi.dto.KpiDtos.RatingTarget;
import com.hrmworkforce.backend.modules.kpi.entity.KpiPeriod;
import com.hrmworkforce.backend.modules.kpi.entity.KpiProjectRating;
import com.hrmworkforce.backend.modules.kpi.entity.KpiReview;
import com.hrmworkforce.backend.modules.kpi.entity.KpiReviewTask;
import com.hrmworkforce.backend.modules.kpi.enums.KpiPeriodStatus;
import com.hrmworkforce.backend.modules.kpi.enums.KpiReviewStatus;
import com.hrmworkforce.backend.modules.kpi.repository.KpiPeriodRepository;
import com.hrmworkforce.backend.modules.kpi.repository.KpiProjectRatingRepository;
import com.hrmworkforce.backend.modules.kpi.repository.KpiReviewRepository;
import com.hrmworkforce.backend.modules.kpi.repository.KpiReviewTaskRepository;
import com.hrmworkforce.backend.modules.project.dto.ProjectSummary;
import com.hrmworkforce.backend.modules.project.service.ProjectQueryService;
import com.hrmworkforce.backend.modules.timesheet.service.TimesheetPeriodService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/*
 PM chấm 1-5 theo dự án (ot-kpi.md mục 2.2 c, 2.7, 2.8 dòng 4-5):
  - Người cần chấm = người có task được tính ở dự án trong tháng (bản chụp kpi_review_tasks của lần tính gần nhất).
  - Chỉ PM của dự án tại ngày xét của tháng (cuối tháng, hoặc hôm nay nếu tháng chưa hết); không tự chấm mình.
  - Chấm được khi kỳ RATING hoặc REVIEW, sửa được tới khi dòng KPI của người đó bị khóa.
  - Chấm xong tính lại dòng KPI của người đó ngay (điểm PM là một thành phần).
 */
@Service
@RequiredArgsConstructor
public class KpiRatingService {

    private static final Set<KpiPeriodStatus> RATING_OPEN = EnumSet.of(KpiPeriodStatus.RATING,
            KpiPeriodStatus.REVIEW);

    private final KpiPeriodRepository periodRepository;
    private final KpiReviewRepository reviewRepository;
    private final KpiReviewTaskRepository reviewTaskRepository;
    private final KpiProjectRatingRepository ratingRepository;
    private final KpiPeriodService periodService;
    private final KpiComputeService computeService;
    private final KpiViews views;
    private final ProjectQueryService projectQueryService;
    private final CurrentUserProvider currentUserProvider;
    private final Clock clock;

    // Những người tôi cần chấm trong tháng, theo dự án tôi làm PM, kèm tiến độ.
    @Transactional(readOnly = true)
    public MyRatings mine(YearMonth month) {
        UUID me = currentUserProvider.requireEmployeeId();
        Optional<KpiPeriod> found = periodRepository.findByPeriodMonth(month.atDay(1));
        if (found.isEmpty()) {
            return new MyRatings(month.toString(), null, false, List.of());
        }
        KpiPeriod period = found.get();
        LocalDate day = periodService.referenceDay(month);
        Map<UUID, KpiReview> reviews = new HashMap<>();
        reviewRepository.findByPeriodId(period.getId()).forEach(r -> reviews.put(r.getId(), r));

        // dự án -> người -> task được tính
        Map<UUID, Map<UUID, List<KpiReviewTask>>> byProject = new LinkedHashMap<>();
        Map<UUID, Boolean> managed = new HashMap<>();
        for (KpiReviewTask t : reviewTaskRepository.findByPeriodId(period.getId())) {
            boolean mine = managed.computeIfAbsent(t.getProjectId(),
                    p -> projectQueryService.projectManagerOn(p, day).filter(me::equals).isPresent());
            KpiReview review = reviews.get(t.getReviewId());
            if (!mine || review == null || review.getEmployeeId().equals(me)) {
                continue;
            }
            byProject.computeIfAbsent(t.getProjectId(), k -> new LinkedHashMap<>())
                    .computeIfAbsent(review.getEmployeeId(), k -> new ArrayList<>()).add(t);
        }
        if (byProject.isEmpty()) {
            return new MyRatings(month.toString(), period.getStatus(), false, List.of());
        }
        Map<String, KpiProjectRating> ratings = new HashMap<>();
        ratingRepository.findByPeriodIdAndProjectIdIn(period.getId(), byProject.keySet())
                .forEach(r -> ratings.put(r.getProjectId() + ":" + r.getEmployeeId(), r));
        Map<UUID, KpiReview> reviewOf = new HashMap<>();
        reviews.values().forEach(r -> reviewOf.put(r.getEmployeeId(), r));
        Map<UUID, ProjectSummary> projects = views.projects(byProject.keySet());
        Map<UUID, EmployeeSummary> people = views.employees(byProject.values().stream()
                .flatMap(m -> m.keySet().stream()).distinct().toList());

        List<ProjectRatings> result = new ArrayList<>();
        byProject.forEach((projectId, members) -> {
            List<RatingTarget> targets = members.entrySet().stream().map(e -> {
                EmployeeSummary person = people.get(e.getKey());
                KpiProjectRating rating = ratings.get(projectId + ":" + e.getKey());
                int doneMinutes = e.getValue().stream()
                        .filter(t -> t.getCompletedAt() != null && t.getBaselineMinutes() != null)
                        .mapToInt(KpiReviewTask::getBaselineMinutes).sum();
                return new RatingTarget(e.getKey(), person == null ? null : person.employeeCode(),
                        person == null ? null : person.fullName(), e.getValue().size(), doneMinutes,
                        rating == null ? null : (int) rating.getRating(), rating == null ? null : rating.getNote(),
                        rating == null ? null : rating.getRatedAt(),
                        reviewOf.get(e.getKey()).getStatus() == KpiReviewStatus.LOCKED);
            }).sorted(Comparator.comparing(RatingTarget::employeeName, Comparator.nullsLast(String::compareTo)))
                    .toList();
            ProjectSummary project = projects.get(projectId);
            result.add(new ProjectRatings(projectId, project == null ? null : project.code(),
                    project == null ? null : project.name(), targets.size(),
                    (int) targets.stream().filter(t -> t.rating() != null).count(), targets));
        });
        result.sort(Comparator.comparing(ProjectRatings::projectCode, Comparator.nullsLast(String::compareTo)));
        return new MyRatings(month.toString(), period.getStatus(), RATING_OPEN.contains(period.getStatus()), result);
    }

    @Transactional
    public RatingResponse rate(RatingRequest request) {
        YearMonth month = TimesheetPeriodService.parseMonth(request.month());
        UUID me = currentUserProvider.requireEmployeeId();
        if (request.employeeId().equals(me)) {
            throw new BusinessException(ErrorCode.KPI_SELF_RATING);
        }
        boolean manager = projectQueryService.projectManagerOn(request.projectId(), periodService.referenceDay(month))
                .filter(me::equals).isPresent();
        if (!manager) {
            throw new BusinessException(ErrorCode.KPI_NOT_PROJECT_MANAGER);
        }
        KpiPeriod period = periodService.lockExisting(month);
        if (period.getStatus() == KpiPeriodStatus.LOCKED) {
            throw new BusinessException(ErrorCode.KPI_PERIOD_LOCKED);
        }
        if (!RATING_OPEN.contains(period.getStatus())) {
            throw new BusinessException(ErrorCode.KPI_RATING_NOT_OPEN);
        }
        KpiReview review = reviewRepository.findByPeriodIdAndEmployeeId(period.getId(), request.employeeId())
                .orElseThrow(() -> new BusinessException(ErrorCode.KPI_NOT_RATABLE));
        if (!reviewTaskRepository.countedIn(period.getId(), request.employeeId(), request.projectId())) {
            throw new BusinessException(ErrorCode.KPI_NOT_RATABLE);
        }
        if (review.getStatus() == KpiReviewStatus.LOCKED) {
            throw new BusinessException(ErrorCode.KPI_REVIEW_LOCKED);
        }
        KpiProjectRating rating = ratingRepository.findByPeriodIdAndEmployeeIdAndProjectId(period.getId(),
                request.employeeId(), request.projectId()).orElseGet(() -> {
                    KpiProjectRating fresh = new KpiProjectRating();
                    fresh.setPeriodId(period.getId());
                    fresh.setEmployeeId(request.employeeId());
                    fresh.setProjectId(request.projectId());
                    return fresh;
                });
        rating.setRaterEmployeeId(me);
        rating.setRating(request.rating().shortValue());
        rating.setNote(request.note() == null || request.note().isBlank() ? null : request.note().strip());
        rating.setRatedAt(clock.instant());
        rating = ratingRepository.saveAndFlush(rating);
        computeService.compute(month, List.of(request.employeeId()));
        return new RatingResponse(rating.getId(), month.toString(), rating.getProjectId(), rating.getEmployeeId(),
                rating.getRating(), rating.getNote(), rating.getRatedAt());
    }
}
