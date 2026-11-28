package com.tracker.mvp.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import com.tracker.mvp.data.local.dao.CategoryDao
import com.tracker.mvp.data.local.dao.ExpenseDao
import com.tracker.mvp.data.local.dao.MerchantRuleDao
import com.tracker.mvp.data.local.dao.ParserRuleDao
import com.tracker.mvp.data.local.dao.UnparsedSmsDao
import com.tracker.mvp.data.local.entity.LocalCategoryEntity
import com.tracker.mvp.data.local.entity.LocalExpenseEntity
import com.tracker.mvp.data.local.entity.LocalMerchantRuleEntity
import com.tracker.mvp.data.local.entity.LocalParserRuleEntity
import com.tracker.mvp.data.local.entity.LocalUnparsedSmsEntity

@Database(
    entities = [
        LocalCategoryEntity::class,
        LocalMerchantRuleEntity::class,
        LocalParserRuleEntity::class,
        LocalExpenseEntity::class,
        LocalUnparsedSmsEntity::class
    ],
    version = 1,
    exportSchema = true
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun categoryDao(): CategoryDao
    abstract fun merchantRuleDao(): MerchantRuleDao
    abstract fun parserRuleDao(): ParserRuleDao
    abstract fun expenseDao(): ExpenseDao
    abstract fun unparsedSmsDao(): UnparsedSmsDao
}
