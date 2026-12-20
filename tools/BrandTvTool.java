import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import com.sun.net.httpserver.HttpsConfigurator;
import com.sun.net.httpserver.HttpsServer;
import java.io.FileInputStream;
import java.net.InetSocketAddress;
import java.security.KeyStore;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fake TVs of other brands for trying GoatRemote without the real ones: a Roku (HTTP on 8060), a Samsung (HTTP and
 * WebSocket on 8001) and an LG (WebSocket on 3000, pointer socket on 3002). Every key, text and app the phone sends is
 * printed. Also a VIZIO (HTTPS 7345), a Philips without pairing (HTTP 1925), an older Panasonic (HTTP 55000), a Xiaomi
 * (HTTP 6095) and a Fire TV (DIAL 8009, HTTPS 8080). Run: java tools/BrandTvTool.java [roku] [samsung] [lg] [vizio]
 * [philips] [panasonic] [xiaomi] [firetv] (Roku, Samsung and LG without arguments). The HTTPS ones need a keystore:
 * -Dkeystore=fake.p12 (PKCS12, password "fakepass"; keytool -genkeypair -keyalg RSA -storetype PKCS12 makes one).
 * From the Android emulator the PC is 10.0.2.2.
 *
 * The Samsung and the LG ask nothing: they accept the phone at once (as if their owner said yes on the TV). The VIZIO
 * and the Fire TV take the PIN 1234.
 */
public class BrandTvTool {
    public static void main(String[] args) throws Exception {
        boolean all = args.length == 0;
        if (all || has(args, "roku")) serve(8060, BrandTvTool::roku);
        if (all || has(args, "samsung")) serve(8001, BrandTvTool::samsung);
        if (all || has(args, "lg")) {
            serve(3000, BrandTvTool::lg);
            serve(3002, BrandTvTool::lgPointer);
        }
        if (has(args, "vizio")) http(7345, true, BrandTvTool::vizio);
        if (has(args, "philips")) http(1925, false, BrandTvTool::philips);
        if (has(args, "panasonic")) http(55000, false, BrandTvTool::panasonic);
        if (has(args, "xiaomi")) http(6095, false, BrandTvTool::xiaomi);
        if (has(args, "firetv")) {
            http(8009, false, BrandTvTool::fireTvDial);
            http(8080, true, BrandTvTool::fireTv);
        }
        System.out.println("Fake brand TVs ready.");
        Thread.currentThread().join();
    }

    private static boolean has(String[] args, String name) {
        for (String a : args) if (a.equals(name)) return true;
        return false;
    }

    interface Handler { void handle(Conn conn) throws Exception; }

    private static void serve(int port, Handler handler) throws IOException {
        ServerSocket server = new ServerSocket(port);
        Thread t = new Thread(() -> {
            while (true) {
                try {
                    Socket s = server.accept();
                    new Thread(() -> {
                        try { handler.handle(new Conn(s)); } catch (Exception e) { /* the phone went */ }
                        try { s.close(); } catch (IOException ignored) {}
                    }).start();
                } catch (IOException e) { return; }
            }
        });
        t.setDaemon(true);
        t.start();
        System.out.println("Listening on " + port);
    }

    // ---- Roku ----

    private static void roku(Conn c) throws Exception {
        String head = c.head();
        String[] first = head.split("\r\n")[0].split(" ");
        String method = first[0], path = first[1];
        if (method.equals("POST")) {
            System.out.println("Roku: " + path);
            c.http(200, "text/plain", "");
        } else if (path.startsWith("/query/device-info")) {
            c.http(200, "text/xml", "<?xml version=\"1.0\"?><device-info><serial-number>FAKE0001</serial-number>"
                + "<user-device-name>Fake Roku</user-device-name><model-name>Roku Ultra</model-name>"
                + "<vendor-name>Roku</vendor-name><power-mode>PowerOn</power-mode></device-info>");
        } else if (path.startsWith("/query/active-app")) {
            c.http(200, "text/xml", "<active-app><app id=\"12\" type=\"appl\">Netflix</app></active-app>");
        } else if (path.startsWith("/query/apps")) {
            c.http(200, "text/xml", "<apps><app id=\"12\" type=\"appl\">Netflix</app><app id=\"837\" type=\"appl\">YouTube</app>"
                + "<app id=\"2213\" type=\"appl\">Roku Media Player</app></apps>");
        } else {
            c.http(404, "text/plain", "");
        }
    }

    // ---- Samsung ----

    private static void samsung(Conn c) throws Exception {
        String head = c.head();
        String path = head.split("\r\n")[0].split(" ")[1];
        if (!head.toLowerCase().contains("upgrade: websocket")) {
            c.http(200, "application/json", "{\"id\":\"uuid:fake-samsung-1\",\"name\":\"[TV] Fake Samsung\",\"device\":{\"id\":\"uuid:fake-samsung-1\","
                + "\"name\":\"[TV] Fake Samsung\",\"modelName\":\"QE55Q60\",\"PowerState\":\"on\"}}");
            return;
        }
        c.upgrade(head);
        System.out.println("Samsung: connected " + (path.contains("token=") ? "with a token" : "(new phone)"));
        c.send("{\"event\":\"ms.channel.connect\",\"data\":{\"id\":\"1\",\"token\":\"FAKETOKEN\"}}");
        String message;
        while ((message = c.receive()) != null) {
            if (message.contains("ed.installedApp.get")) {
                c.send("{\"event\":\"ed.installedApp.get\",\"data\":{\"data\":[{\"appId\":\"11101200001\",\"name\":\"Netflix\",\"app_type\":2},"
                    + "{\"appId\":\"111299001912\",\"name\":\"YouTube\",\"app_type\":2}]}}");
            } else {
                System.out.println("Samsung: " + message);
            }
        }
    }

    // ---- LG ----

    private static void lg(Conn c) throws Exception {
        c.upgrade(c.head());
        String message;
        while ((message = c.receive()) != null) {
            message = message.replace("\\/", "/");
            String id = find(message, "\"id\":\"([^\"]*)\"");
            String type = find(message, "\"type\":\"([^\"]*)\"");
            String uri = find(message, "\"uri\":\"([^\"]*)\"");
            if ("register".equals(type)) {
                System.out.println("LG: register " + (message.contains("client-key") ? "with a key" : "(new phone)"));
                c.send("{\"type\":\"registered\",\"id\":\"" + id + "\",\"payload\":{\"client-key\":\"FAKEKEY\"}}");
            } else if ("ssap://audio/getVolume".equals(uri)) {
                c.send("{\"type\":\"response\",\"id\":\"" + id + "\",\"payload\":{\"volumeStatus\":{\"volume\":15,\"muteStatus\":false}}}");
            } else if ("ssap://com.webos.applicationManager/getForegroundAppInfo".equals(uri)) {
                c.send("{\"type\":\"response\",\"id\":\"" + id + "\",\"payload\":{\"appId\":\"netflix\"}}");
            } else if ("ssap://com.webos.service.networkinput/getPointerInputSocket".equals(uri)) {
                String host = c.localHost();
                c.send("{\"type\":\"response\",\"id\":\"" + id + "\",\"payload\":{\"socketPath\":\"ws://" + host + ":3002/pointer\"}}");
            } else if ("ssap://com.webos.applicationManager/listLaunchPoints".equals(uri)) {
                c.send("{\"type\":\"response\",\"id\":\"" + id + "\",\"payload\":{\"launchPoints\":[{\"id\":\"netflix\",\"title\":\"Netflix\"},"
                    + "{\"id\":\"youtube.leanback.v4\",\"title\":\"YouTube\"}]}}");
            } else if ("ssap://system/getSystemInfo".equals(uri)) {
                c.send("{\"type\":\"response\",\"id\":\"" + id + "\",\"payload\":{\"modelName\":\"OLED55C3\"}}");
            } else {
                System.out.println("LG: " + message);
                if ("request".equals(type)) c.send("{\"type\":\"response\",\"id\":\"" + id + "\",\"payload\":{\"returnValue\":true}}");
            }
        }
    }

    private static void lgPointer(Conn c) throws Exception {
        c.upgrade(c.head());
        String message;
        while ((message = c.receive()) != null) System.out.println("LG pointer: " + message.replace("\n", " ").trim());
    }

    private static String find(String text, String regex) {
        Matcher m = Pattern.compile(regex).matcher(text);
        return m.find() ? m.group(1) : null;
    }

    // ---- The HTTP brands ----

    interface Web { String[] handle(String method, String path, String body, HttpExchange ex) throws Exception; }

    /** An HTTP(S) fake: [web] gives {status, body}; every request is printed. */
    private static void http(int port, boolean secure, Web web) throws Exception {
        HttpServer server;
        if (secure) {
            HttpsServer https = HttpsServer.create(new InetSocketAddress(port), 0);
            KeyStore store = KeyStore.getInstance("PKCS12");
            char[] pass = "fakepass".toCharArray();
            try (FileInputStream in = new FileInputStream(System.getProperty("keystore", "fake.p12"))) { store.load(in, pass); }
            KeyManagerFactory keys = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
            keys.init(store, pass);
            SSLContext tls = SSLContext.getInstance("TLS");
            tls.init(keys.getKeyManagers(), null, null);
            https.setHttpsConfigurator(new HttpsConfigurator(tls));
            server = https;
        } else {
            server = HttpServer.create(new InetSocketAddress(port), 0);
        }
        server.createContext("/", ex -> {
            try {
                String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                String path = ex.getRequestURI().getRawPath() + (ex.getRequestURI().getRawQuery() != null ? "?" + ex.getRequestURI().getRawQuery() : "");
                String[] reply = web.handle(ex.getRequestMethod(), path, body, ex);
                byte[] bytes = reply[1].getBytes(StandardCharsets.UTF_8);
                ex.sendResponseHeaders(Integer.parseInt(reply[0]), bytes.length == 0 ? -1 : bytes.length);
                if (bytes.length > 0) ex.getResponseBody().write(bytes);
            } catch (Exception e) {
                e.printStackTrace();
            } finally {
                ex.close();
            }
        });
        server.start();
        System.out.println("Listening on " + port + (secure ? " (HTTPS)" : ""));
    }

    private static String[] ok(String body) { return new String[] {"200", body}; }

    private static final String VOK = "\"STATUS\":{\"RESULT\":\"SUCCESS\"}";

    private static String[] vizio(String method, String path, String body, HttpExchange ex) {
        if (path.equals("/pairing/start")) { System.out.println("VIZIO: showing PIN 1234"); return ok("{" + VOK + ",\"ITEM\":{\"PAIRING_REQ_TOKEN\":7,\"CHALLENGE_TYPE\":1}}"); }
        if (path.equals("/pairing/pair")) {
            boolean right = body.contains("\"1234\"");
            System.out.println("VIZIO: PIN " + (right ? "right" : "wrong"));
            return ok(right ? "{" + VOK + ",\"ITEM\":{\"AUTH_TOKEN\":\"VTOKEN\"}}" : "{\"STATUS\":{\"RESULT\":\"CHALLENGE_INCORRECT\"}}");
        }
        if (path.equals("/state/device/deviceinfo")) return ok("{" + VOK + ",\"ITEMS\":[{\"VALUE\":{\"MODEL_NAME\":\"V705-J\",\"NAME\":\"Fake VIZIO\"}}]}");
        if (!"VTOKEN".equals(ex.getRequestHeaders().getFirst("AUTH"))) return ok("{\"STATUS\":{\"RESULT\":\"REQUIRES_PAIRING\"}}");
        if (path.equals("/app/current")) return ok("{" + VOK + ",\"ITEM\":{\"VALUE\":{\"NAME_SPACE\":3,\"APP_ID\":\"1\",\"MESSAGE\":null}}}");
        if (path.equals("/state/device/power_mode")) return ok("{" + VOK + ",\"ITEMS\":[{\"VALUE\":1}]}");
        if (method.equals("PUT")) System.out.println("VIZIO: " + path + " " + body);
        return ok("{" + VOK + "}");
    }

    private static String[] philips(String method, String path, String body, HttpExchange ex) {
        if (path.equals("/6/system")) return ok("{\"name\":\"Fake Philips\",\"api_version\":{\"Major\":6}}");
        if (path.equals("/6/powerstate")) return ok("{\"powerstate\":\"On\"}");
        if (path.equals("/6/audio/volume")) return ok("{\"current\":14,\"max\":60,\"muted\":false}");
        if (path.equals("/6/applications")) return ok("{\"applications\":[{\"id\":\"yt\",\"label\":\"YouTube\",\"intent\":{\"component\":{\"packageName\":\"com.google.youtube\"}}}]}");
        if (method.equals("POST")) System.out.println("Philips: " + path + " " + body);
        return ok("{}");
    }

    private static String[] panasonic(String method, String path, String body, HttpExchange ex) {
        if (path.equals("/nrc/ddd.xml")) return ok("<root><device><friendlyName>Fake VIERA</friendlyName><manufacturer>Panasonic</manufacturer><modelName>TX-55</modelName><UDN>uuid:fake-viera</UDN></device></root>");
        if (path.equals("/nrc/sdd_0.xml")) return ok("<actionList><action><name>X_SendKey</name></action></actionList>");
        String action = String.valueOf(ex.getRequestHeaders().getFirst("SOAPACTION"));
        if (action.contains("GetVolume")) return ok("<s:Envelope><s:Body><u:GetVolumeResponse><CurrentVolume>21</CurrentVolume></u:GetVolumeResponse></s:Body></s:Envelope>");
        if (action.contains("X_GetAppList")) return ok("<s:Envelope><s:Body><u:X_GetAppListResponse><X_AppList>vc_app&apos;product_id=0010000200000001&apos;Netflix&apos;vc_app&apos;product_id=0070000200180001&apos;YouTube&apos;</X_AppList></u:X_GetAppListResponse></s:Body></s:Envelope>");
        Matcher m = Pattern.compile("<X_KeyEvent>([^<]*)</X_KeyEvent>|<X_LaunchKeyword>([^<]*)</X_LaunchKeyword>").matcher(body);
        if (m.find()) System.out.println("Panasonic: " + (m.group(1) != null ? m.group(1) : m.group(2)));
        return ok("<s:Envelope><s:Body></s:Body></s:Envelope>");
    }

    private static String[] xiaomi(String method, String path, String body, HttpExchange ex) {
        if (path.startsWith("/request?action=isalive")) return ok("{\"status\":0,\"data\":{\"devicename\":\"Fake Mi TV\"}}");
        if (path.startsWith("/general?action=getVolum")) return ok("{\"data\":\"{\\\"volum\\\":9}\"}");
        if (path.startsWith("/controller?action=getinstalledapp")) return ok("{\"data\":{\"AppInfo\":[{\"PackageName\":\"com.netflix.ninja\",\"AppName\":\"Netflix\"}]}}");
        System.out.println("Xiaomi: " + path);
        return ok("{\"status\":0}");
    }

    private static String[] fireTvDial(String method, String path, String body, HttpExchange ex) {
        if (path.startsWith("/apps/FireTVRemote")) {
            if (method.equals("POST")) System.out.println("Fire TV: woken");
            return new String[] {method.equals("POST") ? "201" : "200", "<service><name>FireTVRemote</name><state>stopped</state></service>"};
        }
        return new String[] {"404", ""};
    }

    private static String[] fireTv(String method, String path, String body, HttpExchange ex) {
        if (!"0987654321".equals(ex.getRequestHeaders().getFirst("X-Api-Key"))) return new String[] {"403", "{\"description\":\"missing api key\"}"};
        if (path.equals("/v1/FireTV/pin/display")) { System.out.println("Fire TV: showing PIN 1234"); return ok("{\"description\":\"OK\"}"); }
        if (path.equals("/v1/FireTV/pin/verify")) {
            boolean right = body.contains("\"1234\"");
            System.out.println("Fire TV: PIN " + (right ? "right" : "wrong"));
            return right ? ok("{\"description\":\"FTOKEN\"}") : new String[] {"400", "{\"description\":\"Invalid PIN\"}"};
        }
        if (!"FTOKEN".equals(ex.getRequestHeaders().getFirst("X-Client-Token"))) return new String[] {"403", "{\"description\":\"missing client token\"}"};
        if (path.equals("/v1/FireTV/appsV2")) return ok("[{\"appId\":\"com.netflix.ninja\",\"name\":\"Netflix\",\"isInstalled\":true},{\"appId\":\"com.amazon.avod\",\"name\":\"Prime Video\",\"isInstalled\":true}]");
        if (path.equals("/v1/FireTV")) return ok("{\"isVolumeControlsSupported\":true}");
        if (method.equals("POST")) System.out.println("Fire TV: " + path + " " + body);
        return ok("{\"description\":\"OK\"}");
    }

    // ---- HTTP and WebSocket, just enough ----

    static class Conn {
        final Socket socket;
        final InputStream in;
        final OutputStream out;

        Conn(Socket s) throws IOException {
            socket = s;
            in = s.getInputStream();
            out = s.getOutputStream();
        }

        String localHost() {
            String h = socket.getLocalAddress().getHostAddress();
            // The emulator reaches the PC as 10.0.2.2, whatever address the PC answers from.
            return h.equals("127.0.0.1") ? "10.0.2.2" : h;
        }

        String head() throws IOException {
            StringBuilder b = new StringBuilder();
            while (!b.toString().endsWith("\r\n\r\n")) {
                int x = in.read();
                if (x < 0) throw new IOException("closed");
                b.append((char) x);
            }
            return b.toString();
        }

        void http(int status, String type, String body) throws IOException {
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            out.write(("HTTP/1.1 " + status + " OK\r\nContent-Type: " + type + "\r\nContent-Length: " + bytes.length
                + "\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
            out.write(bytes);
            out.flush();
        }

        void upgrade(String head) throws Exception {
            String key = find(head, "(?i)Sec-WebSocket-Key: *([^\r\n]+)");
            String accept = Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-1")
                .digest((key.trim() + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").getBytes(StandardCharsets.US_ASCII)));
            out.write(("HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Accept: "
                + accept + "\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
            out.flush();
        }

        synchronized void send(String text) throws IOException {
            byte[] b = text.getBytes(StandardCharsets.UTF_8);
            ByteArrayOutputStream f = new ByteArrayOutputStream();
            f.write(0x81);
            if (b.length < 126) f.write(b.length);
            else { f.write(126); f.write(b.length >> 8); f.write(b.length & 0xFF); }
            f.write(b);
            out.write(f.toByteArray());
            out.flush();
        }

        String receive() throws IOException {
            while (true) {
                int b0 = in.read();
                if (b0 < 0) return null;
                int b1 = in.read();
                long len = b1 & 0x7F;
                if (len == 126) len = (in.read() << 8) | in.read();
                else if (len == 127) { len = 0; for (int i = 0; i < 8; i++) len = (len << 8) | in.read(); }
                byte[] mask = new byte[4];
                if ((b1 & 0x80) != 0) for (int i = 0; i < 4; i++) mask[i] = (byte) in.read();
                byte[] p = new byte[(int) len];
                for (int i = 0; i < len; i++) p[i] = (byte) (in.read() ^ mask[i % 4]);
                int op = b0 & 0x0F;
                if (op == 8) return null;
                if (op == 9) continue;
                if (op == 1) return new String(p, StandardCharsets.UTF_8);
            }
        }
    }
}
