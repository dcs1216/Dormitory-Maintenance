import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Base64;

// Sends plain-text messages to a trusted SMTP relay listening on the same computer.
final class SmtpRelay {
    private static final String CRLF = "\r\n";
    private final int port;
    private final String sender;

    SmtpRelay(int port, String sender) {
        if (port < 1 || port > 65535 || !validAddress(sender)) {
            throw new IllegalArgumentException("請設定有效的 SMTP 連接埠與寄件人 Email。");
        }
        this.port = port;
        this.sender = sender;
    }

    static boolean validAddress(String value) {
        return value != null && value.length() <= 254
                && value.matches("[A-Za-z0-9._+%-]+@[A-Za-z0-9-]+(?:\\.[A-Za-z0-9-]+)+");
    }

    void send(String recipient, String subject, String content) throws IOException {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress("127.0.0.1", port), 2500);
            socket.setSoTimeout(2500);
            var in = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.US_ASCII));
            var out = new BufferedWriter(new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.US_ASCII));

            expect(in, 220);
            command(out, "EHLO localhost");
            expect(in, 250);
            command(out, "MAIL FROM:<" + sender + ">");
            expect(in, 250);
            command(out, "RCPT TO:<" + recipient + ">");
            expect(in, 250, 251);
            command(out, "DATA");
            expect(in, 354);
            out.write("From: <" + sender + ">" + CRLF);
            out.write("To: <" + recipient + ">" + CRLF);
            out.write("Date: " + ZonedDateTime.now().format(DateTimeFormatter.RFC_1123_DATE_TIME) + CRLF);
            out.write("Subject: =?UTF-8?B?" + Base64.getEncoder().encodeToString(subject.getBytes(StandardCharsets.UTF_8))
                    + "?=" + CRLF);
            out.write("MIME-Version: 1.0" + CRLF);
            out.write("Content-Type: text/plain; charset=UTF-8" + CRLF);
            out.write("Content-Transfer-Encoding: base64" + CRLF + CRLF);
            out.write(Base64.getMimeEncoder().encodeToString(
                    content.replace("\r\n", "\n").replace('\r', '\n').replace("\n", CRLF)
                            .getBytes(StandardCharsets.UTF_8)));
            out.write(CRLF);
            command(out, ".");
            expect(in, 250);
        }
    }

    private static void command(BufferedWriter out, String line) throws IOException {
        out.write(line + CRLF);
        out.flush();
    }

    private static void expect(BufferedReader in, int... expected) throws IOException {
        String line = in.readLine();
        while (line != null && line.length() > 3 && line.charAt(3) == '-') {
            line = in.readLine();
        }
        if (line != null && line.length() >= 3) {
            for (int code : expected) {
                if (line.startsWith(Integer.toString(code))) {
                    return;
                }
            }
        }
        throw new IOException(line == null ? "SMTP 連線中斷" : line);
    }
}
