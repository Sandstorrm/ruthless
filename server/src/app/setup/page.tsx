import { redirect } from "next/navigation";
import { getDb } from "@/db";
import { isSetUp } from "@/lib/admin-auth";
import { AuthForm } from "../auth-form";
import { HeroBlobs } from "../hero-blobs";

export const metadata = { title: "Set up" };
export const dynamic = "force-dynamic";

export default function SetupPage() {
  if (isSetUp(getDb())) redirect("/login"); // disabled for good once a password exists
  return (
    <main className="narrow">
      <div className="auth-card" data-tone="primary">
        <HeroBlobs kind="login" />
        <h1>Set up Ruthless</h1>
        <p className="muted">Enter the one-time setup code printed in the server log, then choose the admin password.</p>
        <AuthForm mode="setup" />
      </div>
    </main>
  );
}
