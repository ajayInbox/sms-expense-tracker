package com.tracker.mvp

import android.app.Application
import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.tracker.mvp.data.local.AppDatabase
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class AppDatabaseMigrationTest {

    private lateinit var context: Context
    private lateinit var dbFile: File

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        dbFile = File(context.cacheDir, "migration_test_${System.nanoTime()}.db")
    }

    @After
    fun tearDown() {
        dbFile.delete()
    }

    @Test
    fun migrate1To2PreservesUnparsedDataAndAddsRemoteReportTrackingColumns() = runTest {
        val v1Helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbFile.absolutePath)
                .callback(object : SupportSQLiteOpenHelper.Callback(1) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        db.execSQL("CREATE TABLE IF NOT EXISTS `categories` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `icon_key` TEXT NOT NULL, `color_hex` TEXT NOT NULL, `is_system` INTEGER NOT NULL, `sort_order` INTEGER NOT NULL, PRIMARY KEY(`id`))")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `merchant_category_rules` (`id` TEXT NOT NULL, `keyword` TEXT NOT NULL, `category_id` TEXT NOT NULL, `priority` INTEGER NOT NULL, `is_user_override` INTEGER NOT NULL, `updated_at_epoch_ms` INTEGER NOT NULL, PRIMARY KEY(`id`))")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_merchant_category_rules_keyword` ON `merchant_category_rules` (`keyword`)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `parser_rules` (`rule_key` TEXT NOT NULL, `bank_name` TEXT NOT NULL, `tier` TEXT NOT NULL, `sender_pattern` TEXT NOT NULL, `body_pattern` TEXT NOT NULL, `direction_default` TEXT NOT NULL, `instrument_type` TEXT NOT NULL, `priority` INTEGER NOT NULL, `version` INTEGER NOT NULL, `is_active` INTEGER NOT NULL, PRIMARY KEY(`rule_key`))")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `expenses` (`id` TEXT NOT NULL, `sms_fingerprint` TEXT, `status` TEXT NOT NULL, `source` TEXT NOT NULL, `amount_paise` INTEGER NOT NULL, `currency` TEXT NOT NULL, `direction` TEXT NOT NULL, `merchant` TEXT NOT NULL, `payment_instrument` TEXT, `account_last4` TEXT, `category_id` TEXT NOT NULL, `occurred_at_epoch_ms` INTEGER NOT NULL, `parser_rule_key` TEXT, `parse_confidence` TEXT NOT NULL, `notes` TEXT, `deleted` INTEGER NOT NULL, `created_at_epoch_ms` INTEGER NOT NULL, `updated_at_epoch_ms` INTEGER NOT NULL, `raw_sms_sender` TEXT, `raw_sms_body` TEXT, `sync_state` TEXT NOT NULL, `sync_error` TEXT, PRIMARY KEY(`id`))")
                        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_expenses_sms_fingerprint` ON `expenses` (`sms_fingerprint`)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_expenses_status_occurred_at_epoch_ms` ON `expenses` (`status`, `occurred_at_epoch_ms`)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_expenses_sync_state` ON `expenses` (`sync_state`)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `unparsed_sms` (`id` TEXT NOT NULL, `sms_fingerprint` TEXT NOT NULL, `sender` TEXT NOT NULL, `raw_body` TEXT NOT NULL, `masked_body` TEXT NOT NULL, `received_at_epoch_ms` INTEGER NOT NULL, `failure_reason` TEXT NOT NULL, `status` TEXT NOT NULL, `linked_expense_id` TEXT, `created_at_epoch_ms` INTEGER NOT NULL, PRIMARY KEY(`id`))")
                        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_unparsed_sms_sms_fingerprint` ON `unparsed_sms` (`sms_fingerprint`)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_unparsed_sms_status` ON `unparsed_sms` (`status`)")
                    }

                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                })
                .build()
        )

        v1Helper.writableDatabase.use { db ->
            db.execSQL(
                """
                INSERT INTO unparsed_sms (
                    id, sms_fingerprint, sender, raw_body, masked_body,
                    received_at_epoch_ms, failure_reason, status, linked_expense_id, created_at_epoch_ms
                ) VALUES (
                    'u-1', 'fp-1', 'JD-KOTAKB-S', 'Raw body', 'Masked body',
                    1732630020000, 'NO_MATCHING_RULE', 'PENDING', NULL, 1732630021000
                )
                """.trimIndent()
            )
        }
        v1Helper.close()

        val migratedDb = Room.databaseBuilder(context, AppDatabase::class.java, dbFile.absolutePath)
            .addMigrations(AppDatabase.MIGRATION_1_2, AppDatabase.MIGRATION_2_3)
            .allowMainThreadQueries()
            .build()

        try {
            val row = migratedDb.unparsedSmsDao().getById("u-1")
            assertThat(row).isNotNull()
            assertThat(row!!.sender).isEqualTo("JD-KOTAKB-S")
            assertThat(row.remoteReportId).isNull()
            assertThat(row.reportedAtRulesVersion).isNull()
            assertThat(row.verifyFailedAtRulesVersion).isNull()

            migratedDb.unparsedSmsDao().markReported("u-1", "REPORTED", null, "rep-99", 18L)
            migratedDb.unparsedSmsDao().markVerifyFailedAtVersion("u-1", 19L)

            val updated = migratedDb.unparsedSmsDao().getById("u-1")!!
            assertThat(updated.remoteReportId).isEqualTo("rep-99")
            assertThat(updated.reportedAtRulesVersion).isEqualTo(18L)
            assertThat(updated.verifyFailedAtRulesVersion).isEqualTo(19L)

            // Verify v2 -> v3 columns (merchant_category_rules.sync_state & parser_rules.source_report_id)
            migratedDb.merchantRuleDao().upsert(
                com.tracker.mvp.data.local.entity.LocalMerchantRuleEntity(
                    id = "user_test",
                    keyword = "test",
                    categoryId = "cat_food",
                    priority = 10,
                    isUserOverride = true,
                    updatedAtEpochMs = 1L,
                    syncState = com.tracker.mvp.data.local.entity.MerchantRuleSyncState.PENDING_UPSERT
                )
            )
            assertThat(
                migratedDb.merchantRuleDao().getBySyncState(
                    com.tracker.mvp.data.local.entity.MerchantRuleSyncState.PENDING_UPSERT
                )
            ).hasSize(1)

            migratedDb.parserRuleDao().upsertAll(
                listOf(
                    com.tracker.mvp.data.local.entity.LocalParserRuleEntity(
                        ruleKey = "ai_rule_1",
                        bankName = "KOTAK",
                        tier = "UPI",
                        senderPattern = ".*KOTAK.*",
                        bodyPattern = ".*",
                        directionDefault = "DEBIT",
                        instrumentType = "UPI",
                        priority = 40,
                        version = 20L,
                        isActive = true,
                        sourceReportId = "rep-99"
                    )
                )
            )
            assertThat(migratedDb.parserRuleDao().getActiveRules().first().sourceReportId).isEqualTo("rep-99")
        } finally {
            migratedDb.close()
        }
    }
}
