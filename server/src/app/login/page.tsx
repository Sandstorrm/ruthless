import { redirect } from "next/navigation";
import { getDb } from "@/db";
import { isSetUp } from "@/lib/admin-auth";
import { AuthForm } from "../auth-form";

export const dynamic = "force-dynamic";

export default function LoginPage() {
  if (!isSetUp(getDb())) redirect("/setup");
  return (
    <main className="narrow">
      <h1>Ruthless</h1>
      <AuthForm mode="login" />
    </main>
  );
}
