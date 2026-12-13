package io.github.efebilici.opensolar.companion

import java.util.Locale

data class NotificationSnapshot(
    val packageName: String,
    val title: String,
    val text: String,
    val category: String?,
    val flags: Int,
    val isClearable: Boolean,
)

object NotificationFilter {

    fun shouldForward(
        notification: NotificationSnapshot,
        ownPackage: String,
        allowedPackages: Set<String>,
        otpFilter: Boolean,
    ): Boolean {
        if (notification.packageName == ownPackage) return false
        if (notification.packageName !in allowedPackages) return false
        if (notification.title.isBlank() && notification.text.isBlank()) return false
        if (!notification.isClearable) return false
        if (notification.flags and FLAG_ONGOING_EVENT != 0) return false
        if (notification.flags and FLAG_GROUP_SUMMARY != 0) return false
        if (notification.flags and FLAG_FOREGROUND_SERVICE != 0) return false
        if (notification.category == CATEGORY_PROGRESS) return false
        if (notification.category == CATEGORY_TRANSPORT) return false
        if (notification.category == CATEGORY_SERVICE) return false
        if (notification.category == CATEGORY_CALL) return false
        if (otpFilter && OtpDetector.looksLikeOtp(notification.title, notification.text)) {
            return false
        }
        return true
    }

    const val FLAG_ONGOING_EVENT = 0x00000002
    const val FLAG_FOREGROUND_SERVICE = 0x00000040
    const val FLAG_GROUP_SUMMARY = 0x00000200
    const val CATEGORY_CALL = "call"
    const val CATEGORY_TRANSPORT = "transport"
    const val CATEGORY_PROGRESS = "progress"
    const val CATEGORY_SERVICE = "service"
}

/**
 * Conservative OTP/2FA heuristic: a code-like token plus a verification keyword.
 * This avoids hiding ordinary messages that happen to contain a number.
 */
object OtpDetector {

    private val keywords = listOf(
        "otp",
        "one-time",
        "one time",
        "verification",
        "verify",
        "security code",
        "login code",
        "sign-in code",
        "2fa",
        "two-factor",
        "two factor",
        "authentication code",
        "kod",
        "doğrulama",
        "dogrulama",
        "giriş kodu",
        "giris kodu",
        "şifre",
        "sifre",
        "tek kullanımlık",
        "tek kullanimlik",
    )

    private val codePattern = Regex("(?<!\\d)\\d{4,8}(?!\\d)")
    private val spacedCodePattern = Regex("(?<!\\d)\\d{3}[ -]\\d{3}(?!\\d)")

    fun looksLikeOtp(title: String, text: String): Boolean {
        val haystack = "$title $text".lowercase(Locale.ROOT)
        val hasKeyword = keywords.any { haystack.contains(it) }
        if (!hasKeyword) return false
        return codePattern.containsMatchIn(haystack) || spacedCodePattern.containsMatchIn(haystack)
    }

    /** Normalize a title/text pair for the duplicate window. */
    fun dedupeKey(packageName: String, title: String, text: String): String =
        "$packageName\u0000${title.trim()}\u0000${text.trim()}"
}
