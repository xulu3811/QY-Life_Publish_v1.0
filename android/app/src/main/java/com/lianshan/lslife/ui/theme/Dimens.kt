package com.qingyuan.lslife.ui.theme

import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 清远同城全局统一 4dp/8dp 视觉设计令牌 (Material 3 Design System)
 * 约束首页、分类、发布、消息、我的及全部二级页面板的尺寸、圆角、间距与字号比例一致。
 */
object Dimens {
    // ── 基础间距步进 ──
    val xs = 4.dp
    val sm = 8.dp
    val md = 12.dp
    val lg = 16.dp
    val xl = 24.dp
    val xxl = 32.dp

    // ── 页面与卡片布局栅格 ──
    val screenPadding = 12.dp
    val cardPadding = 14.dp
    val listGap = 10.dp
    val sectionGap = 10.dp

    // ── 统一圆角体系 ──
    val cardRadius = 16.dp
    val feedCardRadius = 14.dp
    val innerCardRadius = 12.dp
    val tileRadius = 16.dp
    val subTileRadius = 14.dp
    val pillRadius = 20.dp

    // ── 统一顶栏、搜索栏、按钮与胶囊尺寸 ──
    val searchBarHeight = 40.dp
    val searchIconSize = 18.dp
    val chipHeight = 32.dp
    val buttonHeight = 44.dp
    val smallButtonHeight = 32.dp
    val bottomBarHeight = 68.dp

    // ── 统一媒体缩略图与 Banner ──
    val thumbSm = 56.dp
    val thumbMd = 76.dp
    val thumbLg = 88.dp
    val bannerHeight = 160.dp

    // ── 统一图标托盘尺寸（金刚区 / 发布弹窗 / 分类面板 / 我的面板 / 菜单行） ──
    val kingkongTileSize = 56.dp
    val kingkongIconSize = 50.dp
    val categoryTileSize = 54.dp
    val categoryIconSize = 46.dp
    val profileGridTileSize = 42.dp
    val profileGridIconSize = 20.dp
    val menuRowHeight = 48.dp
    val menuRowIconBg = 34.dp
    val menuIconSize = 18.dp

    // ── 全局统一字号阶梯 ──
    val topBarTitleText = 17.sp
    val sectionTitleText = 15.sp
    val cardTitleText = 14.sp
    val feedTitleText = 13.5.sp
    val bodyText = 13.5.sp
    val menuTitleText = 14.sp
    val chipText = 12.5.sp
    val gridLabelText = 12.sp
    val metaText = 11.sp
}
