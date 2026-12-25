import crypto from "node:crypto";
import bcrypt from "bcryptjs";
import jwt from "jsonwebtoken";
import type { Request, Response, NextFunction } from "express";
import type { WalletDb } from "./db.js";

export interface AuthPayload {
  userId: number;
  email: string;
}

export interface AuthenticatedRequest extends Request {
  auth?: AuthPayload;
}

export async function hashPassword(plain: string): Promise<string> {
  return bcrypt.hash(plain, 10);
}

export async function verifyPassword(
  plain: string,
  hash: string,
): Promise<boolean> {
  return bcrypt.compare(plain, hash);
}

export function signToken(payload: AuthPayload, secret: string): string {
  return jwt.sign(payload, secret, { algorithm: "HS256", expiresIn: "30d" });
}

export function verifyToken(token: string, secret: string): AuthPayload | null {
  try {
    const decoded = jwt.verify(token, secret, {
      algorithms: ["HS256"],
    }) as AuthPayload;
    if (typeof decoded.userId !== "number" || typeof decoded.email !== "string") {
      return null;
    }
    return { userId: decoded.userId, email: decoded.email };
  } catch {
    return null;
  }
}

export function createAuthMiddleware(jwtSecret: string, db: WalletDb) {
  return (req: AuthenticatedRequest, res: Response, next: NextFunction): void => {
    const header = req.header("authorization") || "";
    const match = /^Bearer\s+(.+)$/i.exec(header);
    if (!match) {
      res.status(401).json({ error: "Vui lòng đăng nhập để tiếp tục." });
      return;
    }
    const payload = verifyToken(match[1], jwtSecret);
    if (!payload) {
      res.status(401).json({ error: "Phiên đăng nhập hết hạn hoặc không hợp lệ." });
      return;
    }
    const user = db
      .prepare("SELECT id, email, is_guest FROM users WHERE id = ?")
      .get(payload.userId) as { id: number; email: string; is_guest: number } | undefined;
    if (!user || Number(user.is_guest) !== 0) {
      res.status(401).json({ error: "Phiên đăng nhập không còn hợp lệ." });
      return;
    }
    req.auth = { userId: Number(user.id), email: String(user.email) };
    next();
  };
}

const INVITE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";

export function generateInviteCode(): string {
  const bytes = crypto.randomBytes(6);
  let code = "";
  for (let i = 0; i < 6; i++) {
    code += INVITE_ALPHABET[bytes[i] % INVITE_ALPHABET.length];
  }
  return `SW-${code}`;
}

export function computeVerificationHash(parts: Record<string, string | number>): string {
  const canonical = Object.keys(parts)
    .sort()
    .map((k) => `${k}=${parts[k]}`)
    .join("|");
  return crypto.createHash("sha256").update(canonical).digest("hex").slice(0, 16).toUpperCase();
}
