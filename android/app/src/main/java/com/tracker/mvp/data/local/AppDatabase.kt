package com.tracker.mvp.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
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
    version = 3,
    exportSchema = true
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun categoryDao(): CategoryDao
    abstract fun merchantRuleDao(): MerchantRuleDao
    abstract fun parserRuleDao(): ParserRuleDao
    abstract fun expenseDao(): ExpenseDao
    abstract fun unparsedSmsDao(): UnparsedSmsDao

    companion object {
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE unparsed_sms ADD COLUMN remote_report_id TEXT")
                db.execSQL("ALTER TABLE unparsed_sms ADD COLUMN reported_at_rules_version INTEGER")
                db.execSQL("ALTER TABLE unparsed_sms ADD COLUMN verify_failed_at_rules_version INTEGER")
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE merchant_category_rules ADD COLUMN sync_state TEXT NOT NULL DEFAULT 'SYNCED'")
                db.execSQL("ALTER TABLE parser_rules ADD COLUMN source_report_id TEXT")
            }
        }
    }
}
