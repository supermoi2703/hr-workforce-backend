package com.hrmworkforce.backend.common.web;

import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.apache.catalina.Context;
import org.apache.catalina.startup.Tomcat;
import org.apache.catalina.valves.RemoteIpValve;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockHttpServletRequest;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ClientIpResolverTest {

    private static final String SECRET = "khoa-dung-chung-cua-frontend-va-backend";
    private static final String PROXY = "172.64.0.10";

    @Test
    void withoutHeadersTheConnectionAddressIsUsed() {
        assertThat(resolver().resolve(request(null, null))).isEqualTo(PROXY);
    }

    @Test
    void clientIpHeaderIsUsedWhenTheSecretMatches() {
        assertThat(resolver().resolve(request("203.0.113.7", SECRET))).isEqualTo("203.0.113.7");
        assertThat(resolver().resolve(request("2402:800:61c5::9", SECRET))).isEqualTo("2402:800:61c5::9");
    }

    @Test
    void forgedHeaderWithoutTheRightSecretIsIgnored() {
        assertThat(resolver().resolve(request("203.0.113.7", null))).isEqualTo(PROXY);
        assertThat(resolver().resolve(request("203.0.113.7", "sai"))).isEqualTo(PROXY);
        assertThat(resolver().resolve(request("203.0.113.7", ""))).isEqualTo(PROXY);
    }

    @Test
    void forwardedForIsNeverReadEvenWithTheRightSecret() {
        MockHttpServletRequest onlyForwarded = request(null, SECRET);
        onlyForwarded.addHeader("X-Forwarded-For", "198.51.100.1");
        MockHttpServletRequest both = request("203.0.113.7", SECRET);
        both.addHeader("X-Forwarded-For", "198.51.100.1");

        assertThat(resolver().resolve(onlyForwarded)).isEqualTo(PROXY);
        assertThat(resolver().resolve(both)).isEqualTo("203.0.113.7");
    }

    @Test
    void headerIsNeverTrustedWhenNoSecretIsConfigured() {
        ClientIpResolver unconfigured = new ClientIpResolver(" ");

        assertThat(unconfigured.resolve(request("203.0.113.7", ""))).isEqualTo(PROXY);
        assertThat(unconfigured.resolve(request("203.0.113.7", " "))).isEqualTo(PROXY);
    }

    @Test
    void valuesThatAreNotIpLiteralsAreIgnored() {
        for (String value : List.of("", "localhost", "evil.example", "203.0.113", "203.0.113.999", "3405803783",
                "203.0.113.7, 198.51.100.1", "$ip", "abcd", "1:2", "::ffff:evil")) {
            assertThat(resolver().resolve(request(value, SECRET))).as(value).isEqualTo(PROXY);
        }
    }

    @Test
    void suggestedCidrIsTheAddressForIpv4AndTheSlash64ForIpv6() {
        assertThat(ClientIpResolver.suggestedCidr("203.0.113.7")).isEqualTo("203.0.113.7/32");
        assertThat(ClientIpResolver.suggestedCidr("2402:800:61c5:12:a:b:c:d")).isEqualTo("2402:800:61c5:12::/64");
        assertThat(ClientIpResolver.suggestedCidr(null)).isNull();
    }

    /*
     Chạy Tomcat thật với RemoteIpValve như cấu hình cloud (forward-headers-strategy: native). Client tự gửi
     X-Forwarded-For giả thì IP vẫn phải là giá trị trong X-Client-Ip; sai khóa thì là địa chỉ proxy gần nhất.
     */
    @Test
    void forgedForwardedForDoesNotChangeTheIpBehindRemoteIpValve(@TempDir Path dir) throws Exception {
        Tomcat tomcat = new Tomcat();
        tomcat.setBaseDir(dir.toString());
        tomcat.setPort(0);
        tomcat.getEngine().getPipeline().addValve(new RemoteIpValve());
        Context context = tomcat.addContext("", dir.toString());
        Tomcat.addServlet(context, "ip", new HttpServlet() {
            @Override
            protected void doGet(HttpServletRequest request, HttpServletResponse response) throws IOException {
                response.getWriter().write(resolver().resolve(request));
            }
        });
        context.addServletMappingDecoded("/", "ip");
        tomcat.start();
        try {
            URI uri = URI.create("http://127.0.0.1:" + tomcat.getConnector().getLocalPort() + "/");
            assertThat(call(uri, "198.51.100.1, 172.64.0.10, 10.1.2.3", SECRET)).isEqualTo("203.0.113.7");
            assertThat(call(uri, "198.51.100.1", SECRET)).isEqualTo("203.0.113.7");
            assertThat(call(uri, "198.51.100.1, 172.64.0.10", "sai")).isEqualTo("172.64.0.10");
        } finally {
            tomcat.stop();
            tomcat.destroy();
        }
    }

    private static String call(URI uri, String forwardedFor, String secret) throws Exception {
        try (HttpClient client = HttpClient.newHttpClient()) {
            return client.send(HttpRequest.newBuilder(uri).header("X-Forwarded-For", forwardedFor)
                    .header("X-Client-Ip", "203.0.113.7").header("X-Client-Ip-Secret", secret).build(), HttpResponse.BodyHandlers.ofString()).body();
        }
    }

    private static ClientIpResolver resolver() {
        return new ClientIpResolver(SECRET);
    }

    private static MockHttpServletRequest request(String ip, String secret) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr(PROXY);
        if (ip != null) {
            request.addHeader("X-Client-Ip", ip);
        }
        if (secret != null) {
            request.addHeader("X-Client-Ip-Secret", secret);
        }
        return request;
    }

    @Test
    void ipv4IsKeptAsIs() {
        assertThat(ClientIpResolver.rateLimitBucket("192.168.1.10")).isEqualTo("192.168.1.10");
    }

    @Test
    void ipv6IsGroupedBySlash64() {
        assertThat(ClientIpResolver.rateLimitBucket("2001:db8:abcd:12:1:2:3:4")).isEqualTo("2001:db8:abcd:12::/64");
        assertThat(ClientIpResolver.rateLimitBucket("2001:db8:abcd:12::ffff"))
                .isEqualTo(ClientIpResolver.rateLimitBucket("2001:db8:abcd:12:aaaa:bbbb:cccc:dddd"));
        assertThat(ClientIpResolver.rateLimitBucket("2001:db8:abcd:13::1"))
                .isNotEqualTo(ClientIpResolver.rateLimitBucket("2001:db8:abcd:12::1"));
    }

    @Test
    void ipv4MappedIpv6IsTreatedAsIpv4() {
        assertThat(ClientIpResolver.rateLimitBucket("::ffff:1.2.3.4")).isEqualTo("1.2.3.4");
    }

    @Test
    void loopbackAndZoneIdAreHandled() {
        assertThat(ClientIpResolver.rateLimitBucket("0:0:0:0:0:0:0:1")).isEqualTo("0:0:0:0::/64");
        assertThat(ClientIpResolver.rateLimitBucket("fe80::1%eth0")).isEqualTo("fe80:0:0:0::/64");
    }

    @Test
    void missingAddressFallsBackToUnknown() {
        assertThat(ClientIpResolver.rateLimitBucket(null)).isEqualTo("unknown");
        assertThat(ClientIpResolver.rateLimitBucket(" ")).isEqualTo("unknown");
    }
}
