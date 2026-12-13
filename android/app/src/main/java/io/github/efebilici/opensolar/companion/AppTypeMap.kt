package io.github.efebilici.opensolar.companion

import io.github.efebilici.opensolar.ble.RawProtocol

/** Best-effort Android package to watch social-type mapping. */
object AppTypeMap {

    private val types = mapOf(
        "com.whatsapp" to RawProtocol.SocialType.WHATSAPP,
        "com.whatsapp.w4b" to RawProtocol.SocialType.WHATSAPP,
        "org.telegram.messenger" to RawProtocol.SocialType.TELEGRAM,
        "org.thunderdog.challegram" to RawProtocol.SocialType.TELEGRAM,
        "com.google.android.apps.messaging" to RawProtocol.SocialType.SMS,
        "com.android.mms" to RawProtocol.SocialType.SMS,
        "com.samsung.android.messaging" to RawProtocol.SocialType.SMS,
        "com.google.android.gm" to RawProtocol.SocialType.GMAIL,
        "com.microsoft.office.outlook" to RawProtocol.SocialType.OUTLOOK,
        "com.google.android.calendar" to RawProtocol.SocialType.CALENDAR,
        "com.instagram.android" to RawProtocol.SocialType.INSTAGRAM,
        "com.facebook.orca" to RawProtocol.SocialType.MESSENGER,
        "com.facebook.katana" to RawProtocol.SocialType.FACEBOOK,
        "com.twitter.android" to RawProtocol.SocialType.TWITTER,
        "com.instagram.barcelona" to RawProtocol.SocialType.OTHER,
        "com.linkedin.android" to RawProtocol.SocialType.LINKEDIN,
        "com.Slack" to RawProtocol.SocialType.SLACK,
        "com.discord" to RawProtocol.SocialType.DISCORD,
        "jp.naver.line.android" to RawProtocol.SocialType.LINE,
        "com.viber.voip" to RawProtocol.SocialType.VIBER,
        "com.snapchat.android" to RawProtocol.SocialType.SNAPCHAT,
        "com.skype.raider" to RawProtocol.SocialType.SKYPE,
        "com.google.android.youtube" to RawProtocol.SocialType.YOUTUBE,
        "com.zhiliaoapp.musically" to RawProtocol.SocialType.OTHER,
        "com.microsoft.teams" to RawProtocol.SocialType.OTHER,
        "org.thoughtcrime.securesms" to RawProtocol.SocialType.OTHER,
        "com.google.android.dialer" to RawProtocol.SocialType.INCOMING_CALL,
    )

    fun typeFor(packageName: String): Int =
        types[packageName] ?: RawProtocol.SocialType.OTHER
}
