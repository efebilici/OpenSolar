package io.github.efebilici.opensolar.companion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationFilterTest {

    private val own = "io.github.efebilici.opensolar"
    private val allowed = setOf("com.whatsapp", "com.google.android.apps.messaging")

    private fun snapshot(
        packageName: String = "com.whatsapp",
        title: String = "Alice",
        text: String = "Hello",
        category: String? = null,
        flags: Int = 0,
        clearable: Boolean = true,
    ) = NotificationSnapshot(packageName, title, text, category, flags, clearable)

    @Test
    fun ownAndUnknownPackagesAreRejected() {
        assertFalse(NotificationFilter.shouldForward(snapshot(packageName = own), own, allowed, true))
        assertFalse(
            NotificationFilter.shouldForward(
                snapshot(packageName = "com.example.other"),
                own,
                allowed,
                true,
            ),
        )
    }

    @Test
    fun allowlistedNormalNotificationIsForwarded() {
        assertTrue(NotificationFilter.shouldForward(snapshot(), own, allowed, true))
    }

    @Test
    fun emptyAndNonClearableNotificationsAreRejected() {
        assertFalse(NotificationFilter.shouldForward(snapshot(title = "", text = ""), own, allowed, true))
        assertFalse(NotificationFilter.shouldForward(snapshot(clearable = false), own, allowed, true))
    }

    @Test
    fun ongoingGroupAndServiceNotificationsAreRejected() {
        assertFalse(
            NotificationFilter.shouldForward(
                snapshot(flags = NotificationFilter.FLAG_ONGOING_EVENT),
                own,
                allowed,
                true,
            ),
        )
        assertFalse(
            NotificationFilter.shouldForward(
                snapshot(flags = NotificationFilter.FLAG_GROUP_SUMMARY),
                own,
                allowed,
                true,
            ),
        )
        assertFalse(
            NotificationFilter.shouldForward(
                snapshot(flags = NotificationFilter.FLAG_FOREGROUND_SERVICE),
                own,
                allowed,
                true,
            ),
        )
    }

    @Test
    fun callMediaProgressAndServiceCategoriesAreRejected() {
        listOf(
            NotificationFilter.CATEGORY_CALL,
            NotificationFilter.CATEGORY_TRANSPORT,
            NotificationFilter.CATEGORY_PROGRESS,
            NotificationFilter.CATEGORY_SERVICE,
        ).forEach { category ->
            assertFalse(
                category,
                NotificationFilter.shouldForward(snapshot(category = category), own, allowed, true),
            )
        }
    }

    @Test
    fun otpFilterIsConservative() {
        assertTrue(OtpDetector.looksLikeOtp("Your code", "123456 is your verification code"))
        assertTrue(OtpDetector.looksLikeOtp("Giriş", "Doğrulama kodunuz: 4821"))
        assertTrue(OtpDetector.looksLikeOtp("Security", "Use 123 456 as your one-time code"))
        assertFalse(OtpDetector.looksLikeOtp("Meeting", "Starts at 14:30"))
        assertFalse(OtpDetector.looksLikeOtp("Order", "123456 shipped today"))
        assertFalse(OtpDetector.looksLikeOtp("Your code", "please verify your account"))
        assertFalse(
            NotificationFilter.shouldForward(
                snapshot(title = "Your code", text = "123456 is your verification code"),
                own,
                allowed,
                true,
            ),
        )
        assertTrue(
            NotificationFilter.shouldForward(
                snapshot(title = "Your code", text = "123456 is your verification code"),
                own,
                allowed,
                false,
            ),
        )
    }

    @Test
    fun dedupeKeyNormalizesEdges() {
        assertEquals(
            OtpDetector.dedupeKey("com.whatsapp", " Alice ", " Hello "),
            OtpDetector.dedupeKey("com.whatsapp", "Alice", "Hello"),
        )
    }
}
