"use client";
import { useRouter } from "next/navigation";
import { Icon } from "@/app/icons";

export function LogoutButton() {
  const router = useRouter();
  return (
    <button
      className="secondary"
      onClick={async () => {
        await fetch("/api/admin/logout", { method: "POST" });
        router.replace("/login");
        router.refresh();
      }}
    >
      <Icon name="logout" />Log out
    </button>
  );
}
