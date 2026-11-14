import { GUARD_PACKAGE } from "./dock-need";

/**
 * Packages the Guard never blocks, whatever the policy says: the Guard, Android and the system UI (the home launcher and
 * keyboards too, but those depend on the tablet; see `protectedPackages` in Enforcer.kt). A choice or a timer for them would
 * do nothing, so the panel does not offer one. Pure, so the policy editor can use it as well.
 */
const NEVER_BLOCKED = new Set([GUARD_PACKAGE, "android", "com.android.systemui"]);

export const isNeverBlocked = (id: string) => NEVER_BLOCKED.has(id);
