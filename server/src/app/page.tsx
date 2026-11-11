import { cookies } from "next/headers";
import { redirect } from "next/navigation";
import { getDb } from "@/db";
import { isSetUp, SESSION_COOKIE, validSession } from "@/lib/admin-auth";

export const dynamic = "force-dynamic";

// Placeholder until the Admin panel (plan step 10). It only proves the setup and login redirects.
export default async function Home() {
  const db = getDb();
  if (!isSetUp(db)) redirect("/setup");
  if (!validSession(db, (await cookies()).get(SESSION_COOKIE)?.value)) redirect("/login");
  return (
    <main>
      <h1>Ruthless</h1>
      <p>Server version {process.env.RUTHLESS_VERSION}. The Admin panel is not built yet.</p>
    </main>
  );
}
