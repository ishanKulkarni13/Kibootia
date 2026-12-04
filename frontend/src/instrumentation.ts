import { registerOTel } from "@vercel/otel";

/**
 * OpenTelemetry for the Next.js server (ADR 0030): traces go over OTLP to the endpoint in OTEL_EXPORTER_OTLP_ENDPOINT,
 * and the W3C trace context is propagated on outgoing calls, so a request is one trace across Next.js and Spring.
 * Switch it off with KIBOOTIA_OBSERVABILITY_ENABLED=false.
 */
export async function register() {
  // A production installation that is set up like development stops now, not at its first sign-in (ADR 0032).
  if (process.env.NEXT_RUNTIME === "nodejs" && (process.env.KIBOOTIA_ENVIRONMENT || "development") !== "development") {
    try {
      const { loadConfig } = await import("./lib/config");
      loadConfig();
    } catch (error) {
      console.error(error instanceof Error ? error.message : error);
      process.exit(1);
    }
  }
  if (process.env.KIBOOTIA_OBSERVABILITY_ENABLED === "false") return;
  registerOTel({ serviceName: "kibootia-frontend" });
}
