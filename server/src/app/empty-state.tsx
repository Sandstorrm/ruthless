import type { ReactNode } from "react";
import { Icon, type IconName } from "@/app/icons";

/**
 * What a screen says when there is nothing to show. Wording: "No X yet." means none exist; "No X match" means the
 * filters hide them; the hint says what to do next, when there is something to do.
 *
 * The card form is for a whole list or page with nothing in it. `inline` is one muted line, for an empty list inside a card.
 */
export function EmptyState({ title, icon = "plus", inline, children }: { title: string; icon?: IconName; inline?: boolean; children?: ReactNode }) {
  if (inline) return <p className="muted empty-line">{title}{children && <> {children}</>}</p>;
  return (
    <div className="empty">
      <span className="brand-mark"><Icon name={icon} /></span>
      <strong>{title}</strong>
      {children && <span>{children}</span>}
    </div>
  );
}
