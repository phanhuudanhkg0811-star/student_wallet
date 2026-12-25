import nodemailer, { type Transporter } from "nodemailer";
import type { ServerConfig } from "./config.js";
import type { WalletDb } from "./db.js";

export interface EmailDispatchResult {
  status: "SENT" | "LOGGED_ONLY" | "FAILED";
  recipient: string;
  detail: string;
}

export class EmailService {
  private readonly transporter: Transporter | null;

  constructor(
    private readonly config: ServerConfig,
    private readonly db: WalletDb,
  ) {
    if (config.smtpUser && config.smtpPass) {
      this.transporter = nodemailer.createTransport({
        host: config.smtpHost,
        port: config.smtpPort,
        secure: config.smtpSecure,
        auth: {
          user: config.smtpUser,
          pass: config.smtpPass,
        },
      });
    } else {
      this.transporter = null;
    }
  }

  get isSmtpConfigured(): boolean {
    return this.transporter !== null;
  }

  async sendSettlementNotice(params: {
    to: string;
    subject: string;
    bodyText: string;
  }): Promise<EmailDispatchResult> {
    const recipient = params.to.trim();
    const now = Date.now();

    if (!this.transporter) {
      this.recordLog(recipient, params.subject, params.bodyText, "LOGGED_ONLY", "");
      return {
        status: "LOGGED_ONLY",
        recipient,
        detail:
          "SMTP Gmail chưa cấu hình trong .env; thông báo đã được ghi lại trên server để kiểm chứng.",
      };
    }

    try {
      await this.transporter.sendMail({
        from: this.config.smtpFrom,
        to: recipient,
        subject: params.subject,
        text: params.bodyText,
      });
      this.recordLog(recipient, params.subject, params.bodyText, "SENT", "");
      return {
        status: "SENT",
        recipient,
        detail: `Đã gửi thông báo tất toán tới ${recipient}.`,
      };
    } catch (error) {
      const msg = error instanceof Error ? error.message : String(error);
      this.recordLog(recipient, params.subject, params.bodyText, "FAILED", msg);
      return {
        status: "FAILED",
        recipient,
        detail: "Không gửi được email thông báo vào lúc này. Vui lòng thử lại sau.",
      };
    }
  }

  private recordLog(
    recipient: string,
    subject: string,
    bodyText: string,
    status: string,
    errorMessage: string,
  ): void {
    this.db
      .prepare(
        `INSERT INTO email_notifications (recipient_email, subject, body_text, delivery_status, error_message, created_at)
         VALUES (?, ?, ?, ?, ?, ?)`,
      )
      .run(recipient, subject, bodyText, status, errorMessage, Date.now());
  }
}
