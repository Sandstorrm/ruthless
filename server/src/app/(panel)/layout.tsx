import { connection } from "next/server";
import type { ReactNode } from "react";
import { getDb } from "@/db";
import { FlashTarget } from "@/app/flash-target";
import { JumpReturn } from "@/app/jump";
import { ToastProvider } from "@/app/toast";
import { serverUrlsChosen } from "@/lib/server-addresses";
import { versionName } from "@/lib/version-name";
import { DefaultServerUrl } from "./default-server-url";
import { PanelNav } from "./panel-nav";

export default async function PanelLayout({ children }: { children: ReactNode }) {
  await connection(); // Read at each request, never while building.
  const hasAddress = serverUrlsChosen(getDb());
  return (
    <ToastProvider>
      <FlashTarget />
      <JumpReturn />
      {!hasAddress && <DefaultServerUrl />}
      <div className="shell">
        <aside className="rail"><PanelNav /></aside>
        <div className="stage">
          <main className="panel">{children}</main>
          <footer className="panel-version">Panel v{versionName(Number(process.env.RUTHLESS_VERSION))}</footer>
        </div>
      </div>
    </ToastProvider>
  );
}
