package com.pwh.ncmlike;

import android.service.notification.NotificationListenerService;

/**
 * 空实现。它存在的唯一意义是：本应用被授予「通知使用权」后，
 * 才能调用 MediaSessionManager.getActiveSessions() 去读播放状态。
 */
public class NlsService extends NotificationListenerService {
}
