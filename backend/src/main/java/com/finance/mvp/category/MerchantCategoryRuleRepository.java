package com.finance.mvp.category;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface MerchantCategoryRuleRepository extends JpaRepository<MerchantCategoryRuleEntity, UUID> {

    @Query("""
        SELECT r FROM MerchantCategoryRuleEntity r
        WHERE r.userId IS NULL OR r.userId = :userId
        ORDER BY r.priority ASC, r.keyword ASC
        """)
    List<MerchantCategoryRuleEntity> findAllAvailableForUser(@Param("userId") UUID userId);

    Optional<MerchantCategoryRuleEntity> findByUserIdAndKeywordIgnoreCase(UUID userId, String keyword);
}
