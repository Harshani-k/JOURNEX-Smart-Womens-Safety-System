package com.journex.safety.data.remote.api

import com.journex.safety.data.remote.model.ApiResponse
import com.journex.safety.data.remote.model.ContactInviteCodeDto
import com.journex.safety.data.remote.model.TrustedContactCreateRequest
import com.journex.safety.data.remote.model.TrustedContactDto
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.Path

interface JournexContactsApi {

    @GET("api/v1/contacts")
    suspend fun listContacts(): Response<ApiResponse<List<TrustedContactDto>>>

    @POST("api/v1/contacts")
    suspend fun addContact(
        @Body request: TrustedContactCreateRequest
    ): Response<ApiResponse<TrustedContactDto>>

    @DELETE("api/v1/contacts/{contactId}")
    suspend fun deleteContact(
        @Path("contactId") contactId: Long
    ): Response<ApiResponse<Unit>>

    @PATCH("api/v1/contacts/{contactId}/primary")
    suspend fun setPrimaryContact(
        @Path("contactId") contactId: Long
    ): Response<ApiResponse<TrustedContactDto>>

    @POST("api/v1/contacts/{contactId}/invite-code")
    suspend fun getOrCreateInviteCode(
        @Path("contactId") contactId: Long
    ): Response<ApiResponse<ContactInviteCodeDto>>
}
