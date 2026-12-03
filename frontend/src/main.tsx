import React, { useEffect, useRef, useState } from "react";
import { createRoot } from "react-dom/client";
import "./style.css";

type Session = { token: string; handle: string };
type Receipt = {
  id: string;
  sender: string;
  recipient: string;
  amount: number;
  createdAt: string;
};
type Wallet = { handle: string; balance: number; activity: Receipt[] };
const base = (import.meta.env.VITE_API_URL ?? "http://localhost:8080").replace(
  /\/$/,
  "",
);
const money = (n: number) =>
  new Intl.NumberFormat("en-IN", { style: "currency", currency: "INR" }).format(
    n / 100,
  );
class ApiError extends Error {
  constructor(
    public status: number,
    message: string,
  ) {
    super(message);
  }
}
async function api<T>(
  path: string,
  token?: string,
  body?: unknown,
  key?: string,
): Promise<T> {
  const res = await fetch(base + path, {
    method: body ? "POST" : "GET",
    headers: {
      ...(body ? { "Content-Type": "application/json" } : {}),
      ...(token ? { Authorization: "Bearer " + token } : {}),
      ...(key ? { "Idempotency-Key": key } : {}),
    },
    body: body ? JSON.stringify(body) : undefined,
  });
  const data = await res.json().catch(() => ({}));
  if (!res.ok)
    throw new ApiError(
      res.status,
      data.message ??
        {
          400: "Check the fields and try again.",
          401: "Please sign in again.",
          429: "Too many attempts. Try again in a minute.",
        }[res.status] ??
        "The request could not be completed.",
    );
  return data as T;
}
const message = (e: unknown) =>
  e instanceof Error ? e.message : "Request failed";
function Header({
  session,
  logout,
}: {
  session: Session | null;
  logout: () => void;
}) {
  return (
    <header>
      <div className="bar">
        <div className="brand">
          <i aria-hidden="true">≋</i>PayLedger
        </div>
        <div className="flex items-center gap-4">
          <span className="sandbox">
            <b /> Sandbox
          </span>
          {session && (
            <button className="quiet" onClick={logout}>
              Sign out
            </button>
          )}
        </div>
      </div>
    </header>
  );
}
function Access({ enter }: { enter: (s: Session) => void }) {
  const [mode, setMode] = useState<"register" | "login">("register"),
    [busy, setBusy] = useState(false),
    [error, setError] = useState("");
  async function submit(e: React.FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const data = new FormData(e.currentTarget);
    setBusy(true);
    setError("");
    try {
      enter(
        await api<Session>(
          "/api/auth/" + mode,
          undefined,
          Object.fromEntries(data),
        ),
      );
    } catch (e) {
      setError(message(e));
    } finally {
      setBusy(false);
    }
  }
  return (
    <main className="access">
      <section className="intro">
        <small>PAYMENT SANDBOX</small>
        <h1>
          Your wallet,
          <br />
          down to the paisa.
        </h1>
        <p>
          Start with ₹1,000 in demo funds. Send a payment and follow both sides
          of the transaction.
        </p>
        <div className="sample">
          <span>Opening credit</span>
          <strong>+ ₹1,000.00</strong>
        </div>
      </section>
      <section className="panel">
        <h2>{mode === "register" ? "Create your wallet" : "Welcome back"}</h2>
        <form onSubmit={submit}>
          <label>
            Wallet handle
            <input
              name="handle"
              autoComplete="username"
              placeholder="your-handle"
              pattern="[a-z][a-z0-9\-]{2,31}"
              title="3–32 lowercase letters, numbers or hyphens, starting with a letter"
              required
            />
          </label>
          <label>
            Password
            <input
              name="password"
              type="password"
              minLength={10}
              maxLength={64}
              autoComplete={
                mode === "register" ? "new-password" : "current-password"
              }
              required
              placeholder="At least 10 characters"
            />
          </label>
          <button disabled={busy}>
            {busy
              ? "Opening…"
              : mode === "register"
                ? "Create wallet →"
                : "Sign in →"}
          </button>
        </form>
        <button
          disabled={busy}
          className="link"
          onClick={() => {
            setMode(mode === "register" ? "login" : "register");
            setError("");
          }}
        >
          {mode === "register"
            ? "Already have a wallet? Sign in"
            : "New here? Create a wallet"}
        </button>
        <p role="alert">{error}</p>
      </section>
    </main>
  );
}
function Console({
  session,
  expire,
}: {
  session: Session;
  expire: () => void;
}) {
  const [wallet, setWallet] = useState<Wallet | null>(null),
    [error, setError] = useState(""),
    [notice, setNotice] = useState(""),
    [busy, setBusy] = useState(false);
  const [recipient, setRecipient] = useState("demo-store"),
    [amount, setAmount] = useState("");
  const attempt = useRef<{ body: string; key: string } | null>(null);
  function fail(e: unknown) {
    if (e instanceof ApiError && e.status === 401) expire();
    else setError(message(e));
  }
  async function refresh() {
    try {
      setWallet(await api<Wallet>("/api/wallet", session.token));
      setError("");
    } catch (e) {
      fail(e);
    }
  }
  useEffect(() => {
    void refresh();
  }, [session.token]);
  async function send(e: React.FormEvent) {
    e.preventDefault();
    if (busy) return;
    const [whole, fraction = ""] = amount.split(".");
    const units = Number(whole) * 100 + Number(fraction.padEnd(2, "0"));
    if (!Number.isSafeInteger(units) || units < 1 || units > 100000000) {
      setError("Enter between ₹0.01 and ₹10,00,000.");
      return;
    }
    const body = { recipient, amount: units },
      signature = JSON.stringify(body);
    if (attempt.current?.body !== signature)
      attempt.current = { body: signature, key: crypto.randomUUID() };
    setBusy(true);
    setError("");
    setNotice("");
    try {
      const receipt = await api<Receipt>(
        "/api/transfers",
        session.token,
        body,
        attempt.current.key,
      );
      setNotice(
        "Sent " +
          money(receipt.amount) +
          " to " +
          receipt.recipient +
          ". Receipt " +
          receipt.id,
      );
      attempt.current = null;
      setAmount("");
      await refresh();
    } catch (e) {
      fail(e);
    } finally {
      setBusy(false);
    }
  }
  return (
    <main>
      <div className="heading">
        <div>
          <small>WALLET CONSOLE</small>
          <h1>Overview</h1>
        </div>
        <span className="handle">@{session.handle}</span>
      </div>
      <div className="columns">
        <div>
          <section className="balance">
            <span>Available balance</span>
            <strong>{wallet ? money(wallet.balance) : "…"}</strong>
            <div>
              INR <span>／</span> Simulated funds
            </div>
          </section>
          <section className="panel activity">
            <div className="row">
              <h2>Recent activity</h2>
              <button className="link" onClick={refresh}>
                Refresh
              </button>
            </div>
            {wallet?.activity.map((t) => {
              const credit = t.recipient === session.handle;
              return (
                <div className="entry" key={t.id}>
                  <i className={credit ? "in" : ""}>{credit ? "↙" : "↗"}</i>
                  <div>
                    <strong>
                      {t.sender === "@treasury"
                        ? "Opening credit"
                        : credit
                          ? "From " + t.sender
                          : "To " + t.recipient}
                    </strong>
                    <time dateTime={t.createdAt}>
                      {new Date(t.createdAt).toLocaleString()}
                    </time>
                  </div>
                  <b className={credit ? "positive" : ""}>
                    {credit ? "+" : "−"}
                    {money(t.amount)}
                  </b>
                </div>
              );
            })}
          </section>
        </div>
        <section className="panel pay">
          <small>TRANSFER</small>
          <h2>Send money</h2>
          <form onSubmit={send}>
            <label>
              Recipient handle
              <input
                required
                value={recipient}
                disabled={busy}
                onChange={(e) => setRecipient(e.target.value)}
                pattern="[a-z][a-z0-9\-]{2,31}"
              />
            </label>
            <p className="hint">Try demo-store or another wallet handle.</p>
            <label>
              Amount in rupees
              <input
                inputMode="decimal"
                required
                pattern="[0-9]+(\.[0-9]{1,2})?"
                value={amount}
                disabled={busy}
                placeholder="0.00"
                onChange={(e) => setAmount(e.target.value)}
              />
            </label>
            <button disabled={busy || !wallet}>
              {busy ? "Sending…" : "Send payment →"}
            </button>
          </form>
        </section>
      </div>
      <p role="alert">{error}</p>
      <p role="status">{notice}</p>
    </main>
  );
}
function App() {
  const [session, setSession] = useState<Session | null>(null);
  return (
    <>
      <Header session={session} logout={() => setSession(null)} />
      {session ? (
        <Console session={session} expire={() => setSession(null)} />
      ) : (
        <Access enter={setSession} />
      )}
      <footer>
        PayLedger <span>Simulated payments · INR</span>
      </footer>
    </>
  );
}
createRoot(document.getElementById("root")!).render(<App />);
