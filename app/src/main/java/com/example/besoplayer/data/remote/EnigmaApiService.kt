package com.example.besoplayer.data.remote

import com.google.gson.JsonElement
import okhttp3.ResponseBody
import retrofit2.http.GET
import retrofit2.http.Query
import retrofit2.http.Url

interface EnigmaApiService {

    @GET
    suspend fun getLiveCategories(
        @Url url: String,
        @Query("username") user: String,
        @Query("password") pass: String,
        @Query("type") type: String = "get_live_categories"
    ): ResponseBody

    @GET
    suspend fun getVodCategories(
        @Url url: String,
        @Query("username") user: String,
        @Query("password") pass: String,
        @Query("type") type: String = "get_vod_categories"
    ): ResponseBody

    @GET
    suspend fun getSeriesCategories(
        @Url url: String,
        @Query("username") user: String,
        @Query("password") pass: String,
        @Query("type") type: String = "get_series_categories"
    ): ResponseBody

    @GET
    suspend fun getLiveStreams(
        @Url url: String,
        @Query("username") user: String,
        @Query("password") pass: String,
        @Query("type") type: String = "get_live_streams",
        @Query("cat_id") catId: String? = null
    ): ResponseBody

    @GET
    suspend fun getVodStreams(
        @Url url: String,
        @Query("username") user: String,
        @Query("password") pass: String,
        @Query("type") type: String = "get_vod_streams",
        @Query("cat_id") catId: String? = null
    ): ResponseBody

    @GET
    suspend fun getSeries(
        @Url url: String,
        @Query("username") user: String,
        @Query("password") pass: String,
        @Query("type") type: String = "get_series",
        @Query("cat_id") catId: String? = null
    ): ResponseBody

    @GET
    suspend fun getSeriesInfo(
        @Url url: String,
        @Query("username") user: String,
        @Query("password") pass: String,
        @Query("type") type: String = "get_series_info",
        @Query("series_id") seriesId: String
    ): JsonElement
}
