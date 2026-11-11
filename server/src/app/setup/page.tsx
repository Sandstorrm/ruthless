import { redirect } from "next/navigation";
import { getDb } from "@/db";
import { isSetUp } from "@/lib/admin-auth";
import { AuthForm } from "../auth-form";

export const dynamic = "force-dynamic";

export default function SetupPage() {
  if (isSetUp(getDb())) redirect("/login"); // disabled for good once a password exists
  return (
    <main className="narrow">
      <h1>Ruthless setup</h1>
      <p>Enter the one-time setup code printed in the server log, then choose the admin password.</p>
      <AuthForm mode="setup" />
    </main>
  );
}
