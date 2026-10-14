package com.hrmworkforce.backend.common.web;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.stereotype.Component;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.UnknownHostException;

/**
 * Nơi DUY NHẤT lấy IP của client.
 * <p>
 * Trả {@code request.getRemoteAddr()}. Khi deploy sau reverse proxy (Nginx...) phải bật
 * {@code server.forward-headers-strategy: native} để có IP thật. Chỉ bật khi THẬT SỰ có proxy đứng trước:
 * không có proxy mà bật thì client tự gửi header {@code X-Forwarded-For} giả để đổi IP tùy ý.
 */
@Component
public class ClientIpResolver {

    public String resolve(HttpServletRequest request) {
        return request.getRemoteAddr();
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
