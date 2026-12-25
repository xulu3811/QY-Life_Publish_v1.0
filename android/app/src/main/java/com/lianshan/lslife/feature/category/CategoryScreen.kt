package com.qingyuan.lslife.feature.category

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.qingyuan.lslife.core.model.CategoryNode
import com.qingyuan.lslife.ui.components.CategoryIconView
import com.qingyuan.lslife.ui.components.resolveMediaUrl
import com.qingyuan.lslife.ui.theme.Dimens
import kotlinx.coroutines.launch

@Composable
fun CategoryScreen(
    viewModel: DiscoverViewModel = hiltViewModel(),
    onSearchClick: () -> Unit,
    onCategoryClick: (categoryId: String) -> Unit,
    onOpenPost: (String) -> Unit
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val scheme = MaterialTheme.colorScheme
    val listState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()

    val activeIndex by remember {
        derivedStateOf { listState.firstVisibleItemIndex.coerceIn(0, (state.categoryGroups.size - 1).coerceAtLeast(0)) }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(scheme.background)
            .statusBarsPadding()
    ) {
        // 1. 精致胶囊搜索栏（与首页严格对齐 40dp 高度与 8dp 上下边距，切换零跳动）
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = Dimens.screenPadding, vertical = 8.dp)
                .height(Dimens.searchBarHeight)
                .clip(CircleShape)
                .clickable { onSearchClick() },
            shape = CircleShape,
            color = scheme.surface,
            border = BorderStroke(0.5.dp, scheme.outlineVariant)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = 14.dp)
            ) {
                Icon(
                    Icons.Filled.Search,
                    contentDescription = "搜索",
                    tint = scheme.primary,
                    modifier = Modifier.size(Dimens.searchIconSize)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "搜索本地商户、商品、服务",
                    color = scheme.onSurfaceVariant,
                    fontSize = Dimens.bodyText,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        // 2. 轻量单行大类快跳胶囊条（统一 32dp 胶囊高度与 12.5sp 字号）
        if (state.categoryGroups.isNotEmpty()) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = Dimens.screenPadding),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 10.dp)
            ) {
                itemsIndexed(state.categoryGroups, key = { _, g -> "chip_${g.category.id}" }) { index, group ->
                    val selected = activeIndex == index
                    Surface(
                        onClick = {
                            coroutineScope.launch { listState.animateScrollToItem(index) }
                        },
                        modifier = Modifier.height(Dimens.chipHeight),
                        shape = RoundedCornerShape(16.dp),
                        color = if (selected) scheme.primaryContainer else scheme.surface,
                        border = BorderStroke(
                            width = 0.5.dp,
                            color = if (selected) scheme.primary.copy(alpha = 0.45f) else scheme.outlineVariant.copy(alpha = 0.7f)
                        )
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.padding(horizontal = 12.dp)
                        ) {
                            Text(
                                text = group.category.name,
                                fontSize = Dimens.chipText,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                color = if (selected) scheme.onPrimaryContainer else scheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }

        // 3. 舒展纵向大类卡片流（统一 10dp 卡片间距与 16dp 圆角）
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = Dimens.screenPadding, end = Dimens.screenPadding, top = 2.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(Dimens.sectionGap)
        ) {
            state.categoryGroups.forEach { group ->
                item(key = group.category.id) {
                    CategoryGroupCard(
                        parentCategory = group.category,
                        subCategories = group.subCategories,
                        onCategoryClick = onCategoryClick
                    )
                }
            }
        }
    }
}

@Composable
private fun CategoryGroupCard(
    parentCategory: CategoryNode,
    subCategories: List<CategoryNode>,
    onCategoryClick: (String) -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    // 全部类目统一一排 4 个图标，确保每个模块图标尺寸与列宽完全一致
    val columns = 4

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(Dimens.cardRadius),
        color = scheme.surface,
        border = BorderStroke(0.5.dp, scheme.outlineVariant.copy(alpha = 0.55f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 10.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .width(3.5.dp)
                            .height(14.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(scheme.primary)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = parentCategory.name,
                        fontSize = Dimens.sectionTitleText,
                        fontWeight = FontWeight.Bold,
                        color = scheme.onSurface
                    )
                }

                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { onCategoryClick(parentCategory.id) }
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "全部",
                        fontSize = Dimens.chipText,
                        fontWeight = FontWeight.Medium,
                        color = scheme.primary
                    )
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = null,
                        tint = scheme.primary,
                        modifier = Modifier.size(15.dp)
                    )
                }
            }

            val rows = subCategories.chunked(columns)

            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                rows.forEach { rowItems ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        rowItems.forEach { node ->
                            ProductCategoryItem(
                                category = node,
                                modifier = Modifier.weight(1f),
                                onClick = { onCategoryClick(node.id) }
                            )
                        }
                        repeat((columns - rowItems.size).coerceAtLeast(0)) {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ProductCategoryItem(
    category: CategoryNode,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Surface(
            modifier = Modifier.size(Dimens.categoryTileSize),
            shape = RoundedCornerShape(Dimens.subTileRadius),
            color = scheme.surfaceVariant.copy(alpha = 0.45f)
        ) {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                val resolved = resolveMediaUrl(category.iconUrl)
                if (!resolved.isNullOrBlank()) {
                    AsyncImage(
                        model = resolved,
                        contentDescription = category.name,
                        modifier = Modifier.size(Dimens.categoryIconSize),
                        contentScale = ContentScale.Fit,
                        filterQuality = FilterQuality.High
                    )
                } else {
                    CategoryIconView(
                        iconUrl = category.iconUrl,
                        iconName = category.icon,
                        categoryName = category.name,
                        size = Dimens.categoryIconSize
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        Text(
            text = category.name,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = scheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

