package com.finance.mvp.rules;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;

public interface ParserRuleRepository extends JpaRepository<ParserRuleEntity, String> {

    List<ParserRuleEntity> findByVersionGreaterThanOrderByVersionAsc(long sinceVersion);

    List<ParserRuleEntity> findByIsActiveTrueOrderByPriorityAsc();

    @Query("SELECT COALESCE(MAX(r.version), 0) FROM ParserRuleEntity r")
    long findMaxVersion();
}
