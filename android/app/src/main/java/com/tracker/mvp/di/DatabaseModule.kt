package com.tracker.mvp.di

import android.content.Context
import androidx.room.Room
import com.tracker.mvp.data.local.AppDatabase
import com.tracker.mvp.data.local.dao.CategoryDao
import com.tracker.mvp.data.local.dao.ExpenseDao
import com.tracker.mvp.data.local.dao.MerchantRuleDao
import com.tracker.mvp.data.local.dao.ParserRuleDao
import com.tracker.mvp.data.local.dao.UnparsedSmsDao
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {

    @Provides
    @Singleton
    fun provideAppDatabase(@ApplicationContext context: Context): AppDatabase {
        return Room.databaseBuilder(
            context,
            AppDatabase::class.java,
            "sms_expense_tracker.db"
        ).addMigrations(AppDatabase.MIGRATION_1_2, AppDatabase.MIGRATION_2_3).build()
    }

    @Provides
    fun provideCategoryDao(db: AppDatabase): CategoryDao = db.categoryDao()

    @Provides
    fun provideMerchantRuleDao(db: AppDatabase): MerchantRuleDao = db.merchantRuleDao()

    @Provides
    fun provideParserRuleDao(db: AppDatabase): ParserRuleDao = db.parserRuleDao()

    @Provides
    fun provideExpenseDao(db: AppDatabase): ExpenseDao = db.expenseDao()

    @Provides
    fun provideUnparsedSmsDao(db: AppDatabase): UnparsedSmsDao = db.unparsedSmsDao()
}
