package com.finance.mvp.category;

import com.finance.mvp.auth.AuthenticatedUser;
import com.finance.mvp.category.CategoryDtos.CategoryDto;
import com.finance.mvp.category.CategoryDtos.CreateCategoryRequest;
import com.finance.mvp.category.CategoryDtos.MerchantRuleDto;
import com.finance.mvp.category.CategoryDtos.UpsertMerchantRuleRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1")
public class CategoryController {

    private final CategoryService categoryService;

    public CategoryController(CategoryService categoryService) {
        this.categoryService = categoryService;
    }

    @GetMapping("/categories")
    public List<CategoryDto> listCategories(@AuthenticationPrincipal AuthenticatedUser user) {
        return categoryService.listCategories(user);
    }

    @PostMapping("/categories")
    public ResponseEntity<CategoryDto> createCategory(
        @AuthenticationPrincipal AuthenticatedUser user,
        @Valid @RequestBody CreateCategoryRequest request
    ) {
        return ResponseEntity.status(HttpStatus.CREATED).body(categoryService.createCategory(user, request));
    }

    @DeleteMapping("/categories/{id}")
    public ResponseEntity<Void> deleteCategory(
        @AuthenticationPrincipal AuthenticatedUser user,
        @PathVariable String id
    ) {
        categoryService.deleteCategory(user, id);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/merchant-rules")
    public List<MerchantRuleDto> listMerchantRules(@AuthenticationPrincipal AuthenticatedUser user) {
        return categoryService.listMergedMerchantRules(user);
    }

    @PostMapping("/merchant-rules")
    public MerchantRuleDto upsertMerchantRule(
        @AuthenticationPrincipal AuthenticatedUser user,
        @Valid @RequestBody UpsertMerchantRuleRequest request
    ) {
        return categoryService.upsertUserMerchantRule(user, request);
    }

    @DeleteMapping("/merchant-rules/{id}")
    public ResponseEntity<Void> deleteMerchantRule(
        @AuthenticationPrincipal AuthenticatedUser user,
        @PathVariable java.util.UUID id
    ) {
        categoryService.deleteUserMerchantRule(user, id);
        return ResponseEntity.noContent().build();
    }
}
