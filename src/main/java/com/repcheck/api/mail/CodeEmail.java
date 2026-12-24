package com.repcheck.api.mail;

/** The one email RepCheck sends: a 6-digit code. */
public record CodeEmail(String subject, String text, String html) {

    public static CodeEmail forSignup(String code) {
        return of(code, "Your sign-up code", "Enter it in RepCheck to finish creating your account.");
    }

    public static CodeEmail forReset(String code) {
        return of(code, "Your password code", "Enter it in RepCheck to choose a new password.");
    }

    public static CodeEmail forConfirm(String code) {
        return of(code, "Confirm your email", "Enter it in RepCheck to confirm that this email is yours.");
    }

    private static CodeEmail of(String code, String title, String what) {
        String footer = "It works for 15 minutes. If you did not ask for this, ignore this email and nothing changes.";
        String text = title + ": " + code + "\n\n" + what + "\n" + footer + "\n\nRepCheck";
        String html = """
                <div style="background:#f1f1ef;padding:32px 16px;font-family:-apple-system,'Segoe UI',Roboto,Arial,sans-serif;color:#111113">
                <div style="max-width:420px;margin:0 auto;background:#ffffff;border-radius:18px;padding:28px">
                <p style="margin:0;font-size:15px;font-weight:700;color:#d42a2f">RepCheck</p>
                <p style="margin:18px 0 0;font-size:20px;font-weight:700">%s</p>
                <p style="margin:14px 0;font-size:36px;font-weight:700;letter-spacing:8px">%s</p>
                <p style="margin:0;font-size:15px;line-height:1.5">%s</p>
                <p style="margin:14px 0 0;font-size:13px;line-height:1.5;color:#6c6c70">%s</p>
                </div></div>
                """.formatted(title, code, what, footer);
        return new CodeEmail(code + " is your RepCheck code", text, html);
    }
}
