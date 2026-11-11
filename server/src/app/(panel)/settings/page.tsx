import { cookies } from "next/headers";
import { requirePanel } from "@/lib/panel";
import { parseTheme, THEME_COOKIE } from "@/lib/theme";
import { LogoutButton } from "../logout-button";
import { PageHero } from "../page-hero";
import { AppearanceSettings } from "./appearance-settings";

export const dynamic = "force-dynamic";

export default async function SettingsPage() {
  await requirePanel();
  const theme = parseTheme((await cookies()).get(THEME_COOKIE)?.value);
  return (
    <>
      <PageHero title="Settings" tone="blend" kind="settings">Make the panel yours, and sign out.</PageHero>
      <h2>Appearance</h2>
      <AppearanceSettings initial={theme} />
      <h2>Session</h2>
      <div className="card">
        <div className="setting">
          <div><strong>Signed in as admin</strong><small>Ruthless version {process.env.RUTHLESS_VERSION}</small></div>
          <LogoutButton />
        </div>
      </div>
    </>
  );
}
