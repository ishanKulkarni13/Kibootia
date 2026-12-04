/**
 * What the Next.js server refuses to run with when KIBOOTIA_ENVIRONMENT=production (ADR 0032): the addresses of a
 * developer's machine, plain HTTP where browsers go, placeholder secrets and the demo passwords. NODE_ENV does not say
 * this: the local containers run a production build too.
 */
type Env = Record<string, string | undefined>;

export interface Addresses {
  publicBaseUrl: string;
  issuer: string;
  internalIssuer: string;
  apiBaseUrl: string;
  clientSecret: string;
  sessionSecret: string[];
}

function hostOf(value: string): { protocol: string; host: string } | undefined {
  try {
    const url = new URL(value);
    return { protocol: url.protocol, host: url.hostname.toLowerCase() };
  } catch {
    return undefined;
  }
}

function isThisMachine(host: string): boolean {
  return host === "localhost" || host.endsWith(".localhost") || host.startsWith("127.") || host === "0.0.0.0" || host === "[::1]";
}

const isPlaceholder = (value: string): boolean => value.toUpperCase().includes("CHANGE_ME");

/** Why the settings only fit development, one sentence each, naming the setting and never a secret. */
export function productionFindings(env: Env, settings: Addresses): string[] {
  const findings: string[] = [];
  const publicAddress = (name: string, value: string): void => {
    const url = hostOf(value);
    if (!url || url.protocol !== "https:" || isThisMachine(url.host)) {
      findings.push(`${name} must be an https address of this deployment`);
    }
  };
  const serverAddress = (name: string, value: string): void => {
    const url = hostOf(value);
    if (!url || isThisMachine(url.host)) findings.push(`${name} points at this machine, the development default`);
  };
  publicAddress("PUBLIC_BASE_URL", settings.publicBaseUrl);
  publicAddress("KEYCLOAK_ISSUER", settings.issuer);
  serverAddress("KEYCLOAK_INTERNAL_ISSUER", settings.internalIssuer);
  serverAddress("API_BASE_URL", settings.apiBaseUrl);
  if (isPlaceholder(settings.clientSecret) || settings.clientSecret.length < 16) {
    findings.push("KEYCLOAK_WEB_CLIENT_SECRET must be a generated secret of at least 16 characters");
  }
  if (settings.sessionSecret.some(isPlaceholder)) findings.push("SESSION_SECRET is the placeholder of .env.example");
  for (const demo of ["DEMO_USER_PASSWORD", "DEMO_ADMIN_PASSWORD"]) {
    if (env[demo]) findings.push(`${demo} is set: it belongs to the local demo accounts, which production must not have`);
  }
  return findings;
}

/** Whether this is a production installation. A value that is neither is refused: "prod" must not mean development. */
export function isProductionInstallation(env: Env): boolean {
  const kind = (env.KIBOOTIA_ENVIRONMENT || "development").trim().toLowerCase();
  if (kind !== "development" && kind !== "production") {
    throw new Error(`KIBOOTIA_ENVIRONMENT must be development or production, not ${kind}`);
  }
  return kind === "production";
}
