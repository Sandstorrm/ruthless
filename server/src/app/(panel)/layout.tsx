import type { ReactNode } from "react";
import { ToastProvider } from "@/app/toast";
import { PanelNav } from "./panel-nav";

export default function PanelLayout({ children }: { children: ReactNode }) {
  return (
    <ToastProvider>
      <div className="shell">
        <aside className="rail"><PanelNav /></aside>
        <main className="panel">{children}</main>
      </div>
    </ToastProvider>
  );
}
