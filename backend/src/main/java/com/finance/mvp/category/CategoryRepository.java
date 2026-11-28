package com.finance.mvp.category;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

public interface CategoryRepository extends JpaRepository<CategoryEntity, String> {

    @Query("""
        SELECT c FROM CategoryEntity c
        WHERE c.userId IS NULL OR c.userId = :userId
        ORDER BY c.sortOrder ASC, c.name ASC
        """)
    List<CategoryEntity> findAllAvailableForUser(@Param("userId") UUID userId);

    @Query("""
        SELECT COUNT(c) > 0 FROM CategoryEntity c
        WHERE (c.userId IS NULL OR c.userId = :userId)
          AND LOWER(c.name) = LOWER(:name)
        """)
    boolean existsVisibleNameForUser(@Param("userId") UUID userId, @Param("name") String name);

    @Query("""
        SELECT COUNT(c) > 0 FROM CategoryEntity c
        WHERE c.id = :categoryId AND (c.userId IS NULL OR c.userId = :userId)
        """)
    boolean isAccessibleToUser(@Param("categoryId") String categoryId, @Param("userId") UUID userId);
}
