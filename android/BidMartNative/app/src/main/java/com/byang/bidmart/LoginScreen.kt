package com.byang.bidmart

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal val QpPaper = Color(0xFFF0EADF)
internal val QpInk = Color(0xFF1E1D18)
internal val QpInkSoft = Color(0xFF5D604E)
internal val QpOlive = Color(0xFF707650)
internal val QpMuted = Color(0xFF7B7D64)
internal val QpLine = Color(0xFF444237)
internal val QpPlaceholder = Color(0xFF958E7E)
internal val QpButton = Color(0xFF22231B)
internal val QpButtonText = Color(0xFFF3EEDD)
internal val QpArrow = Color(0xFFC9D79A)
internal val QpFooter = Color(0xFF7E7D68)
internal val QpError = Color(0xFF8F3F2D)
internal val QpSerif = FontFamily(
    Font(R.font.noto_serif_sc_bold, FontWeight.Bold),
    Font(R.font.noto_serif_sc_black, FontWeight.Black),
)

@Composable
fun QuietPaperBackdrop(image: Int, content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize().background(QpPaper)) {
        Image(
            painter = painterResource(image), contentDescription = null,
            contentScale = ContentScale.Crop, alignment = Alignment.TopCenter,
            modifier = Modifier.fillMaxSize(),
        )
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    0f to Color(0x14EFE8DB),
                    0.52f to Color(0x1AEFE8DB),
                    0.67f to Color(0xA6EFE8DB),
                    0.78f to Color(0xF0EFE8DB),
                    1f to QpPaper,
                ),
            ),
        )
        content()
    }
}

@Composable
fun LoginScreen(vm: MainViewModel) {
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    val scroll = rememberScrollState()
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val density = LocalDensity.current
    val keyboardOpen = WindowInsets.ime.getBottom(density) > 0
    val passwordFocus = remember { FocusRequester() }
    val submit = {
        if (!vm.loginBusy) {
            focus.clearFocus(); keyboard?.hide()
            vm.login(username, password)
        }
    }

    QuietPaperBackdrop(R.drawable.login_quiet_paper) {
        Column(
            Modifier.fillMaxSize().imePadding().verticalScroll(scroll).statusBarsPadding().navigationBarsPadding()
                .padding(horizontal = 25.dp),
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "BidMart", color = Color(0xFF333427), fontFamily = QpSerif,
                    fontSize = 15.5.sp, lineHeight = 22.sp, fontWeight = FontWeight.Black, letterSpacing = .18.sp,
                )
                Text(
                    "安卓版 · v${BuildConfig.VERSION_NAME}", color = QpMuted,
                    fontSize = 8.1.sp, lineHeight = 11.sp, fontWeight = FontWeight.Medium, letterSpacing = .45.sp,
                )
            }
            // The 337dp hero gap is intentional on a full-height screen. Once the IME
            // opens, collapse it so the phone/password fields stay visible above the keyboard.
            Spacer(Modifier.height(if (keyboardOpen) 18.dp else 337.dp))
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    vm.hotContent.loginKicker, color = QpOlive, fontSize = 8.4.sp, lineHeight = 9.5.sp,
                    fontWeight = FontWeight.SemiBold, letterSpacing = .8.sp, textAlign = TextAlign.Center,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(5.dp))
                Text(
                    "${vm.hotContent.loginTitle1}\n${vm.hotContent.loginTitle2}", color = QpInk, fontFamily = QpSerif,
                    fontSize = 36.sp, lineHeight = 39.5.sp, fontWeight = FontWeight.Black,
                    letterSpacing = .2.sp, textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(7.dp))
                Text(
                    vm.hotContent.loginLede, color = QpInkSoft,
                    fontSize = 11.6.sp, lineHeight = 17.sp, fontWeight = FontWeight.Normal,
                    letterSpacing = .15.sp, textAlign = TextAlign.Center,
                )
            }
            Spacer(Modifier.height(31.dp))
            QuietField(
                label = "手机号", value = username,
                onValueChange = { username = it.filter(Char::isDigit).take(11) },
                placeholder = "请输入手机号", color = QpInk,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone, imeAction = ImeAction.Next),
                keyboardActions = KeyboardActions(onNext = { passwordFocus.requestFocus() }),
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(6.dp))
            QuietField(
                label = "密码", value = password, onValueChange = { password = it },
                placeholder = "请输入密码", color = QpInk,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { submit() }),
                visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth().focusRequester(passwordFocus),
                trailing = {
                    Text(
                        if (showPassword) "隐藏" else "显示", color = Color(0xFF6E7350),
                        fontSize = 9.3.sp, lineHeight = 12.sp, fontWeight = FontWeight.Medium, letterSpacing = .35.sp,
                        modifier = Modifier.clickable(role = Role.Button) { showPassword = !showPassword }
                            .padding(start = 14.dp, top = 4.dp, bottom = 4.dp, end = 1.dp),
                    )
                },
            )
            if (vm.loginError != null) {
                Text(
                    vm.loginError ?: "", color = QpError, fontSize = 10.sp, lineHeight = 15.sp,
                    modifier = Modifier.fillMaxWidth().padding(top = 5.dp),
                )
            } else {
                Spacer(Modifier.height(0.dp))
            }
            Spacer(Modifier.height(9.dp))
            Button(
                onClick = { submit() }, enabled = !vm.loginBusy,
                shape = RectangleShape, elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = QpButton, contentColor = QpButtonText,
                    disabledContainerColor = QpButton.copy(alpha = .48f), disabledContentColor = QpButtonText.copy(alpha = .75f),
                ),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp),
                modifier = Modifier.fillMaxWidth().height(48.dp),
            ) {
                Box(Modifier.fillMaxWidth().padding(horizontal = 15.dp)) {
                    Text(
                        if (vm.loginBusy) "正在进入…" else vm.hotContent.loginButton, color = QpButtonText,
                        fontFamily = FontFamily.SansSerif, fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                        letterSpacing = .45.sp, textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.align(Alignment.Center),
                    )
                    Text("→", color = QpArrow, fontSize = 18.8.sp, fontWeight = FontWeight.Light, modifier = Modifier.align(Alignment.CenterEnd))
                }
            }
            Spacer(Modifier.height(105.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(vm.hotContent.loginFootNote, color = QpFooter, fontSize = 8.7.sp, lineHeight = 12.3.sp, letterSpacing = .25.sp)
                Text("Byang · BidMart v${BuildConfig.VERSION_NAME}", color = QpFooter, fontSize = 8.7.sp, lineHeight = 12.3.sp, letterSpacing = .25.sp)
            }
        }
    }
}

@Composable
private fun QuietField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    color: Color,
    keyboardOptions: KeyboardOptions,
    keyboardActions: KeyboardActions,
    modifier: Modifier = Modifier,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    trailing: (@Composable () -> Unit)? = null,
) {
    Column(modifier) {
        Text(label, color = Color(0xFF555545), fontSize = 9.4.sp, lineHeight = 13.4.sp, fontWeight = FontWeight.SemiBold, letterSpacing = .48.sp)
        Box(Modifier.fillMaxWidth().height(29.dp)) {
            BasicTextField(
                value = value, onValueChange = onValueChange, singleLine = true,
                textStyle = TextStyle(color = color, fontSize = 14.5.sp, lineHeight = 18.1.sp, fontWeight = FontWeight.Medium),
                cursorBrush = SolidColor(QpOlive), visualTransformation = visualTransformation,
                keyboardOptions = keyboardOptions, keyboardActions = keyboardActions,
                modifier = Modifier.fillMaxWidth().padding(end = if (trailing == null) 0.dp else 46.dp, bottom = 5.dp).align(Alignment.CenterStart),
                decorationBox = { inner ->
                    Box(contentAlignment = Alignment.CenterStart) {
                        if (value.isEmpty()) {
                            Text(placeholder, color = QpPlaceholder, fontSize = 14.5.sp, lineHeight = 18.1.sp, fontWeight = FontWeight.Medium)
                        }
                        inner()
                    }
                },
            )
            trailing?.let { Box(Modifier.align(Alignment.CenterEnd).padding(bottom = 4.dp)) { it() } }
            Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(1.55.dp).background(QpLine))
        }
    }
}
