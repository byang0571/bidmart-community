package com.byang.bidmart

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.widget.MediaController
import android.widget.VideoView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.SnackbarDuration
import androidx.compose.ui.text.input.KeyboardType
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.core.view.WindowCompat
import kotlinx.coroutines.launch

@Composable
fun BidMartApp(vm: MainViewModel = viewModel()) {
    val snackbar = remember { SnackbarHostState() }
    val view = LocalView.current
    val context = LocalContext.current
    val useDarkStatusIcons = !vm.booting && (vm.user == null || vm.showOnboarding)
    SideEffect {
        val window = view.context.findActivity()?.window ?: context.findActivity()?.window ?: return@SideEffect
        WindowCompat.getInsetsController(window, view).apply {
            isAppearanceLightStatusBars = useDarkStatusIcons
            isAppearanceLightNavigationBars = true
        }
    }
    LaunchedEffect(vm.message) {
        val m = vm.message
        if (m != null && vm.user != null) {
            snackbar.showSnackbar(m, duration = SnackbarDuration.Short)
            vm.consumeMessage()
        }
    }
    when {
        vm.booting -> BootSplash()
        vm.user == null -> LoginScreen(vm)
        vm.showOnboarding -> OnboardingScreen(vm)
        else -> MainShell(vm, snackbar)
    }
    vm.preview?.let { PreviewDialog(it, vm) }
    if (!vm.booting && vm.user != null && !vm.showOnboarding) vm.exportedPdf?.let { ExportedPdfDialog(it, vm) }
    if (!vm.booting && vm.user != null && !vm.showOnboarding) AppUpdateDialog(vm)
    if (!vm.booting && vm.user != null && !vm.showOnboarding) vm.pdfExportProgress?.let { PdfExportProgressDialog(it) }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Composable
private fun BootSplash() {
    Box(Modifier.fillMaxSize().background(BmNavy3), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Surface(color = BmLime, shape = RoundedCornerShape(16.dp), modifier = Modifier.size(58.dp)) {
                Box(contentAlignment = Alignment.Center) { Text("B", color = BmNavy, fontSize = 38.sp, fontWeight = FontWeight.Black) }
            }
            Spacer(Modifier.height(13.dp))
            Text("BidMart", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.ExtraBold)
            Text("GPU Computing Server", color = Color(0xFF8FA3B8), fontSize = 10.sp, letterSpacing = 1.3.sp)
            Spacer(Modifier.height(28.dp))
            androidx.compose.material3.CircularProgressIndicator(color = BmLime, strokeWidth = 2.5.dp, modifier = Modifier.size(24.dp))
        }
    }
}

@Composable
private fun BrandMark(size: Int = 32) {
    Surface(color = BmLime, shape = RoundedCornerShape((size * 0.29f).dp), modifier = Modifier.size(size.dp)) {
        Box(contentAlignment = Alignment.Center) { Text("B", color = BmNavy, fontSize = (size * 0.64f).sp, fontWeight = FontWeight.Black) }
    }
}

private fun routeTitle(r: AppRoute): String = when (r) {
    AppRoute.Listings -> "供需盘"
    is AppRoute.Detail -> "供需详情"
    is AppRoute.Intake -> if (r.editId != null) "编辑供需单" else "智能录入"
    AppRoute.Matches -> "智能匹配"
    AppRoute.Files -> "文件库"
    AppRoute.Deletions -> "删除管理"
    AppRoute.Models -> "GPU 型号库"
    AppRoute.About -> "关于与开发者"
    AppRoute.More -> "更多"
    is AppRoute.Share -> "分享设置"
}

private fun bottomTabFor(r: AppRoute): String = when (r) {
    AppRoute.Listings -> "listings"
    AppRoute.Matches -> "matches"
    is AppRoute.Intake -> "intake"
    AppRoute.Files -> "files"
    AppRoute.More, AppRoute.Models, AppRoute.About, AppRoute.Deletions -> "more"
    else -> ""
}
private fun showBottomBar(r: AppRoute): Boolean = when (r) {
    is AppRoute.Detail, is AppRoute.Share -> false
    is AppRoute.Intake -> r.editId == null
    else -> true
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MainShell(vm: MainViewModel, snackbar: SnackbarHostState) {
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    var confirmLogout by remember { mutableStateOf(false) }
    val isRoot = showBottomBar(vm.route) && vm.route !is AppRoute.Intake
    val keyboardOpen = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    BackHandler(enabled = vm.canGoBack) { vm.back() }
    ModalNavigationDrawer(
        drawerState = drawerState,
        gesturesEnabled = isRoot,
        drawerContent = {
            DrawerContent(vm, onNavigate = { r ->
                scope.launch { drawerState.close() }
                vm.goRoot(r)
            }, onLogout = {
                scope.launch { drawerState.close() }
                confirmLogout = true
            })
        },
    ) {
        Scaffold(
            // Keep a small breathing gap above the IME so a focused field's outline is
            // never flush with the keyboard edge.
            modifier = Modifier.fillMaxSize().imePadding()
                .padding(bottom = if (keyboardOpen) 10.dp else 0.dp),
            containerColor = BmBg,
            topBar = {
                TopAppBar(
                    title = {
                        // Keep the page name and the system English name on the same
                        // optical line (the old two-line stack made the back/menu
                        // button look vertically off-centre and wasted a line).
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                routeTitle(vm.route), color = Color.White, fontSize = 18.sp,
                                fontWeight = FontWeight.ExtraBold, maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                "GPU Computing Server-BidMart", color = Color(0xFF8FA3B8),
                                fontSize = 9.sp, letterSpacing = 0.25.sp,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    },
                    navigationIcon = {
                        if (vm.canGoBack) {
                            IconButton(onClick = { vm.back() }) {
                                BmIcon("back", contentDescription = "返回", tint = Color.White, size = 22.dp)
                            }
                        } else {
                            IconButton(onClick = { scope.launch { drawerState.open() } }) {
                                BmIcon("menu", contentDescription = "打开导航", tint = Color.White, size = 22.dp)
                            }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = BmNavy, titleContentColor = Color.White, navigationIconContentColor = Color.White),
                )
            },
            bottomBar = {
                if (showBottomBar(vm.route) && !keyboardOpen) BottomNav(vm)
            },
            snackbarHost = { SnackbarHost(snackbar) },
        ) { padding ->
            Column(Modifier.padding(padding).fillMaxSize()) {
                if (vm.shouldShowHotNotice) {
                    Surface(color = Color(0xFFF2FAD8), modifier = Modifier.fillMaxWidth()) {
                        Row(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                if (vm.hotContent.noticeTitle.isNotBlank()) {
                                    Text(vm.hotContent.noticeTitle, color = Color(0xFF4A6A11), fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = .5.sp)
                                }
                                Text(vm.hotContent.noticeBody, color = Color(0xFF43611B), fontSize = 11.5.sp, lineHeight = 17.sp)
                            }
                            Text(
                                "知道了", color = Color(0xFF4A6A11), fontSize = 10.5.sp, fontWeight = FontWeight.Bold,
                                modifier = Modifier.clickable { vm.dismissHotNotice() }.padding(start = 12.dp, top = 8.dp, bottom = 8.dp),
                            )
                        }
                    }
                }
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    when (val r = vm.route) {
                        AppRoute.Listings -> ListingsScreen(vm)
                        is AppRoute.Detail -> DetailScreen(vm, r.id)
                        is AppRoute.Intake -> IntakeScreen(vm, r.editId)
                        AppRoute.Matches -> MatchesScreen(vm)
                        AppRoute.Files -> FilesScreen(vm)
                        AppRoute.Deletions -> DeletionAdminScreen(vm)
                        AppRoute.Models -> ModelsScreen(vm)
                        AppRoute.About -> AboutScreen(vm, onLogout = { confirmLogout = true })
                        AppRoute.More -> MoreScreen(vm, onLogout = { confirmLogout = true })
                        is AppRoute.Share -> ShareScreen(vm, r.listingId)
                    }
                }
            }
        }
    }
    if (confirmLogout) {
        AlertDialog(
            onDismissRequest = { confirmLogout = false },
            title = { Text("退出登录") },
            text = { Text("确定退出当前账号 ${vm.user?.displayName ?: ""} 吗？") },
            confirmButton = { TextButton(onClick = { confirmLogout = false; vm.logout() }) { Text("退出", color = BmRed) } },
            dismissButton = { TextButton(onClick = { confirmLogout = false }) { Text("取消") } },
            containerColor = BmCard,
        )
    }
}

@Composable
private fun DrawerContent(vm: MainViewModel, onNavigate: (AppRoute) -> Unit, onLogout: () -> Unit) {
    val items = mutableListOf(
        Triple("listings", "供需盘", AppRoute.Listings),
        Triple("intake", "智能录入", AppRoute.Intake(null)),
        Triple("matches", "智能匹配", AppRoute.Matches),
        Triple("files", "文件库", AppRoute.Files),
        Triple("models", "GPU 型号库", AppRoute.Models),
        Triple("about", "关于与开发者", AppRoute.About),
    )
    if (vm.user?.role in listOf("superadmin", "admin")) items.add(items.lastIndex, Triple("shield", "删除管理", AppRoute.Deletions))
    ModalDrawerSheet(drawerContainerColor = BmNavy3, drawerShape = RoundedCornerShape(topEnd = 22.dp, bottomEnd = 22.dp), modifier = Modifier.width(300.dp)) {
        Column(Modifier.fillMaxHeight().verticalScroll(rememberScrollState()).padding(top = 10.dp, bottom = 14.dp)) {
            Column(Modifier.statusBarsPadding().padding(horizontal = 19.dp, vertical = 15.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BrandMark(34)
                    Spacer(Modifier.width(9.dp))
                    Column {
                        Text("BidMart", color = Color.White, fontSize = 21.sp, fontWeight = FontWeight.ExtraBold)
                        Text("GPU COMPUTING SERVER", color = Color(0xFF8195AA), fontSize = 8.sp, letterSpacing = 1.1.sp)
                    }
                }
                Spacer(Modifier.height(15.dp))
                Text("工作台", color = Color(0xFF60738A), fontSize = 10.sp, letterSpacing = 1.sp, modifier = Modifier.padding(start = 8.dp, bottom = 5.dp))
            }
            items.forEach { (iconName, label, target) ->
                val selected = when (target) {
                    AppRoute.Listings -> vm.route == AppRoute.Listings || vm.route is AppRoute.Detail
                    is AppRoute.Intake -> vm.route is AppRoute.Intake
                    AppRoute.Matches -> vm.route == AppRoute.Matches
                    AppRoute.Files -> vm.route == AppRoute.Files
                    AppRoute.Deletions -> vm.route == AppRoute.Deletions
                    AppRoute.Models -> vm.route == AppRoute.Models
                    AppRoute.About -> vm.route == AppRoute.About
                    else -> false
                }
                DrawerRow(iconName, label, selected) { onNavigate(target) }
            }
            Spacer(Modifier.height(9.dp))
            HorizontalDivider(color = Color(0xFF253447), modifier = Modifier.padding(horizontal = 18.dp))
            Spacer(Modifier.height(9.dp))
            Column(Modifier.padding(horizontal = 18.dp)) {
                Surface(color = Color(0xFF152437), shape = RoundedCornerShape(12.dp)) {
                    Column(Modifier.padding(12.dp)) {
                        Text("多币种 · 多型号", color = Color(0xFFD6E8B2), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(3.dp))
                        Text("支持 B300 / GB300 / H200 / 5090 涡轮卡 / PRO 6000，可随时新增。", color = Color(0xFF99ADBE), fontSize = 10.sp, lineHeight = 16.sp)
                    }
                }
                Spacer(Modifier.height(14.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(34.dp).clip(CircleShape).background(Color(0xFF203448)), contentAlignment = Alignment.Center) {
                        Text((vm.user?.displayName ?: "U").take(1).uppercase(), color = BmLime, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    }
                    Spacer(Modifier.width(9.dp))
                    Column(Modifier.weight(1f)) {
                        Text(vm.user?.displayName.orEmpty(), color = Color(0xFFEDF4FA), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        Text("${vm.user?.roleLabel ?: ""} · BidMart", color = Color(0xFF7C91A7), fontSize = 9.5.sp)
                    }
                    TextButton(onClick = onLogout, contentPadding = PaddingValues(horizontal = 4.dp)) { Text("退出", color = Color(0xFF8FA8BF), fontSize = 11.sp) }
                }
            }
        }
    }
}

@Composable
private fun DrawerRow(iconName: String, label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp).clip(RoundedCornerShape(10.dp))
            .background(if (selected) Color(0x2EC8F45A) else Color.Transparent)
            .clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(25.dp), contentAlignment = Alignment.CenterStart) {
            BmIcon(iconName, tint = if (selected) BmLime else Color(0xFF9CACC0), size = 18.dp)
        }
        Text(label, color = if (selected) Color(0xFFF8FFE7) else Color(0xFF9CACC0), fontSize = 14.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
    }
}

@Composable
private fun BottomNav(vm: MainViewModel) {
    val selected = bottomTabFor(vm.route)
    data class Nav(val id: String, val iconName: String, val label: String, val route: AppRoute)
    val items = listOf(
        Nav("listings", "listings", "供需", AppRoute.Listings),
        Nav("matches", "matches", "匹配", AppRoute.Matches),
        Nav("intake", "intake", "录入", AppRoute.Intake(null)),
        Nav("files", "files", "文件", AppRoute.Files),
        Nav("more", "more", "更多", AppRoute.More),
    )
    NavigationBar(containerColor = Color.White, tonalElevation = 0.dp) {
        items.forEach { nav ->
            NavigationBarItem(
                selected = selected == nav.id,
                onClick = {
                    if (nav.route is AppRoute.Intake) {
                        if (vm.route is AppRoute.Intake) {
                            // already on intake, keep draft
                        } else vm.goRoot(nav.route)
                    } else vm.goRoot(nav.route)
                },
                icon = { BmIcon(nav.iconName, size = 22.dp) },
                label = { Text(nav.label, fontSize = 10.sp) },
                colors = NavigationBarItemDefaults.colors(
                    selectedIconColor = BmNavy, selectedTextColor = BmNavy,
                    indicatorColor = BmLime, unselectedIconColor = Color(0xFF8F9DA9), unselectedTextColor = Color(0xFF8F9DA9),
                ),
            )
        }
    }
}

@Composable
private fun PreviewDialog(preview: PreviewState, vm: MainViewModel) {
    Dialog(onDismissRequest = { vm.closePreview() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxWidth().padding(horizontal = 12.dp).heightIn(max = 760.dp), color = BmCard, shape = RoundedCornerShape(18.dp)) {
            Column(Modifier.padding(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(preview.title, style = MaterialTheme.typography.titleSmall, color = BmText, maxLines = 1, modifier = Modifier.weight(1f))
                    IconButton(onClick = { vm.closePreview() }) { BmIcon("x", contentDescription = "关闭预览", tint = BmMuted, size = 20.dp) }
                }
                when {
                    preview.loading -> Box(Modifier.fillMaxWidth().height(230.dp), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            androidx.compose.material3.CircularProgressIndicator(color = BmNavy, strokeWidth = 2.5.dp)
                            Spacer(Modifier.height(9.dp)); Text("正在加载预览…", color = BmMuted, fontSize = 12.sp)
                        }
                    }
                    preview.error != null -> Column(Modifier.fillMaxWidth().padding(vertical = 26.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("无法预览", style = MaterialTheme.typography.titleMedium, color = BmText)
                        Spacer(Modifier.height(5.dp)); Text(preview.error, color = BmMuted, fontSize = 12.sp)
                        Spacer(Modifier.height(12.dp)); SecondaryButton("关闭", onClick = { vm.closePreview() })
                    }
                    preview.content is PreviewContent.Image -> {
                        val img = (preview.content as PreviewContent.Image).bitmap
                        Image(bitmap = img.asImageBitmap(), contentDescription = preview.title, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxWidth().heightIn(max = 560.dp))
                    }
                    preview.content is PreviewContent.Pdf -> {
                        val pages = (preview.content as PreviewContent.Pdf).pages
                        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 580.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(pages.size) { i ->
                                Image(bitmap = pages[i].asImageBitmap(), contentDescription = "PDF 第 ${i + 1} 页", contentScale = ContentScale.FillWidth, modifier = Modifier.fillMaxWidth())
                            }
                        }
                        Spacer(Modifier.height(5.dp))
                        Text("PDF 共 ${pages.size} 页（最多预览前 5 页）；原件请使用下载按钮。", color = BmSubtle, fontSize = 10.sp)
                    }
                    preview.content is PreviewContent.Video -> {
                        val path = (preview.content as PreviewContent.Video).path
                        androidx.compose.ui.viewinterop.AndroidView(
                            factory = { ctx ->
                                VideoView(ctx).apply {
                                    setMediaController(MediaController(ctx).also { it.setAnchorView(this) })
                                    setVideoPath(path)
                                    setOnPreparedListener { mp -> mp.isLooping = false; start() }
                                }
                            },
                            update = { view ->
                                if (view.tag != path) { view.tag = path; view.setVideoPath(path); view.requestFocus() }
                            },
                            onRelease = { it.stopPlayback() },
                            modifier = Modifier.fillMaxWidth().height(260.dp),
                        )
                    }
                    else -> Spacer(Modifier.height(10.dp))
                }
            }
        }
    }
}
