package com.tracker.mvp.data.remote

import com.tracker.mvp.data.remote.dto.AuthResponseDto
import com.tracker.mvp.data.remote.dto.CategoryDto
import com.tracker.mvp.data.remote.dto.CreateCategoryRequestDto
import com.tracker.mvp.data.remote.dto.ExpenseBatchRequestDto
import com.tracker.mvp.data.remote.dto.ExpenseBatchResponseDto
import com.tracker.mvp.data.remote.dto.ExpenseDto
import com.tracker.mvp.data.remote.dto.ExpensePageResponseDto
import com.tracker.mvp.data.remote.dto.LoginRequestDto
import com.tracker.mvp.data.remote.dto.LogoutRequestDto
import com.tracker.mvp.data.remote.dto.MerchantRuleDto
import com.tracker.mvp.data.remote.dto.PatchExpenseRequestDto
import com.tracker.mvp.data.remote.dto.RefreshRequestDto
import com.tracker.mvp.data.remote.dto.RefreshResponseDto
import com.tracker.mvp.data.remote.dto.RegisterRequestDto
import com.tracker.mvp.data.remote.dto.RulesSyncResponseDto
import com.tracker.mvp.data.remote.dto.SubmitUnparsedReportRequestDto
import com.tracker.mvp.data.remote.dto.SubmitUnparsedReportResponseDto
import com.tracker.mvp.data.remote.dto.UpsertMerchantRuleRequestDto
import com.tracker.mvp.data.remote.dto.VerifyFailedRequestDto
import com.tracker.mvp.data.remote.dto.VerifyFailedResponseDto
import retrofit2.Call
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query

interface AuthRefreshApi {
    @POST("api/v1/auth/refresh")
    fun refreshSync(@Body request: RefreshRequestDto): Call<RefreshResponseDto>
}

interface ApiService {
    @POST("api/v1/auth/register")
    suspend fun register(@Body request: RegisterRequestDto): AuthResponseDto

    @POST("api/v1/auth/login")
    suspend fun login(@Body request: LoginRequestDto): AuthResponseDto

    @POST("api/v1/auth/logout")
    suspend fun logout(@Body request: LogoutRequestDto): Response<Unit>

    @POST("api/v1/auth/logout-all")
    suspend fun logoutAll(): Response<Unit>

    @GET("api/v1/rules")
    suspend fun getRules(@Query("sinceVersion") sinceVersion: Long): RulesSyncResponseDto

    @POST("api/v1/expenses/batch")
    suspend fun ingestExpenseBatch(@Body request: ExpenseBatchRequestDto): ExpenseBatchResponseDto

    @GET("api/v1/expenses")
    suspend fun listExpenses(
        @Query("updatedSince") updatedSince: String? = null,
        @Query("afterId") afterId: String? = null,
        @Query("includeDeleted") includeDeleted: Boolean? = null,
        @Query("page") page: Int = 0,
        @Query("size") size: Int = 100
    ): ExpensePageResponseDto

    @PATCH("api/v1/expenses/{id}")
    suspend fun patchExpense(
        @Path("id") id: String,
        @Body request: PatchExpenseRequestDto
    ): ExpenseDto

    @DELETE("api/v1/expenses/{id}")
    suspend fun deleteExpense(@Path("id") id: String): Response<Unit>

    @GET("api/v1/categories")
    suspend fun listCategories(): List<CategoryDto>

    @POST("api/v1/categories")
    suspend fun createCategory(@Body request: CreateCategoryRequestDto): CategoryDto

    @DELETE("api/v1/categories/{id}")
    suspend fun deleteCategory(@Path("id") id: String): Response<Unit>

    @GET("api/v1/merchant-rules")
    suspend fun listMerchantRules(): List<MerchantRuleDto>

    @POST("api/v1/merchant-rules")
    suspend fun upsertMerchantRule(@Body request: UpsertMerchantRuleRequestDto): MerchantRuleDto

    @DELETE("api/v1/merchant-rules/{id}")
    suspend fun deleteMerchantRule(@Path("id") id: String): Response<Unit>

    @POST("api/v1/unparsed-reports")
    suspend fun submitUnparsedReport(
        @Body request: SubmitUnparsedReportRequestDto
    ): SubmitUnparsedReportResponseDto

    @POST("api/v1/unparsed-reports/{id}/verify-failed")
    suspend fun reportVerifyFailed(
        @Path("id") reportId: String,
        @Body request: VerifyFailedRequestDto
    ): VerifyFailedResponseDto
}
