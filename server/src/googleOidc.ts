import { OAuth2Client } from "google-auth-library";
import type { ServerConfig } from "./config.js";

export interface VerifiedGoogleIdentity {
  sub: string;
  email: string;
  displayName: string;
  avatarUrl: string;
}

export type GoogleTokenVerifier = (idToken: string) => Promise<VerifiedGoogleIdentity>;

/**
 * Verifies Google OpenID Connect (OIDC) ID Tokens returned by Android Credential Manager.
 * Uses Google's public JWKS (RS256) and validates audience (`GOOGLE_WEB_CLIENT_ID`),
 * issuer (`accounts.google.com`), expiration, and `email_verified`.
 */
export class GoogleOidcService {
  private readonly oauthClient: OAuth2Client;
  private readonly acceptedClientIds: string[];
  private readonly customVerifier?: GoogleTokenVerifier;

  constructor(config: ServerConfig, customVerifier?: GoogleTokenVerifier) {
    this.acceptedClientIds = config.googleWebClientIds;
    this.oauthClient = new OAuth2Client(this.acceptedClientIds[0]);
    this.customVerifier = customVerifier;
  }

  get isConfigured(): boolean {
    return Boolean(this.customVerifier) || this.acceptedClientIds.length > 0;
  }

  get primaryWebClientId(): string {
    return this.acceptedClientIds[0] || "";
  }

  async verifyIdToken(idToken: string): Promise<VerifiedGoogleIdentity> {
    if (this.customVerifier) {
      return this.customVerifier(idToken);
    }
    if (this.acceptedClientIds.length === 0) {
      throw new Error(
        "Server chưa cấu hình GOOGLE_WEB_CLIENT_ID trong .env để xác thực Google OpenID Connect.",
      );
    }

    const ticket = await this.oauthClient.verifyIdToken({
      idToken,
      audience: this.acceptedClientIds,
    });
    const payload = ticket.getPayload();
    if (!payload || !payload.sub || !payload.email) {
      throw new Error("Google ID Token không chứa đầy đủ thông tin định danh.");
    }
    if (payload.email_verified === false) {
      throw new Error("Tài khoản Google này chưa xác minh địa chỉ email.");
    }

    const fallbackName = payload.email.split("@")[0] || "Student Wallet User";
    return {
      sub: payload.sub,
      email: payload.email.toLowerCase(),
      displayName: (payload.name || fallbackName).trim().slice(0, 60),
      avatarUrl: payload.picture || "",
    };
  }
}
