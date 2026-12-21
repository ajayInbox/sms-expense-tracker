package com.tracker.mvp

import com.google.common.truth.Truth.assertThat
import com.tracker.mvp.data.local.entity.LocalMerchantRuleEntity
import com.tracker.mvp.domain.usecase.IngestSmsBatchUseCase
import org.junit.Test

class P1ParserAppRegressionTest {

    @Test
    fun resolveCategoryUsesWordBoundariesToAvoidSubstringCollisions() {
        val rules = listOf(
            LocalMerchantRuleEntity(
                id = "seed_ola",
                keyword = "ola",
                categoryId = "cat_transport",
                priority = 100,
                isUserOverride = false,
                updatedAtEpochMs = 0L
            )
        )

        assertThat(IngestSmsBatchUseCase.resolveCategory("Ola Cabs", rules)).isEqualTo("cat_transport")
        assertThat(IngestSmsBatchUseCase.resolveCategory("Motorola India", rules)).isEqualTo("cat_other")
        assertThat(IngestSmsBatchUseCase.resolveCategory("Chocolate Factory", rules)).isEqualTo("cat_other")
        assertThat(IngestSmsBatchUseCase.resolveCategory("Solar Energy Ltd", rules)).isEqualTo("cat_other")
    }
}
