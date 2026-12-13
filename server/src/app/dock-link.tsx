"use client";
import type { ReactNode } from "react";
import { JumpLink } from "./jump";

/** Wherever the Dock is explained, this leads to where one is added: Settings, Docks. */
export function DockLink({ children = "Dock", onClick }: { children?: ReactNode; onClick?: () => void }) {
  return <JumpLink href="/settings#docks" className="dock-link" onClick={onClick}>{children}</JumpLink>;
}
