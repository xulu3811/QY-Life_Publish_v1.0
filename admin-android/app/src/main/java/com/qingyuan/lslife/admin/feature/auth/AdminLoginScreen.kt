package com.qingyuan.lslife.admin.feature.auth

import android.app.Activity
import android.net.Uri
import android.security.KeyChain
import android.security.keystore.KeyProperties
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingyuan.lslife.admin.BuildConfig
import com.qingyuan.lslife.admin.core.security.ClientCertSource
import com.qingyuan.lslife.admin.core.security.ClientCertStatus
import com.qingyuan.lslife.admin.core.security.DeviceSecurityReport
import com.qingyuan.lslife.admin.ui.LoginUiState
import com.qingyuan.lslife.admin.ui.components.SectionCard
import com.qingyuan.lslife.admin.ui.components.StatusPill

@Composable
fun AdminLoginScreen(
    state: LoginUiState,
    securityReport: DeviceSecurityReport,
    clientCertStatus: ClientCertStatus,
    certMessage: String?,
    sessionMessage: String?,
    hasExistingSession: Boolean = false,
    onClearSessionMessage: () -> Unit,
    onClearCertMessage: () -> Unit,
    onImportP12: (Uri, String) -> Unit,
    onBindKeyChainAlias: (String) -> Unit,
    onClearCert: () -> Unit,
    onLogin: (username: String, password: String, totp: String?) -> Unit,
    onBackToCredentials: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val context = LocalContext.current
    var username by remember { mutableStateOf("qy_admin") }
    var password by remember { mutableStateOf("") }
    var totp by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }

    var pendingP12Uri by remember { mutableStateOf<Uri?>(null) }
    var p12Password by remember { mutableStateOf("") }

    val p12PickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            pendingP12Uri = uri
            p12Password = ""
        }
    }

    if (pendingP12Uri != null) {
        AlertDialog(
            onDismissRequest = { pendingP12Uri = null },
            title = { Text("输入设备证书密码", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "请输入该 .p12 硬件证书包的导入密码（密码记录于本地 D:\\QY-life-Key\\admin_mtls\\credentials.txt）。",
                        fontSize = 13.sp,
                        color = scheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = p12Password,
                        onValueChange = { p12Password = it },
                        label = { Text("证书密码") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = p12Password.isNotEmpty(),
                    onClick = {
                        val uri = pendingP12Uri
                        pendingP12Uri = null
                        if (uri != null) {
                            onImportP12(uri, p12Password)
                        }
                    }
                ) {
                    Text("校验证书并绑定")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingP12Uri = null }) {
                    Text("取消")
                }
            }
        )
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = scheme.background
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Spacer(modifier = Modifier.height(12.dp))

            Surface(
                shape = RoundedCornerShape(20.dp),
                color = scheme.primary,
                modifier = Modifier.size(68.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Filled.Shield,
                        contentDescription = null,
                        tint = scheme.onPrimary,
                        modifier = Modifier.size(36.dp)
                    )
                }
            }

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = "清远运营台",
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold,
                    color = scheme.onBackground
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "原生加密管理终端 · v${BuildConfig.VERSION_NAME}",
                    fontSize = 13.sp,
                    color = scheme.onSurfaceVariant
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatusPill(
                    text = if (clientCertStatus.bound) "mTLS 证书已绑定" else "未绑定硬件证书",
                    containerColor = if (clientCertStatus.bound) scheme.primaryContainer else scheme.errorContainer,
                    contentColor = if (clientCertStatus.bound) scheme.onPrimaryContainer else scheme.onErrorContainer
                )
                StatusPill(
                    text = if (securityReport.isClean) "终端环境安全" else "环境告警",
                    containerColor = if (securityReport.isClean) scheme.secondaryContainer else scheme.errorContainer,
                    contentColor = if (securityReport.isClean) scheme.onSecondaryContainer else scheme.onErrorContainer
                )
            }

            // 三终端硬件证书绑定卡片（mTLS）
            SectionCard(contentPadding = PaddingValues(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.VerifiedUser,
                            contentDescription = null,
                            tint = if (clientCertStatus.bound) scheme.primary else scheme.error,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = "三终端硬件证书认证（mTLS）",
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp,
                            color = scheme.onSurface
                        )
                    }
                    if (clientCertStatus.bound) {
                        TextButton(onClick = onClearCert) {
                            Text("解绑", fontSize = 12.sp, color = scheme.error)
                        }
                    }
                }

                Text(
                    text = "当前识别硬件：${clientCertStatus.currentHardware}",
                    fontSize = 12.sp,
                    color = scheme.onSurfaceVariant
                )

                if (clientCertStatus.bound) {
                    val sourceLabel = when (clientCertStatus.source) {
                        ClientCertSource.PKCS12_VAULT -> "保险箱加密 .p12"
                        ClientCertSource.ANDROID_KEYCHAIN -> "系统 KeyChain"
                        ClientCertSource.NONE -> "-"
                    }
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = scheme.primaryContainer.copy(alpha = 0.45f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = "已授权终端：${clientCertStatus.deviceLabel}",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = scheme.onPrimaryContainer
                            )
                            Text(
                                text = "来源：$sourceLabel · 指纹 ${clientCertStatus.fingerprintShort}",
                                fontSize = 11.sp,
                                color = scheme.onPrimaryContainer.copy(alpha = 0.85f)
                            )
                        }
                    }
                } else {
                    if (hasExistingSession) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = scheme.tertiaryContainer,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "检测到您已有登录会话，请先完成本机硬件证书绑定（若已在系统安装证书请点「系统 KeyChain」，或直接点「导入 .p12 证书」），绑定成功后将自动进入运营台。",
                                fontSize = 12.sp,
                                color = scheme.onTertiaryContainer,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    } else {
                        Text(
                            text = "清远运营台仅授权指定 3 台硬件终端（本机电脑、三星 S24+、OPPO Find X8）。请先导入对应设备的 .p12 证书包或从系统 KeyChain 选用。",
                            fontSize = 12.sp,
                            color = scheme.onSurfaceVariant
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = { p12PickerLauncher.launch(arrayOf("*/*")) },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Icon(Icons.Filled.UploadFile, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("导入 .p12 证书", fontSize = 13.sp)
                        }
                        OutlinedButton(
                            onClick = {
                                val act = context as? Activity ?: return@OutlinedButton
                                runCatching {
                                    KeyChain.choosePrivateKeyAlias(
                                        act,
                                        { alias ->
                                            if (!alias.isNullOrBlank()) {
                                                onBindKeyChainAlias(alias)
                                            }
                                        },
                                        arrayOf(KeyProperties.KEY_ALGORITHM_EC, KeyProperties.KEY_ALGORITHM_RSA),
                                        null,
                                        null,
                                        -1,
                                        null
                                    )
                                }
                            },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text("系统 KeyChain", fontSize = 13.sp)
                        }
                    }
                }

                if (!certMessage.isNullOrBlank()) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (clientCertStatus.bound) scheme.secondaryContainer else scheme.errorContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = certMessage,
                                fontSize = 12.sp,
                                color = if (clientCertStatus.bound) scheme.onSecondaryContainer else scheme.onErrorContainer,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(onClick = onClearCertMessage) {
                                Text("关闭", fontSize = 11.sp)
                            }
                        }
                    }
                }
            }

            if (!securityReport.isClean) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = scheme.errorContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Filled.Warning, contentDescription = null, tint = scheme.error, modifier = Modifier.size(18.dp))
                        Text(
                            text = "安全提醒：${securityReport.findings.joinToString("；")}",
                            color = scheme.onErrorContainer,
                            fontSize = 12.sp
                        )
                    }
                }
            }

            if (!sessionMessage.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = scheme.tertiaryContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = sessionMessage,
                            color = scheme.onTertiaryContainer,
                            fontSize = 12.sp,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = onClearSessionMessage) {
                            Text("知道了", fontSize = 12.sp)
                        }
                    }
                }
            }

            SectionCard(contentPadding = PaddingValues(18.dp)) {
                Text(
                    text = if (state.requireTotpStep) "第二步：双因子动态口令校验（TOTP）" else "管理员身份认证",
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp,
                    color = scheme.onSurface
                )

                if (!state.requireTotpStep) {
                    OutlinedTextField(
                        value = username,
                        onValueChange = { username = it },
                        label = { Text("管理员账号") },
                        leadingIcon = { Icon(Icons.Filled.Person, contentDescription = null) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        label = { Text("管理员密码") },
                        leadingIcon = { Icon(Icons.Filled.Lock, contentDescription = null) },
                        trailingIcon = {
                            IconButton(onClick = { showPassword = !showPassword }) {
                                Icon(
                                    if (showPassword) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                    contentDescription = null
                                )
                            }
                        },
                        visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    Text(
                        text = "请打开 Google / Microsoft Authenticator，输入 6 位实时动态数字验证码。",
                        fontSize = 13.sp,
                        color = scheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = totp,
                        onValueChange = { input -> totp = input.filter { it.isDigit() }.take(6) },
                        label = { Text("6 位动态验证码") },
                        leadingIcon = { Icon(Icons.Filled.Key, contentDescription = null) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                if (!state.error.isNullOrBlank()) {
                    Text(
                        text = state.error,
                        color = scheme.error,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                }

                Button(
                    onClick = {
                        onLogin(username, password, if (state.requireTotpStep) totp else null)
                    },
                    enabled = !state.loading && (!state.requireTotpStep || totp.length == 6),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                ) {
                    if (state.loading) {
                        CircularProgressIndicator(
                            strokeWidth = 2.dp,
                            color = scheme.onPrimary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                    }
                    Text(
                        text = if (state.requireTotpStep) "校验口令并安全登录" else "下一步",
                        fontWeight = FontWeight.Bold
                    )
                }

                if (state.requireTotpStep) {
                    TextButton(
                        onClick = {
                            totp = ""
                            onBackToCredentials()
                        },
                        modifier = Modifier.align(Alignment.CenterHorizontally)
                    ) {
                        Text("返回修改账号密码")
                    }
                }
            }

            Text(
                text = "节点 ${BuildConfig.PIN_HOST} · Keystore AES-256-GCM 硬件加密存储 · 禁代理抓包",
                fontSize = 11.sp,
                color = scheme.onSurfaceVariant
            )
        }
    }
}
