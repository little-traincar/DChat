package com.dchat.app.data.tools

import android.content.Context
import android.location.Geocoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.util.Locale

/**
 * `local.share_location`：让模型往当前会话发一张「位置卡片」（和用户手动发定位同样的卡片）。
 * - 优先用 lat/lng；
 * - 只给 place 时用系统 Geocoder 反查坐标；
 * - 返回带 `__card=location` 的 JSON，由 ChatScreen 转成时间线里的位置卡。
 */
object ShareLocationTool {

    suspend fun run(context: Context, argsJson: String): PyResult = withContext(Dispatchers.IO) {
        try {
            val a = JSONObject(argsJson.ifBlank { "{}" })
            var lat = a.optDouble("lat", Double.NaN)
            var lng = a.optDouble("lng", Double.NaN)
            val place = a.optString("place").trim()
            val detail = a.optString("detail").trim()
            if (lat.isNaN() || lng.isNaN()) {
                if (place.isBlank()) {
                    return@withContext PyResult(
                        ok = false,
                        errorCode = "INVALID_ARGS",
                        errorMessage = "需要 place，或同时提供 lat/lng"
                    )
                }
                val hit = geocode(context, place)
                    ?: return@withContext PyResult(
                        ok = false,
                        errorCode = "LOCATION_NOT_FOUND",
                        errorMessage = "找不到这个地点：$place（可改用 lat/lng 直接给坐标）"
                    )
                lat = hit.first
                lng = hit.second
            }
            if (lat !in -90.0..90.0 || lng !in -180.0..180.0) {
                return@withContext PyResult(
                    ok = false,
                    errorCode = "INVALID_ARGS",
                    errorMessage = "经纬度超出范围"
                )
            }
            val out = JSONObject()
                .put("__card", "location")
                .put("lat", lat)
                .put("lng", lng)
                .put("place", place.ifBlank { String.format(Locale.US, "%.5f, %.5f", lat, lng) })
                .put("detail", detail)
            PyResult(ok = true, output = out.toString())
        } catch (e: Exception) {
            PyResult(
                ok = false,
                errorCode = "SHARE_LOCATION_FAILED",
                errorMessage = e.message ?: "发送位置失败"
            )
        }
    }

    private fun geocode(context: Context, query: String): Pair<Double, Double>? = runCatching {
        val geocoder = Geocoder(context, Locale.getDefault())
        val list = geocoder.getFromLocationName(query, 1)
        val first = list?.firstOrNull() ?: return null
        first.latitude to first.longitude
    }.getOrNull()
}
