package com.finance.mvp.category;

import com.finance.mvp.auth.AuthenticatedUser;
import com.finance.mvp.category.CategoryDtos.CategoryDto;
import com.finance.mvp.category.CategoryDtos.CreateCategoryRequest;
import com.finance.mvp.category.CategoryDtos.MerchantRuleDto;
import com.finance.mvp.category.CategoryDtos.UpsertMerchantRuleRequest;
import com.finance.mvp.common.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

@Service
public class CategoryService {

    public static final String DEFAULT_OTHER_CATEGORY_ID = "cat_other";

    private final CategoryRepository categoryRepository;
    private final MerchantCategoryRuleRepository merchantRuleRepository;
    private final JdbcTemplate jdbcTemplate;

    public CategoryService(
        CategoryRepository categoryRepository,
        MerchantCategoryRuleRepository merchantRuleRepository,
        JdbcTemplate jdbcTemplate
    ) {
        this.categoryRepository = categoryRepository;
        this.merchantRuleRepository = merchantRuleRepository;
        this.jdbcTemplate = jdbcTemplate;
    }

    @Transactional(readOnly = true)
    public List<CategoryDto> listCategories(AuthenticatedUser user) {
        return categoryRepository.findAllAvailableForUser(user.userId())
            .stream()
            .map(CategoryDto::from)
            .toList();
    }

    @Transactional
    public CategoryDto createCategory(AuthenticatedUser user, CreateCategoryRequest request) {
        String trimmedName = request.name().trim();
        if (categoryRepository.existsVisibleNameForUser(user.userId(), trimmedName)) {
            throw new ApiException(HttpStatus.CONFLICT, "CATEGORY_ALREADY_EXISTS", "Category with this name already exists");
        }

        CategoryEntity entity = new CategoryEntity();
        entity.setId("cat_" + UUID.randomUUID().toString().replace("-", "").substring(0, 16));
        entity.setUserId(user.userId());
        entity.setName(trimmedName);
        entity.setIconKey(request.iconKey().trim());
        entity.setColorHex(request.colorHex().trim().toUpperCase(Locale.ROOT));
        entity.setSystem(false);
        entity.setSortOrder(100);

        return CategoryDto.from(categoryRepository.save(entity));
    }

    @Transactional
    public void deleteCategory(AuthenticatedUser user, String categoryId) {
        CategoryEntity category = categoryRepository.findById(categoryId)
            .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "CATEGORY_NOT_FOUND", "Category not found"));

        if (category.isSystem() || category.getUserId() == null) {
            throw new ApiException(HttpStatus.FORBIDDEN, "SYSTEM_CATEGORY_IMMUTABLE", "System categories cannot be deleted");
        }
        if (!category.getUserId().equals(user.userId())) {
            throw new ApiException(HttpStatus.FORBIDDEN, "CATEGORY_FORBIDDEN", "Cannot delete another user's category");
        }

        jdbcTemplate.update(
            "UPDATE expenses SET category_id = ?, updated_at = NOW() WHERE user_id = ? AND category_id = ?",
            DEFAULT_OTHER_CATEGORY_ID,
            user.userId(),
            categoryId
        );
        categoryRepository.delete(category);
    }

    @Transactional(readOnly = true)
    public List<MerchantRuleDto> listMergedMerchantRules(AuthenticatedUser user) {
        List<MerchantCategoryRuleEntity> all = merchantRuleRepository.findAllAvailableForUser(user.userId());
        // Already sorted by priority ASC (user overrides have priority 10, global have priority 100)
        Map<String, MerchantRuleDto> merged = new LinkedHashMap<>();
        for (MerchantCategoryRuleEntity entity : all) {
            String key = entity.getKeyword().toLowerCase(Locale.ROOT);
            merged.putIfAbsent(key, MerchantRuleDto.from(entity));
        }
        return List.copyOf(merged.values());
    }

    @Transactional
    public MerchantRuleDto upsertUserMerchantRule(AuthenticatedUser user, UpsertMerchantRuleRequest request) {
        String normalizedKeyword = request.keyword().trim().toLowerCase(Locale.ROOT);
        if (normalizedKeyword.isEmpty() || "unknown merchant".equals(normalizedKeyword)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_KEYWORD", "keyword must be a valid merchant name");
        }
        String categoryId = request.categoryId().trim();
        if (!categoryRepository.isAccessibleToUser(categoryId, user.userId())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_CATEGORY", "Category not found: " + categoryId);
        }

        MerchantCategoryRuleEntity entity = merchantRuleRepository
            .findByUserIdAndKeywordIgnoreCase(user.userId(), normalizedKeyword)
            .orElseGet(() -> {
                MerchantCategoryRuleEntity created = new MerchantCategoryRuleEntity();
                created.setId(UUID.randomUUID());
                created.setUserId(user.userId());
                created.setKeyword(normalizedKeyword);
                return created;
            });
        entity.setCategoryId(categoryId);
        entity.setPriority(10);
        return MerchantRuleDto.from(merchantRuleRepository.save(entity));
    }

    @Transactional
    public void deleteUserMerchantRule(AuthenticatedUser user, UUID ruleId) {
        MerchantCategoryRuleEntity rule = merchantRuleRepository.findById(ruleId)
            .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "MERCHANT_RULE_NOT_FOUND", "Merchant rule not found"));

        if (rule.getUserId() == null) {
            throw new ApiException(HttpStatus.FORBIDDEN, "SYSTEM_RULE_IMMUTABLE", "Default merchant rules cannot be deleted");
        }
        if (!rule.getUserId().equals(user.userId())) {
            throw new ApiException(HttpStatus.FORBIDDEN, "MERCHANT_RULE_FORBIDDEN", "Cannot delete another user's merchant rule");
        }
        merchantRuleRepository.delete(rule);
    }
}
