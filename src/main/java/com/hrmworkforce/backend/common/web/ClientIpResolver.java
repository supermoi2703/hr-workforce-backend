package com.hrmworkforce.backend.common.web;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.regex.Pattern;

/**
 * Nơi DUY NHẤT lấy IP của client.
 * <p>
 * Trả {@code request.getRemoteAddr()}. Khi deploy sau reverse proxy (Nginx...) phải bật
 * {@code server.forward-headers-strategy: native} để có IP thật. Chỉ bật khi THẬT SỰ có proxy đứng trước:
 * không có proxy mà bật thì client tự gửi header {@code X-Forwarded-For} giả để đổi IP tùy ý.
 * <p>
 * Trên cloud, request đi trình duyệt → Vercel → Cloudflare của Render → Tomcat nên {@code getRemoteAddr()} là địa chỉ của
 * proxy. Vercel luôn ghi đè {@code X-Forwarded-For} bằng IP người dùng, các proxy sau nối thêm vào bên phải, nên địa chỉ
 * đầu tiên là IP thật. Chỉ tin khi request thật sự đi qua Vercel: {@code vercel.json} của frontend gắn khóa vào
 * {@link #SECRET_HEADER}, phải trùng {@code app.web.client-ip-secret}. Gọi thẳng vào Render thì không có khóa nên bị bỏ qua.
 */
@Component
public class ClientIpResolver {

    public static final String SECRET_HEADER = "X-Client-Ip-Secret";
    private static final Pattern IPV4 = Pattern.compile(
            "((25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)\\.){3}(25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)");
    private static final Pattern IPV6_CHARS = Pattern.compile("[0-9A-Fa-f:.]{2,45}");

    private final byte[] secret;

    public ClientIpResolver(@Value("${app.web.client-ip-secret:}") String secret) {
        this.secret = secret.strip().getBytes(StandardCharsets.UTF_8);
    }

    public String resolve(HttpServletRequest request) {
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && trusted(request.getHeader(SECRET_HEADER))) {
            String first = forwarded.split(",", 2)[0].strip();
            if (isIpLiteral(first)) {
                return first;
            }
        }
        return request.getRemoteAddr();
    }

    /** Dải CIDR gợi ý cho một IP: IPv4 là đúng địa chỉ đó (/32), IPv6 là cả dải /64; null nếu không đọc được. */
    public static String suggestedCidr(String ip) {
        String bucket = rateLimitBucket(ip);
        if (bucket.endsWith("/64")) {
            return bucket;
        }
        return IPV4.matcher(bucket).matches() ? bucket + "/32" : null;
    }

    private boolean trusted(String given) {
        return secret.length > 0 && given != null
                && MessageDigest.isEqual(secret, given.getBytes(StandardCharsets.UTF_8));
    }

    // Chỉ nhận địa chỉ viết bằng số để không bao giờ phải tra DNS theo giá trị lấy từ header.
    private static boolean isIpLiteral(String value) {
        if (IPV4.matcher(value).matches()) {
            return true;
        }
        if (value.indexOf(':') < 0 || !IPV6_CHARS.matcher(value).matches()) {
            return false;
        }
        try {
            InetAddress.getByName(value);
            return true;
        } catch (UnknownHostException e) {
            return false;
        }
    }

    /**
     * Khóa đếm rate limit theo IP: IPv4 giữ nguyên; IPv6 gom về dải /64 (một máy thường sở hữu cả dải /64
     * nên đổi địa chỉ trong dải là lách được giới hạn); IPv4 dạng {@code ::ffff:a.b.c.d} → {@code a.b.c.d}.
     */
    public static String rateLimitBucket(String ip) {
        if (ip == null || ip.isBlank()) {
            return "unknown";
        }
        if (ip.indexOf(':') < 0) {
            return ip; // IPv4 (hoặc giá trị lạ) — không phân giải DNS
        }
        try {
            // Chuỗi chứa ':' là IPv6 literal → getByName chỉ parse, không tra DNS
            InetAddress address = InetAddress.getByName(stripZone(ip));
            if (address instanceof Inet4Address) {
                return address.getHostAddress();
            }
            byte[] bytes = address.getAddress();
            StringBuilder prefix = new StringBuilder();
            for (int i = 0; i < 8; i += 2) {
                prefix.append(Integer.toHexString(((bytes[i] & 0xff) << 8) | (bytes[i + 1] & 0xff))).append(':');
            }
            return prefix.append(":/64").toString();
        } catch (UnknownHostException ex) {
            return ip;
        }
    }

    private static String stripZone(String ip) {
        int zone = ip.indexOf('%');
        return zone < 0 ? ip : ip.substring(0, zone);
    }
}
