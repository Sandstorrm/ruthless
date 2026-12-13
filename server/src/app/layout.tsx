import type { Metadata, Viewport } from "next";
import { cookies } from "next/headers";
import type { ReactNode } from "react";
import "@fontsource-variable/roboto-flex/wdth.css";
import { parseTheme, themeCss, THEME_COOKIE } from "@/lib/theme";
import "./globals.css";

/** Each page names itself (`title` in its own metadata); the tab then reads "Logs · Ruthless". */
export const metadata: Metadata = {
  title: { default: "Ruthless", template: "%s · Ruthless" },
  // The name iOS suggests for the home screen, rather than the title of whichever page was added. The icon is apple-icon.png.
  other: { "apple-mobile-web-app-title": "Ruthless" },
};
export const viewport: Viewport = { themeColor: [{ media: "(prefers-color-scheme: light)", color: "#fefbff" }, { media: "(prefers-color-scheme: dark)", color: "#1b1b1f" }] };

export default async function RootLayout({ children }: { children: ReactNode }) {
  // The theme lives in a cookie, so the first paint already has the right colors.
  const theme = parseTheme((await cookies()).get(THEME_COOKIE)?.value);
  return (
    <html lang="en" data-theme={theme.mode === "system" ? undefined : theme.mode}>
      <head>
        <style id="theme-vars" dangerouslySetInnerHTML={{ __html: themeCss(theme) }} />
      </head>
      <body>{children}</body>
    </html>
  );
}
