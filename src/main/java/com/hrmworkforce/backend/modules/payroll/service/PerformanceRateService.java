package com.hrmworkforce.backend.modules.payroll.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.modules.employee.dto.EmployeeSummary;
import com.hrmworkforce.backend.modules.employee.enums.EmployeeLevel;
import com.hrmworkforce.backend.modules.employee.service.EmployeeQueryService;
import com.hrmworkforce.backend.modules.organization.service.OrgQueryService;
import com.hrmworkforce.backend.modules.payroll.dto.PerformanceRateDtos.CreateRequest;
import com.hrmworkforce.backend.modules.payroll.dto.PerformanceRateDtos.RateView;
import com.hrmworkforce.backend.modules.payroll.entity.PerformanceRate;
import com.hrmworkforce.backend.modules.payroll.repository.PerformanceRateRepository;
import lombok.RequiredArgsConstructor;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class PerformanceRateService implements PerformancePaySource {

    private final PerformanceRateRepository repository;
    private final EmployeeQueryService employees;
    private final OrgQueryService organization;
    private final Clock clock;

    @Override
    public Map<UUID, BigDecimal> potentialOf(Collection<UUID> employeeIds, YearMonth month) {
        if (employeeIds.isEmpty()) {
            return Map.of();
        }
        var profiles = employees.findByIds(employeeIds);
        Map<RateKey, BigDecimal> amounts = new HashMap<>();
        var rates = repository.findByEffectiveFromLessThanEqualOrderByEffectiveFromDesc(month.atEndOfMonth());
        for (PerformanceRate rate : rates) {
            amounts.putIfAbsent(RateKey.of(rate), rate.getAmount());
        }

        Map<UUID, BigDecimal> result = new HashMap<>();
        for (EmployeeSummary employee : profiles) {
            var generalKey = new RateKey(employee.level(), null);
            var positionKey = new RateKey(employee.level(), employee.positionId());
            result.put(employee.id(), amounts.getOrDefault(positionKey, amounts.getOrDefault(generalKey, BigDecimal.ZERO)));
        }
        return result;
    }

    public List<RateView> list() {
        LocalDate today = LocalDate.now(clock);
        Set<RateKey> activeKeys = new HashSet<>();
        List<RateView> views = new ArrayList<>();
        for (PerformanceRate rate : repository.findAllByOrderByLevelAscPositionIdAscEffectiveFromDesc()) {
            boolean active = !rate.getEffectiveFrom().isAfter(today) && activeKeys.add(RateKey.of(rate));
            views.add(view(rate, active));
        }
        return views;
    }

    @Transactional
    public RateView create(CreateRequest request) {
        if (request.positionId() != null && !organization.positionExists(request.positionId())) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        }
        PerformanceRate rate = new PerformanceRate();
        rate.setLevel(request.level());
        rate.setPositionId(request.positionId());
        rate.setAmount(request.amount());
        rate.setEffectiveFrom(request.effectiveFrom());
        try {
            repository.saveAndFlush(rate);
        } catch (DataIntegrityViolationException e) {
            if (e.getCause() instanceof ConstraintViolationException violation
                    && "uk_payroll_performance_rates_effective".equals(violation.getConstraintName())) {
                throw new BusinessException(ErrorCode.RATE_ALREADY_EXISTS);
            }
            throw e;
        }
        boolean active = repository
                .findFirstByLevelAndPositionIdAndEffectiveFromLessThanEqualOrderByEffectiveFromDesc(
                        rate.getLevel(), rate.getPositionId(), LocalDate.now(clock))
                .filter(current -> current.getId().equals(rate.getId()))
                .isPresent();
        return view(rate, active);
    }

    @Transactional
    public void delete(UUID id) {
        PerformanceRate rate = repository.findById(id)
                .orElseThrow(() -> new BusinessException(ErrorCode.RATE_NOT_FOUND));
        if (!rate.getEffectiveFrom().isAfter(LocalDate.now(clock))) {
            throw new BusinessException(ErrorCode.RATE_IN_USE);
        }
        repository.delete(rate);
    }

    private static RateView view(PerformanceRate rate, boolean active) {
        return new RateView(rate.getId(), rate.getLevel(), rate.getPositionId(), rate.getAmount(),
                rate.getEffectiveFrom(), active);
    }

    private record RateKey(EmployeeLevel level, UUID positionId) {

        private static RateKey of(PerformanceRate rate) {
            return new RateKey(rate.getLevel(), rate.getPositionId());
        }
    }
}
