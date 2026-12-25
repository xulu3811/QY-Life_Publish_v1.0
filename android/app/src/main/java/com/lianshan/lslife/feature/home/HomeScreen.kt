package com.qingyuan.lslife.feature.home

import android.content.Context
import android.widget.Toast
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.staggeredgrid.*
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.items

import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.qingyuan.lslife.core.model.Banner
import com.qingyuan.lslife.core.model.Post
import com.qingyuan.lslife.feature.search.AdvancedFilterBottomSheet
import com.qingyuan.lslife.ui.SessionViewModel
import com.qingyuan.lslife.ui.components.*
import com.qingyuan.lslife.ui.theme.Dimens
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.core.content.ContextCompat
import com.qingyuan.lslife.R

private data class CategoryBadgeItem(
    val id: String,
    val name: String,
    @DrawableRes val iconRes: Int,
    val badge: String? = null
)

private val page1Categories = listOf(
    CategoryBadgeItem("cat_2_service", "家政/护理", R.drawable.ic_category_service),
    CategoryBadgeItem("cat_3_repair", "便民维修", R.drawable.ic_category_repair),
    CategoryBadgeItem("cat_4_fresh", "同城生鲜", R.drawable.ic_category_fresh),
    CategoryBadgeItem("cat_5_rent", "房屋出租", R.drawable.ic_category_rent),
    CategoryBadgeItem("cat_6_sale", "二手房产", R.drawable.ic_category_sale),
    CategoryBadgeItem("cat_7_carpool", "拼车", R.drawable.ic_category_carpool),
    CategoryBadgeItem("cat_8_rental", "租车", R.drawable.ic_category_rental),
    CategoryBadgeItem("cat_10_life", "吃喝玩乐", R.drawable.ic_category_life),
    CategoryBadgeItem("cat_9_edu", "教育培训", R.drawable.ic_category_edu),
    CategoryBadgeItem("cat_1_idle", "个人闲置", R.drawable.ic_category_idle),
)

private val page2Categories = emptyList<CategoryBadgeItem>()

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun HomeScreen(
    onOpenMerchant: (String) -> Unit,
    onOpenPost: (String) -> Unit,
    onSearchClick: () -> Unit,
    onMessageClick: () -> Unit,
    onNavigateToCategory: (String) -> Unit,
    onNavigateToCategoryTab: () -> Unit = {},
    viewModel: HomeViewModel = hiltViewModel(),
    sessionViewModel: SessionViewModel = hiltViewModel(),
) {
    val unreadCount by sessionViewModel.unreadCount.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val state by viewModel.state.collectAsStateWithLifecycle()
    val gridState = rememberLazyStaggeredGridState()
    val coroutineScope = rememberCoroutineScope()

    val locationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
        onResult = { permissions ->
            val granted = permissions[Manifest.permission.ACCESS_FINE_LOCATION] == true || 
                          permissions[Manifest.permission.ACCESS_COARSE_LOCATION] == true
            if (granted) {
                coroutineScope.launch {
                    val town = com.qingyuan.lslife.core.utils.LocationHelper.getCurrentTown(context)
                    if (town != null) {
                        viewModel.updateLocation(town)
                    } else {
                        Toast.makeText(context, "自动定位失败，请手动选择", Toast.LENGTH_SHORT).show()
                        viewModel.setShowLocationPicker(true)
                    }
                }
            } else {
                Toast.makeText(context, "未获得定位权限，请手动选择", Toast.LENGTH_SHORT).show()
                viewModel.setShowLocationPicker(true)
            }
        }
    )

    // 初次启动自动请求定位或静默获取定位
    LaunchedEffect(Unit) {
        val hasFine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val hasCoarse = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (hasFine || hasCoarse) {
            val town = com.qingyuan.lslife.core.utils.LocationHelper.getCurrentTown(context)
            if (town != null) {
                viewModel.updateLocation(town)
            }
        } else {
            locationPermissionLauncher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
        }
    }

    // 搜索热词自动轮播
    var hotwordIndex by remember { mutableIntStateOf(0) }
    LaunchedEffect(state.searchHotwords) {
        if (state.searchHotwords.isNotEmpty()) {
            while (true) {
                delay(3500)
                hotwordIndex = (hotwordIndex + 1) % state.searchHotwords.size
            }
        }
    }

    if (state.showFilterBottomSheet) {
        AdvancedFilterBottomSheet(
            schema = state.currentSchema,
            categoryTree = state.categoryTree,
            selectedCategory = state.category,
            publisherType = state.publisherType,
            listingType = state.listingType,
            minPrice = state.minPrice,
            maxPrice = state.maxPrice,
            attributesFilter = state.attributesFilter,
            onPublisherTypeChange = viewModel::updatePublisherType,
            onListingTypeChange = viewModel::updateListingType,
            onCategoryChange = { c -> viewModel.onCategory(c ?: "all") },
            onPriceChange = viewModel::updatePrice,
            onAttributeToggle = viewModel::updateAttributeFilter,
            onReset = viewModel::clearAttributesFilter,
            onDismiss = { viewModel.setShowFilterBottomSheet(false) },
            onConfirm = { viewModel.setShowFilterBottomSheet(false) }
        )
    }

    if (state.showLocationPicker) {
        com.qingyuan.lslife.ui.components.AddressPickerBottomSheet(
            addressNodes = state.addressNodes,
            onDismissRequest = { viewModel.setShowLocationPicker(false) },
            onAddressSelected = { viewModel.updateLocation(it.split("-").lastOrNull() ?: it) }
        )
    }

    LaunchedEffect(gridState, state.loading, state.loadingMore, state.hasMore) {
        snapshotFlow { gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index }
            .collect { lastIndex ->
                if (lastIndex != null) {
                    val totalItems = gridState.layoutInfo.totalItemsCount
                    if (totalItems - lastIndex <= 3 && state.hasMore && !state.loading && !state.loadingMore) {
                        viewModel.loadMore()
                    }
                }
            }
    }

    val scheme = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(scheme.background)
            .statusBarsPadding()
    ) {
        // 第一层：顶部搜索与本地化头栏
        TopSearchHeaderBar(
            locationText = state.currentLocation,
            hotword = state.searchHotwords.getOrElse(hotwordIndex) { "搜索本地商户、商品、服务" },
            unreadCount = unreadCount,
            onLocationClick = {
                viewModel.setShowLocationPicker(true)
            },
            onSearchClick = onSearchClick,
            onMessageClick = onMessageClick
        )

        val tabs = listOf("首页", "同城动态")
        val pagerState = rememberPagerState(pageCount = { tabs.size })
        val coroutineScope = rememberCoroutineScope()

        PrimaryTabRow(
            selectedTabIndex = pagerState.currentPage,
            containerColor = Color.Transparent,
            contentColor = scheme.primary,
            modifier = Modifier.height(38.dp),
            indicator = {
                TabRowDefaults.SecondaryIndicator(
                    modifier = Modifier
                        .tabIndicatorOffset(pagerState.currentPage)
                        .padding(horizontal = 52.dp)
                        .clip(RoundedCornerShape(50)),
                    height = 3.dp,
                    color = scheme.primary
                )
            },
            divider = { HorizontalDivider(thickness = 0.5.dp, color = scheme.outlineVariant.copy(alpha = 0.6f)) }
        ) {
            tabs.forEachIndexed { index, title ->
                val isSelected = pagerState.currentPage == index
                Tab(
                    selected = isSelected,
                    modifier = Modifier.height(38.dp),
                    onClick = {
                        coroutineScope.launch { pagerState.animateScrollToPage(index) }
                    },
                    text = {
                        Row(verticalAlignment = Alignment.Top) {
                            Text(
                                text = title,
                                fontSize = if (isSelected) 15.sp else 14.sp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                color = if (isSelected) scheme.onSurface else scheme.onSurfaceVariant
                            )
                            if (index == 1) {
                                val infiniteTransition = rememberInfiniteTransition(label = "badge_breathing")
                                val alpha by infiniteTransition.animateFloat(
                                    initialValue = 0.4f,
                                    targetValue = 1.0f,
                                    animationSpec = infiniteRepeatable(
                                        animation = tween(1200, easing = LinearEasing),
                                        repeatMode = RepeatMode.Reverse
                                    ),
                                    label = "badge_alpha"
                                )
                                Box(
                                    modifier = Modifier
                                        .size(6.dp)
                                        .offset(x = 2.dp, y = 1.dp)
                                        .graphicsLayer { this.alpha = alpha }
                                        .background(scheme.error, CircleShape)
                                )
                            }
                        }
                    }
                )
            }
        }

        HorizontalPager(
            state = pagerState,
            modifier = Modifier.weight(1f)
        ) { page ->
            when (page) {
                0 -> {
                    PullToRefreshBox(
                        isRefreshing = state.refreshing,
                        onRefresh = viewModel::refresh,
                        modifier = Modifier.fillMaxSize()
                    ) {
                        LazyVerticalStaggeredGrid(
                            columns = StaggeredGridCells.Fixed(2),
                            state = gridState,
                            contentPadding = PaddingValues(start = Dimens.screenPadding, end = Dimens.screenPadding, top = 8.dp, bottom = Dimens.xl),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalItemSpacing = 10.dp,
                            modifier = Modifier.fillMaxSize(),
                        ) {


                            // 第三层：金刚区导航 (固定 10 宫格)
                            item(span = StaggeredGridItemSpan.FullLine) {
                                KingkongCategoryGrid(
                                    onCategoryClick = onNavigateToCategory
                                )
                            }



                            // 第五层：核心瀑布流 Tab 栏 ([推荐] [最新] [附近])
                            item(span = StaggeredGridItemSpan.FullLine) {
                                FeedTabHeader(
                                    selectedTab = state.selectedTab,
                                    onTabSelect = viewModel::onTabSelect,
                                    onFilterClick = { viewModel.setShowFilterBottomSheet(true) }
                                )
                            }

                            // 第五层：差异化卡片展示 (B端认证商家 vs C端个人)
                            if (state.loading && state.posts.isEmpty()) {
                                items(6) { SkeletonCard() }
                            } else if (state.error != null && state.posts.isEmpty()) {
                                item(span = StaggeredGridItemSpan.FullLine) { ErrorBox(state.error!!, onRetry = { viewModel.load() }) }
                            } else {
                                items(state.posts, key = { it.id }) { post ->
                                    StandardFeedCard(
                                        post = post,
                                        onClick = { onOpenPost(post.id) },
                                        onChatClick = { onOpenPost(post.id) }
                                    )
                                }

                                if (state.posts.isEmpty()) {
                                    item(span = StaggeredGridItemSpan.FullLine) {
                                        EmptyState(
                                            title = "暂无相关同城信息",
                                            subtitle = "去「发布」发一条同城服务或需求吧！",
                                            modifier = Modifier.fillMaxWidth().height(Dimens.xxl * 6),
                                        )
                                    }
                                }

                                if (state.loadingMore) {
                                    item(span = StaggeredGridItemSpan.FullLine) {
                                        Box(modifier = Modifier.fillMaxWidth().padding(vertical = Dimens.md), contentAlignment = Alignment.Center) {
                                            CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                                        }
                                    }
                                } else if (!state.hasMore && state.posts.isNotEmpty()) {
                                    item(span = StaggeredGridItemSpan.FullLine) {
                                        Box(modifier = Modifier.fillMaxWidth().padding(vertical = Dimens.lg), contentAlignment = Alignment.Center) {
                                            Text("—— 清远同城，贴心服务 ——", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                1 -> {
                    val dynamicsViewModel: DynamicsViewModel = androidx.hilt.navigation.compose.hiltViewModel()
                    CityDynamicsScreen(
                        viewModel = dynamicsViewModel,
                        onPostClick = { onOpenPost(it) },
                        onChatClick = { onOpenPost(it) } // Navigate to chat or post detail
                    )
                }
            }
        }
    }
}

/** 第一层：顶部搜索与本地化头栏（统一 12dp 边距与 M3 语义色） */
@Composable
private fun TopSearchHeaderBar(
    locationText: String,
    hotword: String,
    unreadCount: Int,
    onLocationClick: () -> Unit,
    onSearchClick: () -> Unit,
    onMessageClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Dimens.screenPadding, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // 定位切换按钮
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .clickable { onLocationClick() }
                .padding(horizontal = 2.dp, vertical = 4.dp)
                .padding(end = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Filled.LocationOn,
                contentDescription = "定位",
                tint = scheme.primary,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(2.dp))

            val rawLoc = locationText.split("-").lastOrNull() ?: locationText
            val displayLocation = rawLoc
                .replace("壮族瑶族自治", "")
                .replace("瑶族自治", "")
                .take(5)
            Text(
                text = displayLocation,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.Bold,
                color = scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Icon(
                imageVector = Icons.Filled.ArrowDropDown,
                contentDescription = null,
                tint = scheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp)
            )
        }

        // 柔和白底胶囊搜索框 + 热词轮播（全局统一 40dp 高度）
        Surface(
            modifier = Modifier
                .weight(1f)
                .height(Dimens.searchBarHeight)
                .clickable { onSearchClick() },
            shape = RoundedCornerShape(Dimens.pillRadius),
            color = scheme.surface,
            border = BorderStroke(0.5.dp, scheme.outlineVariant)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = 14.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.Search,
                    contentDescription = "搜索",
                    tint = scheme.primary,
                    modifier = Modifier.size(Dimens.searchIconSize)
                )
                Spacer(modifier = Modifier.width(8.dp))
                AnimatedContent(
                    targetState = hotword,
                    transitionSpec = {
                        slideInVertically { height -> height } + fadeIn() togetherWith
                            slideOutVertically { height -> -height } + fadeOut()
                    },
                    label = "hotwordAnimation"
                ) { targetText ->
                    Text(
                        text = targetText,
                        fontSize = Dimens.bodyText,
                        color = scheme.onSurfaceVariant,
                        fontWeight = FontWeight.Normal,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        Spacer(modifier = Modifier.width(8.dp))

        // 消息通知图标与未读红点
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .clickable { onMessageClick() },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Outlined.Notifications,
                contentDescription = "消息通知",
                tint = scheme.onSurface,
                modifier = Modifier.size(23.dp)
            )
            if (unreadCount > 0) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .offset(x = (-1).dp, y = 2.dp)
                        .background(scheme.error, CircleShape)
                        .padding(horizontal = 4.dp, vertical = 1.dp)
                ) {
                    Text(
                        text = if (unreadCount > 99) "99+" else unreadCount.toString(),
                        color = scheme.onError,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

/** 第二层：头部大 Banner 轮播 (品牌曝光位) */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun HomeBannerCarousel(
    banners: List<Banner>,
    onBannerClick: (Banner) -> Unit
) {
    val pagerState = rememberPagerState(pageCount = { banners.size })
    
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(130.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.outlineVariant)
    ) {
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxSize()
        ) { page ->
            val banner = banners[page]
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable { onBannerClick(banner) }
            ) {
                AsyncImage(
                    model = banner.imageUrl,
                    contentDescription = banner.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                // 蒙层标题
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomStart)
                        .background(Color.Black.copy(alpha = 0.45f))
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Text(
                        text = banner.title,
                        color = MaterialTheme.colorScheme.surface,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                }
            }
        }

        // 底部圆点指示器
        Row(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(8.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            repeat(banners.size) { index ->
                val active = pagerState.currentPage == index
                Box(
                    modifier = Modifier
                        .size(if (active) 12.dp else 6.dp, 6.dp)
                        .clip(CircleShape)
                        .background(if (active) MaterialTheme.colorScheme.error else Color.White.copy(alpha = 0.7f))
                )
            }
        }
    }
}

/** 第三层：金刚区导航 (严格对齐 12dp 栅格、58dp 浅底圆角托盘 + 52dp 高清紧致图标) */
@Composable
private fun KingkongCategoryGrid(
    onCategoryClick: (String) -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(Dimens.cardRadius),
        color = scheme.surface,
        border = BorderStroke(0.5.dp, scheme.outlineVariant.copy(alpha = 0.5f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            val row1 = page1Categories.take(5)
            val row2 = page1Categories.drop(5).take(5)

            Row(modifier = Modifier.fillMaxWidth()) {
                row1.forEach { cat ->
                    KingkongItemView(cat, modifier = Modifier.weight(1f)) { id ->
                        onCategoryClick(id)
                    }
                }
            }
            Spacer(modifier = Modifier.height(14.dp))
            Row(modifier = Modifier.fillMaxWidth()) {
                row2.forEach { cat ->
                    KingkongItemView(cat, modifier = Modifier.weight(1f)) { id ->
                        onCategoryClick(id)
                    }
                }
            }
        }
    }
}

@Composable
private fun KingkongItemView(
    cat: CategoryBadgeItem,
    modifier: Modifier = Modifier,
    onClick: (String) -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable { onClick(cat.id) }
            .padding(vertical = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Surface(
            modifier = Modifier.size(Dimens.kingkongTileSize),
            shape = RoundedCornerShape(16.dp),
            color = scheme.surfaceVariant.copy(alpha = 0.45f)
        ) {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                CrispDrawableIcon(
                    resId = cat.iconRes,
                    contentDescription = cat.name,
                    modifier = Modifier.size(Dimens.kingkongIconSize)
                )
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = cat.name,
            fontSize = 12.sp,
            color = scheme.onSurface,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/** 第五层：轻量化信息流筛选条（去大白卡化，与瀑布流自然融合） */
@Composable
private fun FeedTabHeader(
    selectedTab: String,
    onTabSelect: (String) -> Unit,
    onFilterClick: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val tabs = listOf(
        "RECOMMENDED" to "推荐",
        "LATEST" to "最新",
        "NEARBY" to "附近"
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(38.dp)
            .padding(horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(18.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            tabs.forEach { (key, name) ->
                val selected = selectedTab == key
                Column(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { onTabSelect(key) }
                        .padding(horizontal = 2.dp, vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = name,
                        fontSize = if (selected) 15.5.sp else 14.sp,
                        fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.Medium,
                        color = if (selected) scheme.onSurface else scheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(3.dp))
                    Box(
                        modifier = Modifier
                            .size(width = if (selected) 18.dp else 0.dp, height = 3.dp)
                            .background(scheme.primary, CircleShape)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.weight(1f))

        Surface(
            onClick = onFilterClick,
            modifier = Modifier.height(Dimens.chipHeight),
            shape = RoundedCornerShape(16.dp),
            color = scheme.surface,
            border = BorderStroke(0.5.dp, scheme.outlineVariant)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("筛选", fontSize = Dimens.chipText, fontWeight = FontWeight.Medium, color = scheme.onSurfaceVariant)
                Spacer(Modifier.width(4.dp))
                Icon(
                    imageVector = Icons.Filled.FilterList,
                    contentDescription = "筛选",
                    tint = scheme.primary,
                    modifier = Modifier.size(15.dp)
                )
            }
        }
    }
}

/** 第五层卡片：紧凑协调的商业级图文 Feed 卡片（1.55f 封面 + 单行价格/属性/区域 + 精简底栏） */
@Composable
private fun StandardFeedCard(
    post: Post,
    onClick: () -> Unit,
    onChatClick: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val priceText = remember(post.id, post.price, post.priceType, post.priceCents, post.priceMinCents, post.priceMaxCents, post.priceUnit) {
        formatFeedCardPrice(post)
    }
    val locationTag = remember(post.id, post.town, post.district) {
        formatFeedCardLocation(post)
    }
    val highlightTags = remember(post.id, post.attributes) {
        extractFeedHighlightTags(post)
    }

    Surface(
        shape = RoundedCornerShape(Dimens.feedCardRadius),
        color = scheme.surface,
        border = BorderStroke(0.5.dp, scheme.outlineVariant.copy(alpha = 0.55f)),
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
    ) {
        Column(modifier = Modifier.padding(bottom = 8.dp)) {
            val imageUrl = post.images.firstOrNull()
            if (!imageUrl.isNullOrEmpty()) {
                val resolvedUrl = resolveMediaUrl(imageUrl) ?: imageUrl
                val isPreset = isPresetCoverUrl(imageUrl)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(1.5f)
                        .background(scheme.surfaceVariant),
                    contentAlignment = Alignment.Center
                ) {
                    AsyncImage(
                        model = resolvedUrl,
                        contentDescription = post.title,
                        contentScale = ContentScale.Crop,
                        filterQuality = FilterQuality.High,
                        modifier = Modifier.fillMaxSize()
                    )
                    if (isPreset) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .padding(5.dp)
                                .background(
                                    scheme.scrim.copy(alpha = 0.50f),
                                    RoundedCornerShape(5.dp)
                                )
                                .padding(horizontal = 5.dp, vertical = 1.5.dp)
                        ) {
                            Text(
                                text = "示意图",
                                fontSize = 9.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = scheme.inverseOnSurface
                            )
                        }
                    }
                    if (post.isUrgent || post.sellerType == "MERCHANT") {
                        Row(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(5.dp),
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            if (post.sellerType == "MERCHANT") {
                                Box(
                                    modifier = Modifier
                                        .background(scheme.tertiary, RoundedCornerShape(4.dp))
                                        .padding(horizontal = 4.dp, vertical = 1.5.dp)
                                ) {
                                    Text("商家", fontSize = 8.5.sp, color = scheme.onTertiary, fontWeight = FontWeight.Bold)
                                }
                            }
                            if (post.isUrgent) {
                                Box(
                                    modifier = Modifier
                                        .background(scheme.error, RoundedCornerShape(4.dp))
                                        .padding(horizontal = 4.dp, vertical = 1.5.dp)
                                ) {
                                    Text("急", fontSize = 8.5.sp, color = scheme.onError, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
            }

            Column(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Text(
                    text = post.title.ifBlank { "同城信息" },
                    fontSize = Dimens.feedTitleText,
                    lineHeight = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = scheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )

                // 价格 + 首选属性微标签 + 乡镇合并单行，视觉精干紧凑
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            text = priceText,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = if (post.priceType == "FREE") scheme.primary else scheme.tertiary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val firstTag = highlightTags.firstOrNull()
                        if (!firstTag.isNullOrBlank()) {
                            Box(
                                modifier = Modifier
                                    .background(scheme.surfaceVariant.copy(alpha = 0.7f), RoundedCornerShape(4.dp))
                                    .padding(horizontal = 4.dp, vertical = 1.dp)
                            ) {
                                Text(
                                    text = firstTag,
                                    fontSize = 9.5.sp,
                                    color = scheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                    if (locationTag.isNotEmpty()) {
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = locationTag,
                            fontSize = 10.sp,
                            color = scheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                // 精简底栏：作者 + 紧凑联系胶囊
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 1.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val avatarUrl = post.user?.avatar ?: ""
                    val authorName = post.user?.nickname?.ifBlank { "清远用户" } ?: "清远用户"

                    GoogleAvatar(url = avatarUrl, size = 16.dp)
                    Spacer(modifier = Modifier.width(5.dp))
                    Text(
                        text = authorName,
                        fontSize = 10.5.sp,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )

                    Spacer(modifier = Modifier.width(4.dp))

                    Surface(
                        shape = RoundedCornerShape(11.dp),
                        color = scheme.primaryContainer,
                        modifier = Modifier
                            .height(22.dp)
                            .clickable { onChatClick() }
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 7.dp)
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Chat,
                                contentDescription = "联系",
                                tint = scheme.onPrimaryContainer,
                                modifier = Modifier.size(10.dp)
                            )
                            Spacer(modifier = Modifier.width(3.dp))
                            Text(
                                text = "联系",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = scheme.onPrimaryContainer
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun formatCleanAmount(v: Double): String {
    return if (v % 1.0 == 0.0) v.toLong().toString()
    else String.format(java.util.Locale.US, "%.2f", v).trimEnd('0').trimEnd('.')
}

private fun formatFeedCardPrice(post: Post): String {
    val unit = post.priceUnit?.takeIf { it.isNotBlank() }?.let { "/$it".replace("//", "/").replace("/元", "元") } ?: ""
    return when (post.priceType.uppercase()) {
        "FREE" -> "免费"
        "NEGOTIABLE" -> "面议"
        "RANGE" -> {
            val minV = post.priceMinCents?.div(100.0)
            val maxV = post.priceMaxCents?.div(100.0)
            if (minV != null && maxV != null) "¥${formatCleanAmount(minV)}~${formatCleanAmount(maxV)}$unit" else "面议"
        }
        else -> {
            val p = post.price ?: post.priceCents?.div(100.0)
            if (p != null && p > 0) "¥${formatCleanAmount(p)}$unit" else "面议"
        }
    }
}

private fun formatFeedCardLocation(post: Post): String {
    val town = post.town?.trim().orEmpty()
    if (town.isNotEmpty()) return town.take(6)
    val district = post.district?.trim().orEmpty()
        .replace("壮族瑶族自治", "")
        .replace("瑶族自治", "")
    return district.take(6)
}

private fun extractFeedHighlightTags(post: Post): List<String> {
    if (post.attributes.isEmpty()) return emptyList()
    val result = mutableListOf<String>()
    fun str(key: String): String {
        val el = post.attributes[key] as? kotlinx.serialization.json.JsonPrimitive ?: return ""
        return el.content.trim()
    }
    val priorityKeys = listOf(
        "carType" to "",
        "seats" to "座",
        "layout" to "",
        "area" to "㎡",
        "condition" to "",
        "trade_method" to "",
        "salary_range" to "",
        "service_type" to "",
        "door_fee" to "",
        "payment_method" to "",
        "target_group" to "",
        "origin" to "",
    )
    for ((k, suffix) in priorityKeys) {
        val v = str(k)
        if (v.isNotEmpty() && v != "面议") {
            val label = if (suffix.isNotEmpty() && !v.endsWith(suffix)) "$v$suffix" else v
            result.add(label.take(7))
            if (result.size >= 2) break
        }
    }
    return result
}
