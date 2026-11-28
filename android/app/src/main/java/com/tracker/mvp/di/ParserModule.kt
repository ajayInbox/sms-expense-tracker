package com.tracker.mvp.di

import com.tracker.parser.SmsParserEngine
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object ParserModule {

    @Provides
    @Singleton
    fun provideSmsParserEngine(): SmsParserEngine = SmsParserEngine()
}
