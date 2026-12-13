"use client";
import { DockCommands } from "@/app/dock-commands";
import { ToastProvider } from "@/app/toast";
import type { DockCommands as Commands } from "@/lib/dock-commands";

/** The panel's command box, on a page outside the panel, so it brings its own toasts. */
export function SetupCommands({ commands, expiresAt }: { commands: Commands; expiresAt: number }) {
  return (
    <ToastProvider>
      <DockCommands commands={commands} expiresAt={expiresAt} detect />
    </ToastProvider>
  );
}
