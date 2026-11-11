import Link from "next/link";
import type { ReactNode } from "react";
import { LogoutButton } from "./logout-button";

export default function PanelLayout({ children }: { children: ReactNode }) {
  return (
    <>
      <header className="bar">
        <strong>Ruthless</strong>
        <nav>
          <Link href="/">Home</Link>
          <Link href="/policy">Policy</Link>
          <Link href="/logs">Logs</Link>
          <Link href="/settings">Settings</Link>
        </nav>
        <span className="grow" />
        <small>v{process.env.RUTHLESS_VERSION}</small>
        <LogoutButton />
      </header>
      <main className="panel">{children}</main>
    </>
  );
}
