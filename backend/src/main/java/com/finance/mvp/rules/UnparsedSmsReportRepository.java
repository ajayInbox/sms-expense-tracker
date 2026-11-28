package com.finance.mvp.rules;

import com.finance.mvp.rules.RuleEnums.ReportStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface UnparsedSmsReportRepository extends JpaRepository<UnparsedSmsReportEntity, UUID> {
    List<UnparsedSmsReportEntity> findByStatusOrderByOccurrenceCountDescLastReportedAtDesc(ReportStatus status);
}
