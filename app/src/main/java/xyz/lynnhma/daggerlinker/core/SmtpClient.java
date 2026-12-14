package xyz.lynnhma.daggerlinker.core;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Base64;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

import xyz.lynnhma.daggerlinker.model.Config;

/**
 * Zero-dependency RFC 5321 / RFC 4954 / RFC 2047 SMTP client supporting:
 * - Implicit SSL/TLS (port 465, e.g. QQ Mail smtp.qq.com)
 * - STARTTLS upgrade (port 587)
 * - AUTH LOGIN & AUTH PLAIN
 * - Full UTF-8 Base64 Subject, Display Name, and Body (safe for Chinese & emoji/kaomoji)
 */
public final class SmtpClient {

    private final SSLSocketFactory sslSocketFactory;

    public SmtpClient() {
        this((SSLSocketFactory) SSLSocketFactory.getDefault());
    }

    public SmtpClient(SSLSocketFactory sslSocketFactory) {
        this.sslSocketFactory = sslSocketFactory;
    }

    public void sendMail(Config.SmtpConfig smtp, int timeoutSec, String subject, String plainBody) throws IOException {
        if (smtp == null) throw new IOException("SMTP config is null");
        List<String> recipients = smtp.recipients;
        if (recipients == null || recipients.isEmpty()) {
            throw new IOException("No recipients configured");
        }

        int timeoutMs = Math.max(3, timeoutSec) * 1000;
        Socket socket = null;
        try {
            if (smtp.ssl) {
                Socket raw = new Socket();
                raw.connect(new InetSocketAddress(smtp.host, smtp.port), timeoutMs);
                raw.setSoTimeout(timeoutMs);
                SSLSocket sslSocket = (SSLSocket) sslSocketFactory.createSocket(raw, smtp.host, smtp.port, true);
                sslSocket.setSoTimeout(timeoutMs);
                sslSocket.startHandshake();
                socket = sslSocket;
            } else {
                Socket plain = new Socket();
                plain.connect(new InetSocketAddress(smtp.host, smtp.port), timeoutMs);
                plain.setSoTimeout(timeoutMs);
                socket = plain;
            }

            BufferedReader reader = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
            BufferedWriter writer = new BufferedWriter(new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8));

            // 1. Server greeting (220)
            expectCode(reader, 220, "GREETING");

            // 2. EHLO
            String ehloResp = sendCommand(writer, reader, "EHLO daggerlinker.local", 250);

            // 3. Optional STARTTLS (port 587)
            if (!smtp.ssl && smtp.startTls) {
                sendCommand(writer, reader, "STARTTLS", 220);
                SSLSocket upgraded = (SSLSocket) sslSocketFactory.createSocket(socket, smtp.host, smtp.port, true);
                upgraded.setSoTimeout(timeoutMs);
                upgraded.startHandshake();
                socket = upgraded;
                reader = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
                writer = new BufferedWriter(new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8));
                ehloResp = sendCommand(writer, reader, "EHLO daggerlinker.local", 250);
            }

            // 4. Authentication (prefer AUTH LOGIN; fallback to AUTH PLAIN if server only advertises PLAIN)
            String upperEhlo = ehloResp.toUpperCase(Locale.US);
            if (!upperEhlo.contains("LOGIN") && upperEhlo.contains("PLAIN")) {
                String plainToken = Base64.getEncoder().encodeToString(
                        ("\u0000" + smtp.username + "\u0000" + smtp.password).getBytes(StandardCharsets.UTF_8)
                );
                sendCommand(writer, reader, "AUTH PLAIN " + plainToken, 235);
            } else {
                sendCommand(writer, reader, "AUTH LOGIN", 334);
                sendCommand(writer, reader, Base64.getEncoder().encodeToString(smtp.username.getBytes(StandardCharsets.UTF_8)), 334);
                sendCommand(writer, reader, Base64.getEncoder().encodeToString(smtp.password.getBytes(StandardCharsets.UTF_8)), 235);
            }

            // 5. MAIL FROM / RCPT TO
            sendCommand(writer, reader, "MAIL FROM:<" + sanitizeAddress(smtp.username) + ">", 250);
            for (String rcpt : recipients) {
                String cleanRcpt = sanitizeAddress(rcpt);
                if (!cleanRcpt.isEmpty()) {
                    sendCommand(writer, reader, "RCPT TO:<" + cleanRcpt + ">", 250, 251);
                }
            }

            // 6. DATA
            sendCommand(writer, reader, "DATA", 354);
            String mime = buildMimeMessage(smtp, subject, plainBody);
            writer.write(mime);
            writer.write("\r\n.\r\n");
            writer.flush();
            expectCode(reader, 250, "DATA_END");

            // 7. QUIT (best-effort)
            try {
                writer.write("QUIT\r\n");
                writer.flush();
            } catch (IOException ignored) {
            }
        } finally {
            if (socket != null) {
                try {
                    socket.close();
                } catch (IOException ignored) {
                }
            }
        }
    }

    static String buildMimeMessage(Config.SmtpConfig smtp, String subject, String plainBody) {
        StringBuilder sb = new StringBuilder();
        String fromAddr = sanitizeAddress(smtp.username);
        String nick = smtp.nickname == null ? "" : smtp.nickname.trim();
        if (!nick.isEmpty()) {
            sb.append("From: ").append(encodeHeaderWord(nick)).append(" <").append(fromAddr).append(">\r\n");
        } else {
            sb.append("From: <").append(fromAddr).append(">\r\n");
        }

        StringBuilder toHeader = new StringBuilder();
        for (int i = 0; i < smtp.recipients.size(); i++) {
            String r = sanitizeAddress(smtp.recipients.get(i));
            if (r.isEmpty()) continue;
            if (toHeader.length() > 0) toHeader.append(", ");
            toHeader.append("<").append(r).append(">");
        }
        sb.append("To: ").append(toHeader).append("\r\n");
        sb.append("Subject: ").append(encodeHeaderWord(subject == null ? "" : subject)).append("\r\n");

        SimpleDateFormat rfc2822 = new SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss Z", Locale.US);
        sb.append("Date: ").append(rfc2822.format(new Date())).append("\r\n");

        String domain = fromAddr.contains("@") ? fromAddr.substring(fromAddr.indexOf('@') + 1) : "daggerlinker.local";
        sb.append("Message-ID: <").append(UUID.randomUUID()).append("@").append(domain).append(">\r\n");
        sb.append("MIME-Version: 1.0\r\n");
        sb.append("Content-Type: text/plain; charset=UTF-8\r\n");
        sb.append("Content-Transfer-Encoding: base64\r\n");
        sb.append("\r\n");

        String normalizedBody = (plainBody == null ? "" : plainBody).replace("\r\n", "\n").replace("\n", "\r\n");
        String encodedBody = Base64.getMimeEncoder(76, new byte[]{'\r', '\n'})
                .encodeToString(normalizedBody.getBytes(StandardCharsets.UTF_8));
        sb.append(encodedBody);
        return sb.toString();
    }

    static String encodeHeaderWord(String text) {
        if (text == null || text.isEmpty()) return "";
        String clean = text.replace("\r", "").replace("\n", " ");
        String b64 = Base64.getEncoder().encodeToString(clean.getBytes(StandardCharsets.UTF_8));
        return "=?UTF-8?B?" + b64 + "?=";
    }

    private static String sanitizeAddress(String addr) {
        if (addr == null) return "";
        return addr.trim().replace("\r", "").replace("\n", "").replace("<", "").replace(">", "");
    }

    private static String sendCommand(BufferedWriter writer, BufferedReader reader, String cmd, int... expectedCodes) throws IOException {
        writer.write(cmd);
        writer.write("\r\n");
        writer.flush();
        return expectCode(reader, expectedCodes, cmd.startsWith("AUTH") ? "AUTH" : cmd.split(" ")[0]);
    }

    private static String expectCode(BufferedReader reader, int expectedCode, String stage) throws IOException {
        return expectCode(reader, new int[]{expectedCode}, stage);
    }

    private static String expectCode(BufferedReader reader, int[] expectedCodes, String stage) throws IOException {
        StringBuilder full = new StringBuilder();
        int code = -1;
        while (true) {
            String line = reader.readLine();
            if (line == null) {
                throw new IOException("SMTP closed unexpectedly at " + stage);
            }
            if (full.length() > 0) full.append('\n');
            full.append(line);
            if (line.length() >= 3) {
                try {
                    code = Integer.parseInt(line.substring(0, 3));
                } catch (NumberFormatException ignored) {
                }
            }
            // RFC 5321 multiline reply uses '-' at index 3; final line uses ' ' or EOL
            if (line.length() < 4 || line.charAt(3) != '-') {
                break;
            }
        }
        for (int ok : expectedCodes) {
            if (code == ok) return full.toString();
        }
        throw new IOException("SMTP error at " + stage + " (code " + code + "): " + full);
    }
}
