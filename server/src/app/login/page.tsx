import { redirect } from "next/navigation";
import { getDb } from "@/db";
import { isSetUp } from "@/lib/admin-auth";
import { AuthForm } from "../auth-form";
import { HeroBlobs } from "../hero-blobs";

export const metadata = { title: "Log in" };
export const dynamic = "force-dynamic";

export default function LoginPage() {
  if (!isSetUp(getDb())) redirect("/setup");
  return (
    <main className="narrow">
      <div className="auth-card" data-tone="primary">
        <HeroBlobs kind="login" />
        <h1>Ruthless</h1>
        <AuthForm mode="login" />
      </div>
    </main>
  );
}
