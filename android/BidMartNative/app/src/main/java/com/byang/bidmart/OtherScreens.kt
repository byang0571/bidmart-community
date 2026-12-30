package com.byang.bidmart

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun MoreScreen(vm: MainViewModel, onLogout: () -> Unit) {
    var showPwd by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (vm.models.isEmpty() && !vm.modelsLoading) vm.loadModels()
        if (!vm.filesLoaded && !vm.filesLoading) vm.loadFiles()
    }
    val ctx = LocalContext.current
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 14.dp, end = 14.dp, top = 13.dp, bottom = 30.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        ScreenIntro("更多", "GPU 型号库、文件库、导出工具、开发者与系统信息。")
        Surface(color = BmNavy, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(48.dp).clip(CircleShape).background(Color(0xFF203448)), contentAlignment = Alignment.Center) {
                        Text((vm.user?.displayName ?: "U").take(1).uppercase(), color = BmLime, fontSize = 21.sp, fontWeight = FontWeight.ExtraBold)
                    }
                    Spacer(Modifier.width(11.dp))
                    Column(Modifier.weight(1f)) {
                        Text(vm.user?.displayName ?: "", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
                        Text("${vm.user?.roleLabel ?: ""} · @${vm.user?.username ?: ""}", color = Color(0xFF9FB2C5), fontSize = 11.sp, modifier = Modifier.padding(top = 2.dp))
                    }
                    SecondaryButton("退出登录", onClick = onLogout, tint = BmRed)
                }
                Spacer(Modifier.height(12.dp))
                Text(
                    "已同步云端账本：${vm.dashboard.total} 条有效供需 · ${vm.models.count { it.active }} 个启用型号 · ${if (vm.filesLoaded) vm.files.size.toString() else "…"} 个附件",
                    color = Color(0xFF9FB2C5), fontSize = 11.sp, lineHeight = 17.sp,
                )
                Spacer(Modifier.height(10.dp))
                SecondaryButton("修改登录密码", onClick = { showPwd = true }, modifier = Modifier.fillMaxWidth(), horizontalPadding = 8.dp)
            }
        }
        PanelCard {
            PanelHeading("管理", "全部业务模块")
            MoreRow("◈", "GPU 型号库", "新增、编辑别名、停用；B300 / GB300 / H200 / 5090 涡轮卡 / PRO 6000", "型号", { vm.goRoot(AppRoute.Models) })
            BmDivider(Color(0xFFF0F3F0)); MoreRow("▧", "文件库", "图片、视频、配置表、合同模板按供需单归档，支持预览和下载原件", "${if (vm.filesLoaded) vm.files.size else 0} 个", { vm.goRoot(AppRoute.Files) })
            BmDivider(Color(0xFFF0F3F0)); MoreRow("⇄", "智能匹配", "采购 ↔ 出售的候选匹配、分数与理由，人工确认", "${vm.matches.size} 组", { vm.goRoot(AppRoute.Matches) })
            if (vm.user?.role in listOf("superadmin", "admin")) {
                BmDivider(Color(0xFFF0F3F0)); MoreRow("⌫", "删除管理", "用户删除仅隐藏；管理员核对并二次确认后才彻底清除全部数据", "${vm.dashboard.pendingDeletions} 条", { vm.goRoot(AppRoute.Deletions) })
            }
 BmDivider(Color(0xFFF0F3F0)); MoreRow("◎", "关于与开发者", "GPU Computing Server-BidMart · 安卓 App", "Byang", { vm.goRoot(AppRoute.About) })
        }
        PanelCard {
            PanelHeading("工具", "导出与 Web 端")
            MoreRow("⇩", "导出供需列表 CSV", "下载完全部可见供需单的编号、金额与负责人，可用 Excel 打开", "CSV", { vm.exportCsv() })
            BmDivider(Color(0xFFF0F3F0)); MoreRow("↗", "打开 Web 端", "${ApiClient.BASE_URL} · 与 App 共用同一账号与云端数据", "浏览器", {
                try { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(ApiClient.BASE_URL + "/")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) { vm.notify("未找到浏览器") }
            })
        }
        PanelCard {
 PanelHeading("安卓 App · 数据同源")
            Text(
                "此 App 使用 Kotlin + Jetpack Compose 原生编写，不内嵌 WebView。所有登录、供需单、型号、居间费、附件和分享都调用 Web 端同一套自托管 API，保存后立即双向可见。",
                color = BmMuted, fontSize = 12.sp, lineHeight = 19.sp,
            )
            Spacer(Modifier.height(8.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                listOf("登录会话", "供需盘", "智能录入", "GPU 型号库", "智能匹配", "文件库", "H5 分享 / 二维码", "PDF 导出", "原生文件下载").forEach { SoftTag(it, lime = true) }
            }
        }
        Text("GPU Computing Server-BidMart · v${BuildConfig.VERSION_NAME} · Developer Byang", color = BmSubtle, fontSize = 9.5.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 5.dp))
    }
    if (showPwd) PasswordChangeDialog(vm) { showPwd = false }
}

@Composable
private fun MoreRow(glyph: String, title: String, subtitle: String, badge: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(36.dp).clip(RoundedCornerShape(9.dp)).background(Color(0xFFF1F5F0)), contentAlignment = Alignment.Center) {
            BmGlyph(glyph, tint = BmNavy, size = 19.dp)
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = BmText, fontSize = 13.5.sp, fontWeight = FontWeight.Bold)
            Text(subtitle, color = BmMuted, fontSize = 10.sp, lineHeight = 15.sp, modifier = Modifier.padding(top = 1.dp))
        }
        Spacer(Modifier.width(5.dp))
        BmPill(badge, Color(0xFFF0F4F1), BmMuted)
        Spacer(Modifier.width(3.dp))
        BmIcon("chevronRight", tint = BmSubtle, size = 18.dp)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AboutScreen(vm: MainViewModel, onLogout: () -> Unit) {
    val ctx = LocalContext.current
    var showPwd by remember { mutableStateOf(false) }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 14.dp, end = 14.dp, top = 13.dp, bottom = 30.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        ScreenIntro("关于 BidMart", "GPU Computing Server-BidMart · 安卓版 v${BuildConfig.VERSION_NAME}")
        PanelCard {
            Text("ABOUT BIDMART", color = Color(0xFF64805B), fontSize = 9.5.sp, letterSpacing = 1.2.sp, fontWeight = FontWeight.SemiBold)
            Text("把复杂的算力供需，\n做成清晰、可信的\n交易信息流。", style = MaterialTheme.typography.headlineMedium, color = BmText, lineHeight = 33.sp, modifier = Modifier.padding(top = 8.dp))
            Text(
                "GPU Computing Server-BidMart 是面向 GPU 服务器与加速卡交易团队的供需工作台：从微信原文的智能识别，到独立编号、多币种金额与居间费结构化、居间费承担方区分、自动匹配、附件下载、分享与 PDF。",
                color = BmMuted, fontSize = 12.sp, lineHeight = 19.sp, modifier = Modifier.padding(top = 8.dp),
            )
            Spacer(Modifier.height(10.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("GPU 型号库", "4 种币种", "多端同步", "安卓 App").forEach { SoftTag(it, lime = true) }
            }
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                SecondaryButton("打开 Web 端 ↗", onClick = {
                    try { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(ApiClient.BASE_URL + "/")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) { vm.notify("未找到浏览器") }
                }, modifier = Modifier.fillMaxWidth(), horizontalPadding = 6.dp)
            }
        }
        Surface(color = BmNavy, shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(18.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Surface(color = BmLime, shape = CircleShape, modifier = Modifier.size(102.dp)) {
                        Image(
                            painter = painterResource(R.drawable.byang_avatar), contentDescription = "开发者 Byang 的头像",
                            modifier = Modifier.padding(3.dp).clip(CircleShape),
                        )
                    }
                    Spacer(Modifier.width(15.dp))
                    Column {
                        Text("Byang", color = Color.White, fontSize = 37.sp, fontWeight = FontWeight.ExtraBold, lineHeight = 40.sp)
                        Text("DEVELOPER · BIDMART", color = BmLime, fontSize = 9.5.sp, letterSpacing = 1.1.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 4.dp))
                        Text("开发者 · 产品设计与开发", color = Color(0xFF8DA2B7), fontSize = 10.5.sp, modifier = Modifier.padding(top = 3.dp))
                    }
                }
                Spacer(Modifier.height(15.dp))
                Surface(color = Color(0x13C8F45A), shape = RoundedCornerShape(0.dp, 9.dp, 9.dp, 0.dp), modifier = Modifier.fillMaxWidth()) {
                    Text("“让每一条 GPU 供需信息，都有编号、有依据、有下一步。”\nBidMart 由 Byang 设计与开发。", color = Color(0xFFC7D7E4), fontSize = 12.sp, lineHeight = 21.sp, modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp))
                }
                Spacer(Modifier.height(13.dp))
                Text("当前账号：${vm.user?.displayName ?: ""} · @${vm.user?.username ?: ""}（${vm.user?.roleLabel ?: ""}）", color = Color(0xFF8FA7BC), fontSize = 10.5.sp)
                Spacer(Modifier.height(9.dp))
                SecondaryButton("修改登录密码", onClick = { showPwd = true }, modifier = Modifier.fillMaxWidth(), horizontalPadding = 8.dp)
                Spacer(Modifier.height(7.dp))
                SecondaryButton("退出登录", onClick = onLogout, tint = BmRed, modifier = Modifier)
            }
        }
        PanelCard {
            PanelHeading("安卓 App 端")
            Text(
                "UI 使用 Kotlin + Jetpack Compose 原生声明式框架，不依赖 WebView。登录会话保存在系统私有存储；业务数据全部通过所配置的自托管服务 API 访问。\n\n智能匹配、型号别名、金额与原始消息的原样保存都在服务端完成，因此 Android 与 Web 看到的是同一份实时数据。",
                color = BmMuted, fontSize = 12.sp, lineHeight = 19.sp,
            )
        }
        PanelCard {
            PanelHeading("更新与版本")
            Text(
                "当前版本 v${BuildConfig.VERSION_NAME} · 内容版本 ${vm.hotVersion}",
                color = BmText, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
            )
            if (vm.hotNotes.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                vm.hotNotes.forEach { note ->
                    Text("· $note", color = BmMuted, fontSize = 11.5.sp, lineHeight = 18.sp)
                }
            }
            Text(
                "更新说明由服务端下发。文案、公告等界面内容会先走热更新，立即生效、无需安装；只有涉及原生代码的改动才需要下载新的安装包。",
                color = BmMuted, fontSize = 11.5.sp, lineHeight = 18.sp, modifier = Modifier.padding(top = 7.dp),
            )
            Spacer(Modifier.height(9.dp))
            SecondaryButton(
                if (vm.updateChecking) "正在检查…" else "检查更新",
                onClick = { vm.checkAppUpdate(true) }, enabled = !vm.updateChecking,
            )
        }
        Text("Developer Byang · GPU Computing Server-BidMart · Community Edition", color = BmSubtle, fontSize = 9.5.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 5.dp))
    }
    if (showPwd) PasswordChangeDialog(vm) { showPwd = false }
}

@Composable
private fun PasswordField(label: String, value: String, onChange: (String) -> Unit, placeholder: String) {
    Column {
        Text(label, color = BmMuted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(bottom = 3.dp))
        OutlinedTextField(
            value = value, onValueChange = onChange, singleLine = true, modifier = Modifier.fillMaxWidth(),
            placeholder = { Text(placeholder, color = BmSubtle, fontSize = 12.sp) },
            visualTransformation = PasswordVisualTransformation(),
            shape = RoundedCornerShape(9.dp),
            colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Color(0xFF9FC65A), unfocusedBorderColor = BmLine, focusedContainerColor = Color.White, unfocusedContainerColor = Color.White, cursorColor = BmNavy),
        )
    }
}

@Composable
private fun PasswordChangeDialog(vm: MainViewModel, onDismiss: () -> Unit) {
    var current by remember { mutableStateOf("") }
    var newPassword by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    val loading = vm.busyAction == "change_password"
    AlertDialog(
        onDismissRequest = { if (!loading) onDismiss() }, containerColor = BmCard,
        title = { Text("修改登录密码") },
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("当前账号：${vm.user?.displayName ?: ""} · ${vm.user?.phone ?: vm.user?.username ?: ""}。修改后下次登录请使用新密码。", color = BmMuted, fontSize = 11.5.sp, lineHeight = 17.sp)
                PasswordField("当前密码 *", current, { current = it; error = null }, "请输入当前登录密码")
                PasswordField("新密码 *", newPassword, { newPassword = it; error = null }, "至少 8 位，不能与当前密码相同")
                PasswordField("确认新密码 *", confirm, { confirm = it; error = null }, "再次输入新密码")
                if (error != null) Text(error ?: "", color = BmRed, fontSize = 11.5.sp)
            }
        },
        confirmButton = {
            TextButton(enabled = !loading, onClick = {
                error = when {
                    current.isBlank() -> "请输入当前密码"
                    newPassword.length < 8 -> "新密码至少 8 位"
                    newPassword.length > 128 -> "新密码不能超过 128 位"
                    newPassword != confirm -> "两次输入的新密码不一致"
                    newPassword == current -> "新密码不能与当前密码相同"
                    else -> null
                }
                if (error == null) vm.changePassword(current, newPassword) { onDismiss() }
            }) { Text(if (loading) "正在修改…" else "确认修改", color = Color(0xFF486811), fontWeight = FontWeight.Bold) }
        },
        dismissButton = { TextButton(enabled = !loading, onClick = onDismiss) { Text("取消", color = BmMuted) } },
    )
}
