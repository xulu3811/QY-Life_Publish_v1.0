package com.qingyuan.lslife.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.automirrored.filled.*
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.SubcomposeAsyncImage
import coil.request.ImageRequest
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import java.util.concurrent.ConcurrentHashMap

private val crispBitmapCache = ConcurrentHashMap<Int, ImageBitmap>()

/**
 * 本地高精度 Drawable 渲染组件：
 * 绕过 mdpi 密度失真与 Coil 默认低精度降采样，以原始 ARGB_8888 像素 + Skia FilterQuality.High 零闪烁呈现。
 */
@Composable
fun CrispDrawableIcon(
    @DrawableRes resId: Int,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Fit,
) {
    val context = LocalContext.current
    val imageBitmap = remember(resId) {
        crispBitmapCache.getOrPut(resId) {
            val opts = BitmapFactory.Options().apply {
                inScaled = false
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            BitmapFactory.decodeResource(context.resources, resId, opts)
                .asImageBitmap()
                .also { it.prepareToDraw() }
        }
    }
    Image(
        bitmap = imageBitmap,
        contentDescription = contentDescription,
        contentScale = contentScale,
        filterQuality = FilterQuality.High,
        modifier = modifier,
    )
}

@Composable
fun CategoryIconView(
    iconUrl: String?,
    iconName: String?,
    modifier: Modifier = Modifier,
    size: Dp = 24.dp,
    tint: Color = MaterialTheme.colorScheme.primary,
    contentDescription: String? = null,
    categoryName: String? = null
) {
    val resolvedUrl = androidx.compose.runtime.remember(iconUrl, categoryName) {
        var finalIconUrl = iconUrl.takeIf { !it.isNullOrBlank() } ?: getFallbackIconUrl(categoryName)
        
        val freshV2Map = mapOf(
            "ic_category_sub_fresh_fruit" to "ic_category_sub_fresh_fruit_v5",
            "ic_category_sub_fresh_veg" to "ic_category_sub_fresh_veg_v3",
            "ic_category_sub_fresh_meat" to "ic_category_sub_fresh_meat_v3",
            "ic_category_sub_fresh_seafood" to "ic_category_sub_fresh_seafood_v3",
            "ic_category_sub_frozen_food" to "ic_category_sub_frozen_food_v3",
            "ic_category_sub_fresh_grocery" to "ic_category_sub_fresh_grocery_v3",
            "ic_category_sub_fresh_deli" to "ic_category_sub_fresh_deli_v3",
            "ic_category_sub_house_rent" to "ic_category_sub_house_rent_v4",
            "ic_category_sub_office" to "ic_category_sub_office_v4",
            "ic_category_sub_warehouse_rent" to "ic_category_sub_warehouse_rent_v5",
            "ic_category_sub_short_term_rent" to "ic_category_sub_short_term_rent_v4",
            "ic_category_sub_parking_rent" to "ic_category_sub_parking_rent_v4",
            "ic_category_sub_house_sale" to "ic_category_sub_house_sale_v5",
            "ic_category_sub_land_factory_transfer" to "ic_category_sub_land_factory_transfer_v3",
            "ic_category_sub_parking_sale" to "ic_category_sub_parking_sale_v3",
            "ic_category_sub_new_property" to "ic_category_sub_new_property_v2",
            "ic_category_sub_daily_cleaning" to "ic_category_sub_daily_cleaning_v4",
            "ic_category_sub_deep_cleaning" to "ic_category_sub_deep_cleaning_v4",
            "ic_category_sub_appliance_clean" to "ic_category_sub_appliance_clean_v10",
            "ic_category_sub_nanny_hourly" to "ic_category_sub_nanny_hourly_v3",
            "ic_category_sub_maternity_childcare" to "ic_category_sub_maternity_childcare_v3",
            "ic_category_sub_caregiving" to "ic_category_sub_caregiving_v3",
            "ic_category_sub_repair" to "ic_category_sub_repair_v2",
            "ic_category_sub_renovation" to "ic_category_sub_renovation_v2",
            "ic_category_sub_digital_repair" to "ic_category_sub_digital_repair_v2",
            "ic_category_sub_bus_construction_rent" to "ic_category_sub_bus_construction_rent_v6",
            "ic_category_sub_driving_school" to "ic_category_sub_driving_school_v3"
        )
        freshV2Map.forEach { (old, new) ->
            if (finalIconUrl == "android.resource://com.qingyuan.lslife/drawable/$old") {
                finalIconUrl = "android.resource://com.qingyuan.lslife/drawable/$new"
            }
        }

        when {
            finalIconUrl.isNullOrBlank() -> null
            finalIconUrl.startsWith("http://") || finalIconUrl.startsWith("https://") -> finalIconUrl
            finalIconUrl.startsWith("/") -> {
                val baseUrl = com.qingyuan.lslife.BuildConfig.API_BASE_URL
                    .removeSuffix("/api/")
                    .removeSuffix("/api")
                    .removeSuffix("/")
                "$baseUrl$finalIconUrl"
            }
            else -> finalIconUrl
        }
    }

    if (iconName == "all") {
        AllCategoryCustomIcon(size = size, modifier = modifier)
        return
    }

    Box(modifier = modifier.size(size), contentAlignment = Alignment.Center) {
        if (!resolvedUrl.isNullOrBlank()) {
            SubcomposeAsyncImage(
                model = ImageRequest.Builder(LocalContext.current)
                    .data(resolvedUrl)
                    .crossfade(true)
                    .build(),
                contentDescription = contentDescription,
                contentScale = ContentScale.Fit,
                filterQuality = FilterQuality.High,
                colorFilter = null, // Ensure NO monochrome tint is ever applied to 3D flat colored icons
                modifier = Modifier.size(size),
                loading = {
                    Box(modifier = Modifier.size(size), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(size * 0.6f),
                            strokeWidth = 2.dp,
                            color = tint
                        )
                    }
                },
                error = {
                    Icon(
                        imageVector = resolveVectorIcon(iconName),
                        contentDescription = contentDescription,
                        tint = tint,
                        modifier = Modifier.size(size)
                    )
                }
            )
        } else if (!iconName.isNullOrBlank() && isEmoji(iconName)) {
            Text(
                text = iconName,
                fontSize = (size.value * 0.75f).sp,
                fontWeight = FontWeight.Normal
            )
        } else {
            Icon(
                imageVector = resolveVectorIcon(iconName),
                contentDescription = contentDescription ?: iconName,
                tint = tint,
                modifier = Modifier.size(size)
            )
        }
    }
}

private fun isEmoji(str: String): Boolean {
    val trimmed = str.trim()
    if (trimmed.isEmpty()) return false
    // If it is a short string (1-4 characters) and contains no standard ASCII letters, treat as Emoji
    if (trimmed.length <= 4 && trimmed.none { it in 'a'..'z' || it in 'A'..'Z' }) {
        return true
    }
    return false
}

private fun resolveVectorIcon(name: String?): ImageVector {
    val key = name?.trim()?.lowercase() ?: ""
    return when {
        key == "all" || key == "全部" -> Icons.Filled.GridView
        key.contains("shopping-bag") || key.contains("second_hand") || key.contains("idle") || key.contains("闲置") -> Icons.Filled.ShoppingBag
        key.contains("apartment") || key.contains("building") || key.contains("secondhand_house") || key.contains("resale") || key.contains("二手房") -> Icons.Filled.Apartment
        key.contains("store") || key.contains("shop") || key.contains("shop_rent") || key.contains("commercial") || key.contains("旺铺") -> Icons.Filled.Storefront
        key.contains("home") || key.contains("house") || key.contains("housing") || key.contains("房屋") || key.contains("租售") -> Icons.Filled.Home
        key.contains("wrench") || key.contains("service") || key.contains("repair") || key.contains("maintenance") || key.contains("维修") || key.contains("水电") -> Icons.Filled.Build
        key.contains("housekeeping") || key.contains("clean") || key.contains("家政") || key.contains("保洁") -> Icons.Filled.CleaningServices
        key.contains("carpool") || key.contains("拼车") || key.contains("顺风车") -> Icons.Filled.DirectionsCar
        key.contains("rental") || key.contains("car_rental") || key.contains("租车") || key.contains("包车") || key.contains("婚车") -> Icons.Filled.CarRental
        key.contains("moving") || key.contains("shipping") || key.contains("truck") || key.contains("car") -> Icons.Filled.LocalShipping
        key.contains("apple") || key.contains("veggies") || key.contains("fruit") || key.contains("food") || key.contains("produce") || key.contains("生鲜") || key.contains("水果") || key.contains("蔬菜") -> Icons.Filled.ShoppingBasket
        key.contains("phone") || key.contains("electronics") -> Icons.Filled.Smartphone
        key.contains("laptop") || key.contains("computer") -> Icons.Filled.Laptop
        key.contains("dress") || key.contains("clothing") || key.contains("shoes") -> Icons.Filled.Checkroom
        key.contains("book") || key.contains("novel") -> Icons.AutoMirrored.Filled.MenuBook
        key.contains("sparkles") || key.contains("awesome") || key.contains("ai") -> Icons.Filled.AutoAwesome
        else -> Icons.Filled.Folder
    }
}

@Composable
fun AllCategoryCustomIcon(size: Dp, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .size(size)
            .shadow(
                elevation = 4.dp, 
                shape = RoundedCornerShape(size * 0.22f),
                spotColor = Color(0xFFE52F2F).copy(alpha = 0.5f),
                ambientColor = Color(0xFFE52F2F).copy(alpha = 0.1f)
            )
            .background(
                brush = Brush.linearGradient(
                    colors = listOf(
                        Color(0xFFFF6B6B),
                        Color(0xFFE52F2F)
                    )
                ),
                shape = RoundedCornerShape(size * 0.22f)
            ),
        contentAlignment = Alignment.Center
    ) {
        val gridSize = size * 0.55f
        val spacing = size * 0.08f
        val itemSize = (gridSize - spacing) / 2
        
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(spacing)
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(spacing)) {
                Box(modifier = Modifier.size(itemSize).background(Color.White, RoundedCornerShape(itemSize * 0.3f)))
                Box(modifier = Modifier.size(itemSize).background(Color.White, RoundedCornerShape(itemSize * 0.3f)))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(spacing)) {
                Box(modifier = Modifier.size(itemSize).background(Color.White, RoundedCornerShape(itemSize * 0.3f)))
                Box(modifier = Modifier.size(itemSize).background(Color.White, RoundedCornerShape(itemSize * 0.3f)))
            }
        }
    }
}

private fun getFallbackIconUrl(name: String?): String? {
    val key = name?.trim() ?: return null
    return when (key) {
        "数码3C", "数码 3C" -> "android.resource://com.qingyuan.lslife/drawable/ic_category_sub_3c_v2"
        "服饰箱包" -> "android.resource://com.qingyuan.lslife/drawable/ic_category_sub_clothing_v3"
        "家电家具", "家电/家具", "日用/家电" -> "android.resource://com.qingyuan.lslife/drawable/ic_category_sub_home_appliances_v2"
        "母婴儿童" -> "android.resource://com.qingyuan.lslife/drawable/ic_category_sub_baby"
        "其他闲置", "其它", "其他" -> "android.resource://com.qingyuan.lslife/drawable/ic_category_sub_other_idle_v2"
        "日常保洁" -> "android.resource://com.qingyuan.lslife/drawable/ic_category_sub_daily_cleaning_v4"
        "深度保洁", "深度/开荒保洁" -> "android.resource://com.qingyuan.lslife/drawable/ic_category_sub_deep_cleaning_v4"
        "家电清洗" -> "android.resource://com.qingyuan.lslife/drawable/ic_category_sub_appliance_clean_v10"
        "保姆钟点工", "保姆/钟点工" -> "android.resource://com.qingyuan.lslife/drawable/ic_category_sub_nanny_hourly_v3"
        "月嫂育儿", "月嫂/育儿" -> "android.resource://com.qingyuan.lslife/drawable/ic_category_sub_maternity_childcare_v3"
        "水电管道", "水电/管道" -> "android.resource://com.qingyuan.lslife/drawable/ic_category_sub_plumbing_detail_v2"
        "开锁换锁", "开锁/换锁" -> "android.resource://com.qingyuan.lslife/drawable/ic_category_sub_locksmith"
        "家电维修" -> "android.resource://com.qingyuan.lslife/drawable/ic_category_sub_repair_v2"
        "房屋修缮" -> "android.resource://com.qingyuan.lslife/drawable/ic_category_sub_renovation_v2"
        "清远鲜果", "新鲜水果" -> "android.resource://com.qingyuan.lslife/drawable/ic_category_sub_fresh_fruit_v5"
        "时令蔬菜" -> "android.resource://com.qingyuan.lslife/drawable/ic_category_sub_fresh_veg_v3"
        "清远鸡/肉禽", "肉禽蛋品" -> "android.resource://com.qingyuan.lslife/drawable/ic_category_sub_fresh_meat_v3"
        "英德红茶/干货", "粮油调味" -> "android.resource://com.qingyuan.lslife/drawable/ic_category_sub_fresh_grocery_v3"
        "整租合租", "整租/合租" -> "android.resource://com.qingyuan.lslife/drawable/ic_category_sub_house_rent_v4"
        "商铺办公", "商铺/办公" -> "android.resource://com.qingyuan.lslife/drawable/ic_category_sub_office_v4"
        "厂房仓库", "厂房/仓库出租" -> "android.resource://com.qingyuan.lslife/drawable/ic_category_sub_warehouse_rent_v5"
        "车位出租" -> "android.resource://com.qingyuan.lslife/drawable/ic_category_sub_parking_rent_v4"
        "二手住宅", "二手房出售" -> "android.resource://com.qingyuan.lslife/drawable/ic_category_sub_house_sale_v5"
        "商铺写字楼", "商铺/写字楼" -> "android.resource://com.qingyuan.lslife/drawable/ic_category_sub_office_sale_v2"
        "自建房/厂房", "厂房/土地" -> "android.resource://com.qingyuan.lslife/drawable/ic_category_sub_land_factory_transfer_v3"
        "车找人" -> "android.resource://com.qingyuan.lslife/drawable/ic_category_sub_carpool_v2"
        "人找车" -> "android.resource://com.qingyuan.lslife/drawable/ic_category_sub_passenger_v3"
        "跨城顺风车", "顺风车" -> "android.resource://com.qingyuan.lslife/drawable/ic_category_carpool"
        "顺路捎物", "顺路捎货" -> "android.resource://com.qingyuan.lslife/drawable/ic_category_sub_freight_v2"
        "自驾租车", "汽车租赁" -> "android.resource://com.qingyuan.lslife/drawable/ic_category_sub_car_rental_v3"
        "代驾包车", "商务包车" -> "android.resource://com.qingyuan.lslife/drawable/ic_category_sub_charter_bus"
        "婚庆租车", "婚车租赁" -> "android.resource://com.qingyuan.lslife/drawable/ic_category_sub_wedding_car_v2"
        "货车/工程车", "工程车租赁" -> "android.resource://com.qingyuan.lslife/drawable/ic_category_sub_bus_construction_rent_v6"
        "驾校陪练", "驾校报名" -> "android.resource://com.qingyuan.lslife/drawable/ic_category_sub_driving_school_v3"
        "职业技能", "职业/考证" -> "android.resource://com.qingyuan.lslife/drawable/ic_category_sub_vocational_certification_v2"
        "兴趣特长", "艺术/体育" -> "android.resource://com.qingyuan.lslife/drawable/ic_category_sub_arts_sports_v2"
        "农庄美食", "餐饮美食" -> "android.resource://com.qingyuan.lslife/drawable/ic_category_sub_gourmet_dining_v3"
        "休闲娱乐" -> "android.resource://com.qingyuan.lslife/drawable/ic_category_sub_recreation_entertainment_v2"
        "同城便民" -> "android.resource://com.qingyuan.lslife/drawable/ic_category_sub_agritourism_travel_v4"
        else -> null
    }
}
