import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import xyz.lynnhma.daggerlinker.core.SmtpClient;
import xyz.lynnhma.daggerlinker.core.TemplateRenderer;
import xyz.lynnhma.daggerlinker.model.Config;
import xyz.lynnhma.daggerlinker.model.SmsItem;

public final class DaggerLinkerSelfTest {
    public static void main(String[] args) throws Exception {
        testConfigValidation();
        testTemplateRendering();
        testSmtpWireProtocolEndToEnd();
        System.out.println("ALL DAGGERLINKER SELF-TESTS PASSED!");
    }

    private static void testConfigValidation() {
        Config cfg = Config.createDefault();
        cfg.deviceName = "LividDagger";
        cfg.smtp.host = "smtp.qq.com";
        cfg.smtp.port = 465;
        cfg.smtp.ssl = true;
        cfg.smtp.username = "sender@qq.com";
        cfg.smtp.password = "auth123456";
        cfg.smtp.nickname = "CoreNyan";
        cfg.smtp.recipients.add("rcpt@qq.com");
        assertNull("Valid config should pass validate()", cfg.validate());

        cfg.smtp.password = "";
        if (cfg.validate() == null) {
            throw new AssertionError("Empty password must fail validation");
        }
        System.out.println("[PASS] Config validation");
    }

    private static void testTemplateRendering() {
        Config cfg = Config.createDefault();
        cfg.deviceName = "CropperDagger";
        cfg.sim2Label = "副卡";
        SmsItem item = new SmsItem("10690001", "【测试】验证码 839201", 1765680000000L, 1, 2, "副卡");
        String rendered = TemplateRenderer.render(cfg.template.body, cfg, item);
        if (!rendered.contains("CropperDagger") || !rendered.contains("SIM2 (副卡)") || !rendered.contains("839201")) {
            throw new AssertionError("Unexpected template output: " + rendered);
        }
        System.out.println("[PASS] TemplateRenderer");
    }

    private static void testSmtpWireProtocolEndToEnd() throws Exception {
        List<String> receivedCommands = new ArrayList<>();
        AtomicReference<String> receivedData = new AtomicReference<>("");

        try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
            int port = server.getLocalPort();
            Thread serverThread = new Thread(() -> {
                try (Socket client = server.accept();
                     BufferedReader br = new BufferedReader(new InputStreamReader(client.getInputStream(), StandardCharsets.UTF_8));
                     BufferedWriter bw = new BufferedWriter(new OutputStreamWriter(client.getOutputStream(), StandardCharsets.UTF_8))) {

                    bw.write("220 mock.smtp.local ESMTP ready\r\n");
                    bw.flush();

                    String line;
                    boolean inData = false;
                    StringBuilder dataBuf = new StringBuilder();
                    int authStep = 0;

                    while ((line = br.readLine()) != null) {
                        if (inData) {
                            if (".".equals(line)) {
                                inData = false;
                                receivedData.set(dataBuf.toString());
                                bw.write("250 2.0.0 Ok: queued\r\n");
                                bw.flush();
                            } else {
                                dataBuf.append(line).append("\r\n");
                            }
                            continue;
                        }

                        receivedCommands.add(line);
                        if (authStep == 1) {
                            authStep = 2;
                            bw.write("334 UGFzc3dvcmQ6\r\n");
                            bw.flush();
                        } else if (authStep == 2) {
                            authStep = 0;
                            bw.write("235 2.7.0 Authentication successful\r\n");
                            bw.flush();
                        } else if (line.startsWith("EHLO")) {
                            bw.write("250-mock.smtp.local\r\n250-AUTH LOGIN PLAIN\r\n250 OK\r\n");
                            bw.flush();
                        } else if (line.equals("AUTH LOGIN")) {
                            authStep = 1;
                            bw.write("334 VXNlcm5hbWU6\r\n");
                            bw.flush();
                        } else if (line.startsWith("MAIL FROM:") || line.startsWith("RCPT TO:")) {
                            bw.write("250 OK\r\n");
                            bw.flush();
                        } else if (line.equals("DATA")) {
                            inData = true;
                            bw.write("354 End data with <CR><LF>.<CR><LF>\r\n");
                            bw.flush();
                        } else if (line.equals("QUIT")) {
                            bw.write("221 Bye\r\n");
                            bw.flush();
                            break;
                        }
                    }
                } catch (Exception e) {
                    e.printStackTrace();
                }
            });
            serverThread.start();

            Config.SmtpConfig smtp = new Config.SmtpConfig();
            smtp.host = "127.0.0.1";
            smtp.port = port;
            smtp.ssl = false;
            smtp.startTls = false;
            smtp.username = "3055581141@qq.com";
            smtp.password = "secret_code_123";
            smtp.nickname = "CoreNyan";
            smtp.recipients.add("2040266560@qq.com");

            String subject = "LynnH的短信༼つ◕_◕༽つ～";
            String body = "设备名称：LividDagger\n来源号码：10086\n短信内容：测试验证码 123456";

            new SmtpClient().sendMail(smtp, 5, subject, body);
            serverThread.join(3000);

            String rawMime = receivedData.get();
            if (!rawMime.contains("Subject: =?UTF-8?B?")) {
                throw new AssertionError("Missing RFC 2047 UTF-8 Subject header: " + rawMime);
            }
            if (!rawMime.contains("Content-Transfer-Encoding: base64")) {
                throw new AssertionError("Missing base64 body header");
            }
            // Verify decoded base64 body matches exact Chinese text
            int split = rawMime.indexOf("\r\n\r\n");
            String b64Body = rawMime.substring(split + 4).replace("\r", "").replace("\n", "");
            String decodedBody = new String(Base64.getDecoder().decode(b64Body), StandardCharsets.UTF_8);
            if (!decodedBody.contains("LividDagger") || !decodedBody.contains("123456")) {
                throw new AssertionError("Decoded body mismatch: " + decodedBody);
            }
            // Verify AUTH LOGIN base64 username & password were sent
            String expectedUserB64 = Base64.getEncoder().encodeToString("3055581141@qq.com".getBytes(StandardCharsets.UTF_8));
            String expectedPassB64 = Base64.getEncoder().encodeToString("secret_code_123".getBytes(StandardCharsets.UTF_8));
            if (!receivedCommands.contains(expectedUserB64) || !receivedCommands.contains(expectedPassB64)) {
                throw new AssertionError("AUTH LOGIN credentials not sent properly: " + receivedCommands);
            }
            System.out.println("[PASS] SmtpClient end-to-end wire protocol + UTF-8 MIME Base64");
        }
    }

    private static void assertNull(String msg, Object o) {
        if (o != null) throw new AssertionError(msg + " -> got: " + o);
    }

    private static void assertEq(Object expected, Object actual) {
        if (!String.valueOf(expected).equals(String.valueOf(actual))) {
            throw new AssertionError("Expected [" + expected + "] but got [" + actual + "]");
        }
    }
}
