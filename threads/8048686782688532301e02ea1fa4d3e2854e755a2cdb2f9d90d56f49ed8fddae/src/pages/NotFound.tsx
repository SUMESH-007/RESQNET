import { Link } from "react-router-dom";
import { useSeo } from "../lib/hooks";
import { Button, Card } from "../components/ui";
import { Icon } from "../components/icons";
import { PublicHeader, Footer } from "../components/Layout";

export default function NotFound() {
  useSeo({ title: "Page not found — Interview Arena", noindex: true });
  return (
    <div className="flex min-h-screen flex-col">
      <PublicHeader />
      <main className="flex flex-1 items-center justify-center px-4 py-16">
        <Card className="w-full max-w-md p-8 text-center">
          <span className="mx-auto flex h-14 w-14 items-center justify-center rounded-2xl bg-violet/10 text-violet-2"><Icon name="target" size={24} /></span>
          <p className="mt-4 text-[10px] font-bold uppercase tracking-[0.22em] text-faint">404 · Out of bounds</p>
          <h1 className="mt-2 text-2xl font-bold">This arena does not exist</h1>
          <p className="mt-2 text-sm text-muted">The page may have moved, or the link may be incorrect. Your practice history is safe.</p>
          <div className="mt-5 flex justify-center gap-2"><Link to="/dashboard"><Button>Go to dashboard</Button></Link><Link to="/"><Button variant="secondary">Home</Button></Link></div>
        </Card>
      </main>
      <Footer />
    </div>
  );
}
