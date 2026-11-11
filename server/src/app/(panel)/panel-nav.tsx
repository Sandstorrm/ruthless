"use client";
import Link from "next/link";
import { usePathname } from "next/navigation";
import { Icon, type IconName } from "@/app/icons";

// Each tab carries the color of its page header (see PageHero), so moving between them feels continuous.
const ITEMS: { href: string; label: string; icon: IconName; tone: string }[] = [
  { href: "/", label: "Home", icon: "home", tone: "primary" },
  { href: "/policy", label: "Policy", icon: "shield", tone: "tertiary" },
  { href: "/logs", label: "Logs", icon: "logs", tone: "secondary" },
  { href: "/settings", label: "Settings", icon: "settings", tone: "blend" },
];

/** Navigation rail on wide screens, bottom navigation bar on narrow ones (see globals.css). */
export function PanelNav() {
  const path = usePathname();
  // A User's page belongs to Home.
  const current = (href: string) => (href === "/" ? path === "/" || path.startsWith("/users") : path.startsWith(href));
  return (
    <nav aria-label="Main">
      {ITEMS.map((i) => (
        <Link key={i.href} href={i.href} className="nav-item" data-tone={i.tone} aria-current={current(i.href) ? "page" : undefined}>
          <span className="nav-pill"><Icon name={i.icon} /></span>
          {i.label}
        </Link>
      ))}
    </nav>
  );
}
