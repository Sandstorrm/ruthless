import type { ReactNode } from "react";
import { ToastProvider } from "@/app/toast";
import { versionName } from "@/lib/version-name";
import { PanelNav } from "./panel-nav";

export default function PanelLayout({ children }: { children: ReactNode }) {
  return (
    <ToastProvider>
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
