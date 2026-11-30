package io.github.melos.pulse.notify

import android.annotation.SuppressLint
import android.app.Notification
import android.app.PendingIntent
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import android.graphics.drawable.Icon
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import androidx.core.net.toUri
import io.github.melos.pulse.R
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/**
 * 小米「焦点通知 / 超级岛」参数封装。
 *
 * 这套接口没有公开文档意义上的 SDK：系统只认通知 extras 里的 `miui.focus.param` JSON
 * 加上 `miui.focus.pics` / `miui.focus.actions` 里登记的图标与动作。字段模板是逐字节
 * 对照 HyperOS 短信（com.android.mms 18.0.0.54）的验证码通知得到的：外层
 * protocol/scene/title/desc1/desc2/enableFloat + 内层 param_v2，
 * **不要按「看起来多余」去删字段**，缺一个系统就可能整条忽略。
 *
 * 前提是系统放行该应用：官方要靠小米审核，个人设备通常用 HyperCeiler / HyperIsland
 * 之类模块解除白名单。放行前 [Status.available] 为 false，调用方自行降级。
 */
object XiaomiFocus {

    private const val PROVIDER = "content://miui.statusbar.notification.public"
    private const val KEY_PROTOCOL = "notification_focus_protocol"
    private const val PROP_ISLAND = "persist.sys.feature.island"

    // 短信应用里验证码模板用的图标键名，pics Bundle 里必须用同名键
    private const val PIC_NOTIFY = "miui.focus.ic_version_code_notify"
    private const val PIC_COPY = "miui.focus.ic_version_code_copy"
    private const val PIC_COPY_DARK = "miui.focus.ic_version_code_dark_copy"

    /** 焦点通知在通知栏停留的分钟数，与通知自身的 3 分钟自动消失对齐 */
    private const val TIMEOUT_MINUTES = 3

    /** 超级岛停留秒数；短信应用用 15 秒，但那样很难看清，这里放宽到 60 秒 */
    private const val ISLAND_TIMEOUT_SECONDS = 60

    /** 短信应用验证码模板的高亮色 */
    private const val HIGHLIGHT_COLOR = "#1DCD3A"

    data class Status(
        /** 1/2 = OS1/OS2 焦点通知，3 = OS3 超级岛；0 = 不支持 */
        val protocol: Int,
        /** persist.sys.feature.island */
        val islandSupported: Boolean,
        /** 系统是否放行本应用的焦点通知（可被白名单模块强制为 true） */
        val focusAllowed: Boolean
    ) {
        val available: Boolean get() = focusAllowed && protocol > 0
    }

    @Volatile
    private var cached: Status? = null

    @Volatile
    private var cachedAt = 0L

    /**
     * Android 16 的实时通知（Live Update）通道是否可用。
     * API 36 以下没有这个能力，恒为 false。
     */
    fun canPromote(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < 36) return false
        return runCatching {
            context.getSystemService(NotificationManager::class.java)?.canPostPromotedNotifications()
        }.getOrDefault(false) == true
    }

    fun status(context: Context, forceRefresh: Boolean = false): Status {
        val now = SystemClock.elapsedRealtime()
        val current = cached
        if (!forceRefresh && current != null && now - cachedAt < 60_000) return current
        val fresh = read(context)
        cached = fresh
        cachedAt = now
        return fresh
    }

    private fun read(context: Context): Status {
        val protocol = runCatching {
            Settings.System.getInt(context.contentResolver, KEY_PROTOCOL, 0)
        }.getOrDefault(0)
        return Status(
            protocol = protocol,
            islandSupported = readIslandProperty(),
            focusAllowed = readCanShowFocus(context)
        )
    }

    /** 反射读系统属性：没有 android.os.SystemProperties 的机型会抛异常，按不支持处理 */
    @SuppressLint("PrivateApi")
    private fun readIslandProperty(): Boolean = runCatching {
        val clazz = Class.forName("android.os.SystemProperties")
        val getBoolean = clazz.getMethod("getBoolean", String::class.java, java.lang.Boolean.TYPE)
        getBoolean.invoke(null, PROP_ISLAND, false) as? Boolean ?: false
    }.getOrDefault(false)

    /** SystemUI 暴露的查询接口，未放行时返回 false（模块会把它改成 true） */
    private fun readCanShowFocus(context: Context): Boolean = runCatching {
        val extras = Bundle().apply { putString("package", context.packageName) }
        context.contentResolver
            .call(PROVIDER.toUri(), "canShowFocus", null, extras)
            ?.getBoolean("canShowFocus", false) ?: false
    }.getOrDefault(false)

    /**
     * 给验证码通知挂上焦点通知/超级岛参数。调用前必须确认 [Status.available]。
     */
    fun applyVerificationCode(
        builder: Notification.Builder,
        context: Context,
        code: String,
        appName: String,
        copyIntent: PendingIntent
    ) {
        val action = Notification.Action.Builder(
            Icon.createWithResource(context, R.drawable.ic_code_copy),
            "复制",
            copyIntent
        ).build()
        // SystemUI 在岛上按这个键找动作图标（短信应用同样设置）
        action.extras?.putString("icon_name", "action_copy")

        val extras = Bundle().apply {
            putString("miui.focus.param", paramJson(code, appName))
            putBundle("miui.focus.pics", pics(context))
            putBundle("miui.focus.actions", Bundle().apply { putParcelable("miui.focus.action_1", action) })
            // 不设这个布尔，岛上的动作行不展开
            putBoolean("miui.showAction", true)
        }
        builder.addExtras(extras)
    }

    private fun pics(context: Context): Bundle = Bundle().apply {
        putParcelable(PIC_NOTIFY, Icon.createWithResource(context, R.drawable.ic_code_notify))
        putParcelable(PIC_COPY, Icon.createWithResource(context, R.drawable.ic_code_copy))
        putParcelable(PIC_COPY_DARK, Icon.createWithResource(context, R.drawable.ic_code_copy_dark))
    }

    /**
     * 验证码模板。字段与短信应用逐一对应：
     * protocol / timeout(min) / business / param_island{islandTimeout(s), highlightColor,
     * bigIslandArea, smallIslandArea} / iconTextInfo / actions。
     */
    internal fun paramJson(code: String, appName: String): String = buildJsonObject {
        // 外层是焦点通知的通用描述，内层 param_v2 才是岛模板。
        // 少了这层包装系统找不到 param_v2，会静默按普通通知处理（已踩过）。
        put("protocol", 1)
        put("scene", "verifyCode")
        put("title", appName)
        put("desc1", "验证码 $code")
        put("desc2", "验证码")
        put("enableFloat", true)

        putJsonObject("param_v2") { paramV2(code, appName) }
    }.toString()

    private fun kotlinx.serialization.json.JsonObjectBuilder.paramV2(code: String, appName: String) {
        put("protocol", 1)
        put("updatable", false)
        put("enableFloat", true)
        // 未放行时不要整条通知消失，只让系统忽略岛参数
        put("filterWhenNoPermission", false)
        put("reopen", "reopen")
        put("timeout", TIMEOUT_MINUTES)
        put("business", "verificationCode")

        putJsonObject("param_island") {
            put("islandProperty", 1)
            put("islandTimeout", ISLAND_TIMEOUT_SECONDS)
            put("highlightColor", HIGHLIGHT_COLOR)
            putJsonObject("bigIslandArea") { area(code) }
            putJsonObject("smallIslandArea") {
                put("type", 1)
                put("pic", PIC_NOTIFY)
            }
        }

        putJsonObject("iconTextInfo") {
            put("title", code)
            put("content", appName)
            put("subContent", "验证码")
            putJsonObject("animIconInfo") {
                put("type", 0)
                put("src", PIC_NOTIFY)
            }
        }

        putJsonArray("actions") {
            addJsonObject {
                put("action", "miui.focus.action_1")
                put("type", 0)
                put("actionIcon", PIC_COPY)
                put("actionIconDark", PIC_COPY_DARK)
                put("actionIntentType", 2)
            }
        }
    }

    private fun kotlinx.serialization.json.JsonObjectBuilder.area(code: String) {
        putJsonObject("imageTextInfoLeft") {
            put("type", 1)
            putJsonObject("picInfo") {
                put("type", 3)
                put("pic", PIC_NOTIFY)
            }
            putJsonObject("textInfo") {
                put("showHighlightColor", true)
                put("title", "验证码")
            }
        }
        putJsonObject("textInfo") {
            put("title", code)
        }
    }
}
