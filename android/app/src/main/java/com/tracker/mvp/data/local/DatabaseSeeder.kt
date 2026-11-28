package com.tracker.mvp.data.local

import android.content.Context
import com.tracker.mvp.data.local.dao.CategoryDao
import com.tracker.mvp.data.local.dao.MerchantRuleDao
import com.tracker.mvp.data.local.dao.ParserRuleDao
import com.tracker.mvp.data.local.entity.LocalCategoryEntity
import com.tracker.mvp.data.local.entity.LocalMerchantRuleEntity
import com.tracker.mvp.data.local.entity.LocalParserRuleEntity
import com.tracker.parser.model.ParserRule
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class DatabaseSeeder @Inject constructor(
    @ApplicationContext private val context: Context,
    private val categoryDao: CategoryDao,
    private val merchantRuleDao: MerchantRuleDao,
    private val parserRuleDao: ParserRuleDao,
    private val json: Json
) {
    @Serializable
    private data class FallbackBundle(val bundleVersion: Int, val rules: List<ParserRule>)

    private val mutex = Mutex()

    suspend fun ensureSeeded() {
        mutex.withLock {
            if (categoryDao.count() == 0) {
                categoryDao.insertIgnore(defaultCategories())
            }
            if (merchantRuleDao.count() == 0) {
                merchantRuleDao.upsertAll(defaultMerchantRules())
            }
            if (parserRuleDao.count() == 0) {
                val assetText = context.assets.open("parser_rules_fallback_v1.json")
                    .bufferedReader()
                    .use { it.readText() }
                val bundle = json.decodeFromString<FallbackBundle>(assetText)
                val entities = bundle.rules.map { rule ->
                    LocalParserRuleEntity(
                        ruleKey = rule.ruleKey,
                        bankName = rule.bankName,
                        tier = rule.tier.name,
                        senderPattern = rule.senderPattern,
                        bodyPattern = rule.bodyPattern,
                        directionDefault = rule.directionDefault.name,
                        instrumentType = rule.instrumentType.name,
                        priority = rule.priority,
                        version = rule.version,
                        isActive = rule.isActive
                    )
                }
                parserRuleDao.insertIgnore(entities)
            }
        }
    }

    private fun defaultCategories(): List<LocalCategoryEntity> = listOf(
        LocalCategoryEntity("cat_food", "Food & Dining", "restaurant", "#FF6B6B", true, 10),
        LocalCategoryEntity("cat_groceries", "Groceries", "shopping_cart", "#4ECDC4", true, 20),
        LocalCategoryEntity("cat_travel", "Travel & Fuel", "directions_car", "#45B7D1", true, 30),
        LocalCategoryEntity("cat_bills", "Bills & Recharge", "receipt_long", "#FFA07A", true, 40),
        LocalCategoryEntity("cat_shopping", "Shopping", "shopping_bag", "#A29BFE", true, 50),
        LocalCategoryEntity("cat_health", "Health", "medical_services", "#55EFC4", true, 60),
        LocalCategoryEntity("cat_subscriptions", "Subscriptions", "subscriptions", "#FD79A8", true, 70),
        LocalCategoryEntity("cat_transfers", "Transfers", "swap_horiz", "#74B9FF", true, 80),
        LocalCategoryEntity("cat_other", "Other", "category", "#B2BEC3", true, 90)
    )

    private fun defaultMerchantRules(): List<LocalMerchantRuleEntity> {
        val now = System.currentTimeMillis()
        val pairs = listOf(
            "swiggy" to "cat_food",
            "zomato" to "cat_food",
            "starbucks" to "cat_food",
            "dominos" to "cat_food",
            "blinkit" to "cat_groceries",
            "zepto" to "cat_groceries",
            "bigbasket" to "cat_groceries",
            "instamart" to "cat_groceries",
            "dmart" to "cat_groceries",
            "uber" to "cat_travel",
            "ola" to "cat_travel",
            "rapido" to "cat_travel",
            "irctc" to "cat_travel",
            "indianoil" to "cat_travel",
            "airtel" to "cat_bills",
            "jio" to "cat_bills",
            "bescom" to "cat_bills",
            "amazon" to "cat_shopping",
            "flipkart" to "cat_shopping",
            "myntra" to "cat_shopping",
            "nykaa" to "cat_shopping",
            "apollo" to "cat_health",
            "pharmeasy" to "cat_health",
            "1mg" to "cat_health",
            "netflix" to "cat_subscriptions",
            "spotify" to "cat_subscriptions",
            "youtube" to "cat_subscriptions",
            "hotstar" to "cat_subscriptions"
        )
        return pairs.map { (keyword, categoryId) ->
            LocalMerchantRuleEntity(
                id = "seed_$keyword",
                keyword = keyword,
                categoryId = categoryId,
                priority = 100,
                isUserOverride = false,
                updatedAtEpochMs = now
            )
        }
    }
}
