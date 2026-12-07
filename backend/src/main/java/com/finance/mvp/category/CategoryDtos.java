package com.finance.mvp.category;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.UUID;

public final class CategoryDtos {

    private CategoryDtos() {
    }

    public record CategoryDto(
        String id,
        String name,
        String iconKey,
        String colorHex,
        boolean isSystem,
        int sortOrder
    ) {
        public static CategoryDto from(CategoryEntity entity) {
            return new CategoryDto(
                entity.getId(),
                entity.getName(),
                entity.getIconKey(),
                entity.getColorHex(),
                entity.isSystem(),
                entity.getSortOrder()
            );
        }
    }

    public record CreateCategoryRequest(
        @NotBlank @Size(max = 80) String name,
        @NotBlank @Size(max = 40) String iconKey,
        @NotBlank @Pattern(regexp = "^#[0-9A-Fa-f]{6,8}$", message = "must be a hex color like #FF6B6B") String colorHex
    ) {
    }

    public record UpsertMerchantRuleRequest(
        @NotBlank @Size(max = 120) String keyword,
        @NotBlank @Size(max = 64) String categoryId
    ) {
    }

    public record MerchantRuleDto(
        UUID id,
        String keyword,
        String categoryId,
        int priority,
        boolean isUserOverride,
        Instant updatedAt
    ) {
        public static MerchantRuleDto from(MerchantCategoryRuleEntity entity) {
            return new MerchantRuleDto(
                entity.getId(),
                entity.getKeyword(),
                entity.getCategoryId(),
                entity.getPriority(),
                entity.getUserId() != null,
                entity.getUpdatedAt()
            );
        }
    }
}
