package me.sandstorm.ruthless.guard

import me.sandstorm.ruthless.core.model.PolicyBundle
import me.sandstorm.ruthless.core.model.Restrictions
import me.sandstorm.ruthless.core.model.SharedPolicy
import me.sandstorm.ruthless.core.model.UserPolicy
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UsbDebuggingTest {
    private fun bundle(shared: Restrictions? = null, user: Restrictions? = null) =
        PolicyBundle(bundleVersion = 1, userId = "u", shared = SharedPolicy(version = 1, restrictions = shared), user = UserPolicy(version = 1, restrictions = user))

    @Test fun wantedBeforeTheFirstPolicy() = assertTrue(usbDebuggingWanted(null))

    @Test fun wantedByDefault() = assertTrue(usbDebuggingWanted(bundle()))

    @Test fun notWantedWhenTheSharedPolicyForbidsIt() = assertFalse(usbDebuggingWanted(bundle(shared = Restrictions(allowUsbDebugging = false))))

    @Test fun theUserPolicyOverridesTheSharedOne() {
        assertTrue(usbDebuggingWanted(bundle(shared = Restrictions(allowUsbDebugging = false), user = Restrictions(allowUsbDebugging = true))))
        assertFalse(usbDebuggingWanted(bundle(shared = Restrictions(allowUsbDebugging = true), user = Restrictions(allowUsbDebugging = false))))
    }
}
