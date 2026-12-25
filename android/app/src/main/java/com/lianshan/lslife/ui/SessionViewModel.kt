package com.qingyuan.lslife.ui

import android.content.Context
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.qingyuan.lslife.core.data.AuthRepository
import com.qingyuan.lslife.core.data.ImRepository
import com.qingyuan.lslife.core.data.TokenStore
import com.qingyuan.lslife.core.model.ThemeMode
import com.qingyuan.lslife.core.service.ImNotificationDispatcher
import com.qingyuan.lslife.core.service.LsLifeImService
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class SessionViewModel @Inject constructor(
    private val authRepository: AuthRepository,
    private val tokenStore: TokenStore,
    private val imRepository: ImRepository,
    private val notificationDispatcher: ImNotificationDispatcher,
    @ApplicationContext private val context: Context,
) : ViewModel() {
    private val _navigateToChatChannel = Channel<Triple<String, String, String>>(Channel.BUFFERED)
    val navigateToChatFlow = _navigateToChatChannel.receiveAsFlow()

    fun triggerNavigateToChat(sessionId: String, targetUserId: String, targetName: String) {
        _navigateToChatChannel.trySend(Triple(sessionId, targetUserId, targetName))
    }

    val isLoggedIn = authRepository.isLoggedIn.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        null,
    )

    val sessionExpiredEvents = authRepository.sessionExpiredEvents

    fun clearLocalUserState() {
        viewModelScope.launch {
            imRepository.disconnectRealtime()
            LsLifeImService.stop(context)
            authRepository.logout()
        }
    }

    val themeMode = tokenStore.themeModeFlow.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        ThemeMode.SYSTEM,
    )

    val unreadCount: StateFlow<Int> = imRepository.totalUnreadCount.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        0,
    )

    val keepAlive = tokenStore.keepAliveFlow.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        true,
    )

    private val _inAppBanner = MutableStateFlow<InAppMessageBannerData?>(null)
    val inAppBanner = _inAppBanner.asStateFlow()
    private var bannerDismissJob: Job? = null

    private val processObserver = object : DefaultLifecycleObserver {
        override fun onStart(owner: LifecycleOwner) {
            // App 切回前台时立即唤醒 WebSocket 并刷新未读与会话列表
            if (isLoggedIn.value == true) {
                imRepository.ensureRealtimeConnected()
                imRepository.syncConversationsQuietly()
            }
        }
    }

    fun dismissInAppBanner() {
        bannerDismissJob?.cancel()
        _inAppBanner.value = null
    }

    init {
        runCatching {
            ProcessLifecycleOwner.get().lifecycle.addObserver(processObserver)
        }

        // 登录态与后台保活监听：无论 keepAlive 开关与否，只要已登录即立即建立全局 IM 长连接
        viewModelScope.launch {
            combine(authRepository.isLoggedIn, tokenStore.keepAliveFlow) { loggedIn, keepAlive ->
                Pair(loggedIn, keepAlive)
            }.collect { (loggedIn, keepAlive) ->
                if (loggedIn == true) {
                    runCatching { authRepository.me() }
                    imRepository.initRepository()
                    if (keepAlive) {
                        LsLifeImService.start(context)
                    } else {
                        LsLifeImService.stop(context)
                    }
                } else if (loggedIn == false) {
                    imRepository.disconnectRealtime()
                    LsLifeImService.stop(context)
                }
            }
        }

        // 订阅 ImRepository 统一去重后的前台弹窗横幅事件（铃声与震动已由 ImNotificationDispatcher 同步触发）
        viewModelScope.launch {
            imRepository.foregroundBannerEvents.collect { alert ->
                val banner = InAppMessageBannerData(
                    sessionId = alert.sessionId,
                    senderId = alert.senderId,
                    senderName = alert.senderName,
                    avatar = alert.senderAvatar,
                    content = alert.previewText,
                    timestamp = alert.createdAt,
                )
                _inAppBanner.value = banner
                bannerDismissJob?.cancel()
                bannerDismissJob = viewModelScope.launch {
                    delay(4500L)
                    if (_inAppBanner.value?.timestamp == banner.timestamp) {
                        _inAppBanner.value = null
                    }
                }
            }
        }

        // 实时接收管理员核销收款/驳回推送，秒级弹出横幅并响铃提醒
        viewModelScope.launch {
            imRepository.paymentEvents.collect { ev ->
                try {
                    val mode = tokenStore.notificationModeFlow.first()
                    notificationDispatcher.playInAppAlertSoundAndVibrate(mode)
                    val banner = InAppMessageBannerData(
                        sessionId = "",
                        senderId = "",
                        senderName = ev.title,
                        avatar = null,
                        content = ev.summary,
                    )
                    _inAppBanner.value = banner
                    bannerDismissJob?.cancel()
                    bannerDismissJob = viewModelScope.launch {
                        delay(5500L)
                        if (_inAppBanner.value?.timestamp == banner.timestamp) {
                            _inAppBanner.value = null
                        }
                    }
                } catch (_: Exception) {
                }
            }
        }
    }

    fun refreshUnreadCount() {
        viewModelScope.launch {
            runCatching { imRepository.syncConversationsQuietly() }
        }
    }

    fun toggleKeepAlive(enabled: Boolean) {
        viewModelScope.launch {
            tokenStore.setKeepAlive(enabled)
        }
    }

    override fun onCleared() {
        super.onCleared()
        runCatching {
            ProcessLifecycleOwner.get().lifecycle.removeObserver(processObserver)
        }
    }
}

data class InAppMessageBannerData(
    val sessionId: String,
    val senderId: String,
    val senderName: String,
    val avatar: String?,
    val content: String,
    val timestamp: Long = System.currentTimeMillis(),
)
