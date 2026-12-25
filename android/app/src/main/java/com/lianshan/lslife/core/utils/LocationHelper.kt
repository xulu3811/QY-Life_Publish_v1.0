package com.qingyuan.lslife.core.utils

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Address
import android.location.Geocoder
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import com.qingyuan.lslife.core.data.AddressNode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import kotlin.coroutines.resume

data class ResolvedRegion(
    val province: AddressNode?,
    val city: AddressNode?,
    val county: AddressNode?,
    val town: AddressNode?,
    val fullRegion: String,
    val displayTown: String,
    val detailAddress: String = ""
)

data class MatchedAddressNodes(
    val province: AddressNode?,
    val city: AddressNode?,
    val county: AddressNode?,
    val town: AddressNode?
)

sealed class LocationRegionResult {
    data class Success(val region: ResolvedRegion) : LocationRegionResult()
    data object PermissionDenied : LocationRegionResult()
    data object LocationServiceDisabled : LocationRegionResult()
    data class Failed(val message: String) : LocationRegionResult()
}

object LocationHelper {

    private const val FRESH_LOCATION_MAX_AGE_MS = 120_000L
    private const val ACTIVE_LOCATION_TIMEOUT_MS = 8_000L
    private const val GEOCODER_TIMEOUT_MS = 6_000L

    private val TOWN_REGEX = Regex("(?<=县|区|市)[^县区市\\s,，]+?(街道办事处|街道|镇|乡)")

    private val ADMIN_SUFFIXES = listOf(
        "壮族瑶族自治县",
        "壮族自治区",
        "回族自治区",
        "维吾尔自治区",
        "瑶族自治县",
        "特别行政区",
        "街道办事处",
        "自治州",
        "自治县",
        "自治区",
        "民族乡",
        "地区",
        "街道",
        "省",
        "市",
        "区",
        "县",
        "镇",
        "乡",
        "盟"
    )

    fun hasLocationPermission(context: Context): Boolean {
        val hasFine = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val hasCoarse = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        return hasFine || hasCoarse
    }

    fun isLocationServiceEnabled(context: Context): Boolean {
        val locationManager = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
            ?: return false
        return LocationManagerCompat.isLocationEnabled(locationManager)
    }

    suspend fun getCurrentRegion(
        context: Context,
        addressNodes: List<AddressNode>
    ): LocationRegionResult = withContext(Dispatchers.IO) {
        if (!hasLocationPermission(context)) {
            return@withContext LocationRegionResult.PermissionDenied
        }
        val locationManager = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
            ?: return@withContext LocationRegionResult.Failed("当前设备不支持定位服务")

        if (!LocationManagerCompat.isLocationEnabled(locationManager)) {
            return@withContext LocationRegionResult.LocationServiceDisabled
        }

        val location = try {
            fetchBestLocation(locationManager)
        } catch (e: Exception) {
            e.printStackTrace()
            null
        } ?: return@withContext LocationRegionResult.Failed("暂未获取到位置信息，请检查网络或GPS信号后重试")

        val address = try {
            reverseGeocode(context, location.latitude, location.longitude)
        } catch (e: Exception) {
            e.printStackTrace()
            null
        } ?: return@withContext LocationRegionResult.Failed("位置解析失败，请稍后重试或切换手动选择")

        val fullAddressLine = buildString {
            for (i in 0..address.maxAddressLineIndex.coerceAtLeast(0)) {
                val line = address.getAddressLine(i)
                if (!line.isNullOrBlank()) {
                    append(line)
                }
            }
        }

        val resolved = matchRegionInTree(
            addressNodes = addressNodes,
            adminArea = address.adminArea,
            locality = address.locality,
            subLocality = address.subLocality,
            thoroughfare = address.thoroughfare,
            featureName = address.featureName,
            fullAddress = fullAddressLine
        ) ?: return@withContext LocationRegionResult.Failed("未能识别当前所在行政区，请切换手动选择")

        LocationRegionResult.Success(resolved)
    }

    @SuppressLint("MissingPermission")
    suspend fun getCurrentTown(context: Context): String? = withContext(Dispatchers.IO) {
        if (!hasLocationPermission(context)) return@withContext null
        return@withContext try {
            val locationManager = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
                ?: return@withContext null
            if (!LocationManagerCompat.isLocationEnabled(locationManager)) return@withContext null

            val location = fetchBestLocation(locationManager) ?: return@withContext null
            val address = reverseGeocode(context, location.latitude, location.longitude) ?: return@withContext null
            val fullAddress = address.getAddressLine(0) ?: ""

            val match = TOWN_REGEX.find(fullAddress)
            if (match != null) {
                return@withContext match.value
            }

            val subLocality = address.subLocality ?: ""
            val locality = address.locality ?: ""

            if (subLocality.isNotEmpty()) return@withContext subLocality
            if (locality.isNotEmpty()) return@withContext locality

            fullAddress.take(5).ifBlank { null }
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun fetchBestLocation(locationManager: LocationManager): Location? {
        val candidateProviders = LinkedHashSet<String>()
        try {
            candidateProviders.addAll(locationManager.getProviders(true))
        } catch (_: Exception) {
        }
        try {
            if (locationManager.allProviders.contains(LocationManager.PASSIVE_PROVIDER)) {
                candidateProviders.add(LocationManager.PASSIVE_PROVIDER)
            }
        } catch (_: Exception) {
        }

        var bestLastKnown: Location? = null
        for (provider in candidateProviders) {
            val loc = try {
                locationManager.getLastKnownLocation(provider)
            } catch (_: Exception) {
                null
            }
            if (loc != null) {
                if (bestLastKnown == null || loc.time > bestLastKnown.time) {
                    bestLastKnown = loc
                }
            }
        }

        if (bestLastKnown != null) {
            val ageMs = System.currentTimeMillis() - bestLastKnown.time
            if (ageMs in 0..FRESH_LOCATION_MAX_AGE_MS) {
                return bestLastKnown
            }
        }

        val activeProviders = buildList {
            val allProviders = try {
                locationManager.allProviders
            } catch (_: Exception) {
                emptyList()
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                allProviders.contains(LocationManager.FUSED_PROVIDER)
            ) {
                add(LocationManager.FUSED_PROVIDER)
            }
            if (allProviders.contains(LocationManager.NETWORK_PROVIDER) &&
                runCatching { locationManager.isProviderEnabled(LocationManager.NETWORK_PROVIDER) }.getOrDefault(false)
            ) {
                add(LocationManager.NETWORK_PROVIDER)
            }
            if (allProviders.contains(LocationManager.GPS_PROVIDER) &&
                runCatching { locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER) }.getOrDefault(false)
            ) {
                add(LocationManager.GPS_PROVIDER)
            }
        }.distinct()

        if (activeProviders.isEmpty()) {
            return bestLastKnown
        }

        val activeLocation = suspendCancellableCoroutine<Location?> { cont ->
            val mainHandler = Handler(Looper.getMainLooper())
            var finished = false
            lateinit var timeoutRunnable: Runnable

            val listener = object : LocationListener {
                override fun onLocationChanged(loc: Location) {
                    if (!finished) {
                        finished = true
                        mainHandler.removeCallbacks(timeoutRunnable)
                        runCatching { locationManager.removeUpdates(this) }
                        if (cont.isActive) cont.resume(loc)
                    }
                }

                @Deprecated("Deprecated in Java")
                override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
                override fun onProviderEnabled(provider: String) {}
                override fun onProviderDisabled(provider: String) {}
            }

            timeoutRunnable = Runnable {
                if (!finished) {
                    finished = true
                    runCatching { locationManager.removeUpdates(listener) }
                    if (cont.isActive) cont.resume(null)
                }
            }

            cont.invokeOnCancellation {
                finished = true
                mainHandler.removeCallbacks(timeoutRunnable)
                runCatching { locationManager.removeUpdates(listener) }
            }

            var registeredAny = false
            for (provider in activeProviders) {
                try {
                    locationManager.requestLocationUpdates(
                        provider,
                        0L,
                        0f,
                        listener,
                        Looper.getMainLooper()
                    )
                    registeredAny = true
                } catch (_: Exception) {
                }
            }

            if (registeredAny) {
                mainHandler.postDelayed(timeoutRunnable, ACTIVE_LOCATION_TIMEOUT_MS)
            } else {
                finished = true
                if (cont.isActive) cont.resume(null)
            }
        }

        return activeLocation ?: bestLastKnown
    }

    private suspend fun reverseGeocode(context: Context, lat: Double, lng: Double): Address? {
        if (!Geocoder.isPresent()) return null
        val geocoder = Geocoder(context, Locale.SIMPLIFIED_CHINESE)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            withTimeoutOrNull(GEOCODER_TIMEOUT_MS) {
                suspendCancellableCoroutine<Address?> { cont ->
                    try {
                        geocoder.getFromLocation(
                            lat,
                            lng,
                            3,
                            object : Geocoder.GeocodeListener {
                                override fun onGeocode(addresses: MutableList<Address>) {
                                    if (cont.isActive) cont.resume(addresses.firstOrNull())
                                }

                                override fun onError(errorMessage: String?) {
                                    if (cont.isActive) cont.resume(null)
                                }
                            }
                        )
                    } catch (_: Exception) {
                        if (cont.isActive) cont.resume(null)
                    }
                }
            }
        } else {
            withContext(Dispatchers.IO) {
                try {
                    @Suppress("DEPRECATION")
                    geocoder.getFromLocation(lat, lng, 3)?.firstOrNull()
                } catch (_: Exception) {
                    null
                }
            }
        }
    }

    internal fun normalizeAdminName(raw: String): String {
        var result = raw.trim()
        if (result.isEmpty()) return ""
        for (suffix in ADMIN_SUFFIXES) {
            if (result.endsWith(suffix) && result.length - suffix.length >= 2) {
                result = result.removeSuffix(suffix)
                break
            }
        }
        return result
    }

    private fun findBestMatch(nodes: List<AddressNode>, candidate: String?): AddressNode? {
        val target = candidate?.trim().orEmpty()
        if (target.isEmpty() || nodes.isEmpty()) return null

        nodes.firstOrNull { it.name == target }?.let { return it }

        val normTarget = normalizeAdminName(target)
        if (normTarget.length >= 2) {
            nodes.firstOrNull { normalizeAdminName(it.name) == normTarget }?.let { return it }
            nodes.firstOrNull { it.name.contains(normTarget) || target.contains(it.name) }?.let { return it }
            nodes.firstOrNull {
                val normNode = normalizeAdminName(it.name)
                normNode.length >= 2 && (normTarget.contains(normNode) || normNode.contains(normTarget))
            }?.let { return it }
        }
        return null
    }

    private fun findInFullText(nodes: List<AddressNode>, fullText: String): AddressNode? {
        if (fullText.isBlank() || nodes.isEmpty()) return null
        val sortedByLength = nodes.sortedByDescending { it.name.length }
        sortedByLength.firstOrNull { fullText.contains(it.name) }?.let { return it }
        sortedByLength.firstOrNull { node ->
            val norm = normalizeAdminName(node.name)
            norm.length >= 2 && fullText.contains(norm)
        }?.let { return it }
        return null
    }

    internal fun matchRegionInTree(
        addressNodes: List<AddressNode>,
        adminArea: String?,
        locality: String?,
        subLocality: String?,
        thoroughfare: String?,
        featureName: String?,
        fullAddress: String?
    ): ResolvedRegion? {
        val cleanAdmin = adminArea?.trim().orEmpty()
        val cleanLocality = locality?.trim().orEmpty()
        val cleanSubLocality = subLocality?.trim().orEmpty()
        val cleanThoroughfare = thoroughfare?.trim().orEmpty()
        val cleanFeature = featureName?.trim().orEmpty()
        val rawFull = fullAddress?.trim().orEmpty().ifBlank {
            listOf(cleanAdmin, cleanLocality, cleanSubLocality, cleanThoroughfare, cleanFeature)
                .filter { it.isNotBlank() }
                .joinToString("")
        }

        val regexTown = TOWN_REGEX.find(rawFull)?.value

        if (addressNodes.isEmpty()) {
            return buildRawFallbackRegion(cleanAdmin, cleanLocality, cleanSubLocality, regexTown, rawFull)
        }

        // Level 1: Province
        var province = findBestMatch(addressNodes, cleanAdmin)
            ?: findInFullText(addressNodes, rawFull)

        var city: AddressNode? = null
        var county: AddressNode? = null

        // Cross-tree fallback if adminArea was missing or unmatched
        if (province == null) {
            outer@ for (p in addressNodes) {
                val cities = p.children.orEmpty()
                val matchedCity = findBestMatch(cities, cleanLocality)
                if (matchedCity != null) {
                    province = p
                    city = matchedCity
                    break@outer
                }
                for (c in cities) {
                    val counties = c.children.orEmpty()
                    val matchedCounty = findBestMatch(counties, cleanSubLocality)
                        ?: findBestMatch(counties, cleanLocality)
                    if (matchedCounty != null) {
                        province = p
                        city = c
                        county = matchedCounty
                        break@outer
                    }
                }
            }
        }

        if (province == null) {
            return buildRawFallbackRegion(cleanAdmin, cleanLocality, cleanSubLocality, regexTown, rawFull)
        }

        // Level 2: City (handle municipalities like 北京市/重庆市 and 省直辖县级行政区划)
        val cityList = province.children.orEmpty()
        if (city == null && cityList.isNotEmpty()) {
            if (cityList.size == 1) {
                city = cityList.first()
            } else {
                city = findBestMatch(cityList, cleanLocality)
                if (city == null) {
                    // Check children of each city (covers 重庆市 市辖区/县 and 省直辖县级行政区划)
                    for (candidateCity in cityList) {
                        val candidateCounties = candidateCity.children.orEmpty()
                        val matchedCounty = findBestMatch(candidateCounties, cleanSubLocality)
                            ?: findBestMatch(candidateCounties, cleanLocality)
                            ?: findInFullText(candidateCounties, rawFull)
                        if (matchedCounty != null) {
                            city = candidateCity
                            county = matchedCounty
                            break
                        }
                    }
                }
                if (city == null) {
                    city = findInFullText(cityList, rawFull)
                }
            }
        }

        // Level 3: County / District
        val countyList = city?.children.orEmpty()
        if (county == null && countyList.isNotEmpty()) {
            county = findBestMatch(countyList, cleanSubLocality)
                ?: findBestMatch(countyList, cleanLocality)
                ?: findInFullText(countyList, rawFull)
        }

        // Level 4: Town / Street
        val townList = county?.children.orEmpty()
        var town: AddressNode? = null
        if (townList.isNotEmpty()) {
            town = findBestMatch(townList, regexTown)
                ?: findBestMatch(townList, cleanThoroughfare)
                ?: findBestMatch(townList, cleanFeature)
                ?: findInFullText(townList, rawFull)
        }

        val parts = listOfNotNull(
            province.name,
            city?.name,
            county?.name,
            town?.name
        )
        val fullRegion = parts.joinToString("-")
        val displayTown = town?.name ?: county?.name ?: city?.name ?: province.name

        return ResolvedRegion(
            province = province,
            city = city,
            county = county,
            town = town,
            fullRegion = fullRegion,
            displayTown = displayTown,
            detailAddress = rawFull
        )
    }

    private fun buildRawFallbackRegion(
        adminArea: String,
        locality: String,
        subLocality: String,
        regexTown: String?,
        rawFull: String
    ): ResolvedRegion? {
        val parts = listOfNotNull(
            adminArea.takeIf { it.isNotBlank() },
            locality.takeIf { it.isNotBlank() },
            subLocality.takeIf { it.isNotBlank() },
            regexTown?.takeIf { it.isNotBlank() }
        ).distinct()
        if (parts.isEmpty()) return null
        return ResolvedRegion(
            province = null,
            city = null,
            county = null,
            town = null,
            fullRegion = parts.joinToString("-"),
            displayTown = parts.last(),
            detailAddress = rawFull
        )
    }

    fun findNodesByRegionString(
        addressNodes: List<AddressNode>,
        region: String
    ): MatchedAddressNodes {
        if (addressNodes.isEmpty() || region.isBlank()) {
            return MatchedAddressNodes(null, null, null, null)
        }
        val parts = region.split("-").map { it.trim() }.filter { it.isNotEmpty() }
        if (parts.isEmpty()) return MatchedAddressNodes(null, null, null, null)

        val province = findBestMatch(addressNodes, parts.getOrNull(0)) ?: return MatchedAddressNodes(null, null, null, null)
        val cities = province.children.orEmpty()
        val city = findBestMatch(cities, parts.getOrNull(1)) ?: cities.firstOrNull()
        val counties = city?.children.orEmpty()
        val county = findBestMatch(counties, parts.getOrNull(2)) ?: counties.firstOrNull()
        val towns = county?.children.orEmpty()
        val town = findBestMatch(towns, parts.getOrNull(3)) ?: towns.firstOrNull()

        return MatchedAddressNodes(province, city, county, town)
    }

    fun defaultQingyuanNodes(addressNodes: List<AddressNode>): MatchedAddressNodes {
        if (addressNodes.isEmpty()) return MatchedAddressNodes(null, null, null, null)
        val qy = findNodesByRegionString(addressNodes, "广东省-清远市-清城区-凤城街道")
        if (qy.province != null) return qy

        val province = addressNodes.firstOrNull()
        val city = province?.children?.firstOrNull()
        val county = city?.children?.firstOrNull()
        val town = county?.children?.firstOrNull()
        return MatchedAddressNodes(province, city, county, town)
    }
}
