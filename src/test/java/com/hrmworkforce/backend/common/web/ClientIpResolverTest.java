package com.hrmworkforce.backend.common.web;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import static org.assertj.core.api.Assertions.assertThat;

class ClientIpResolverTest {

    @Test
    void resolveReturnsRemoteAddress() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr("203.0.113.7");

        assertThat(new ClientIpResolver().resolve(request)).isEqualTo("203.0.113.7");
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
