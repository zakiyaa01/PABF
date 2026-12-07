package com.unand.asrama.security;

import jakarta.annotation.PostConstruct;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Resolver IP klien yang aman untuk rate limiting dengan dukungan daftar Trusted Proxy berbasis IP/CIDR.
 *
 * Prinsip keamanan:
 * - Default aman: jika app.security.rate-limit.trusted-proxies kosong, header X-Forwarded-For
 *   TIDAK PERNAH dipercaya dan selalu menggunakan request.getRemoteAddr().
 * - Header X-Forwarded-For hanya diproses bila request.getRemoteAddr() termasuk dalam daftar trusted proxy.
 * - Membaca SELURUH header X-Forwarded-For (multi-header via getHeaders) lalu menelusuri rantai IP
 *   dari kanan ke kiri (closest proxy -> client), sehingga entri palsu di sisi kiri maupun di header awal
 *   tidak dapat digunakan untuk mem-bypass rate limit.
 * - Parsing IP dilakukan secara ketat untuk literal IPv4/IPv6 (termasuk normalisasi IPv4-mapped IPv6)
 *   menggunakan InetAddress.getByAddress tanpa pernah melakukan DNS lookup.
 */
@Component
public class ClientIpResolver {

    private static final Pattern IPV4_LITERAL =
            Pattern.compile("^(25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)(\\.(25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)){3}$");
    private static final Pattern IPV6_CHARS = Pattern.compile("^[0-9a-fA-F:.]+$");
    private static final Pattern IPV6_HEX_GROUP = Pattern.compile("^[0-9a-fA-F]{1,4}$");
    private static final Pattern CIDR_PREFIX_DIGITS = Pattern.compile("^\\d{1,3}$");

    @Value("${app.security.rate-limit.trusted-proxies:}")
    private String trustedProxiesConfig = "";

    private volatile List<CidrRange> trustedProxyRanges = Collections.emptyList();

    @PostConstruct
    public void validateAndInitialize() {
        configureTrustedProxies(trustedProxiesConfig);
    }

    public void configureTrustedProxies(String config) {
        this.trustedProxiesConfig = config != null ? config : "";
        if (this.trustedProxiesConfig.isBlank()) {
            this.trustedProxyRanges = Collections.emptyList();
            return;
        }

        List<CidrRange> parsed = new ArrayList<>();
        String[] entries = this.trustedProxiesConfig.split(",");
        for (String rawEntry : entries) {
            String entry = rawEntry.trim();
            if (entry.isEmpty()) {
                continue;
            }
            parsed.add(CidrRange.parse(entry));
        }
        this.trustedProxyRanges = Collections.unmodifiableList(parsed);
    }

    public String resolveClientIp(HttpServletRequest request) {
        if (request == null) {
            return "127.0.0.1";
        }

        String rawRemote = request.getRemoteAddr();
        InetAddress remoteAddr = parseIpLiteral(rawRemote);
        if (remoteAddr == null) {
            return "127.0.0.1";
        }

        // Jika tidak ada trusted proxy terkonfigurasi atau remoteAddr bukan proxy tepercaya,
        // ABAIKAN X-Forwarded-For sepenuhnya.
        if (trustedProxyRanges.isEmpty() || !isTrustedProxy(remoteAddr)) {
            return normalizeLoopback(remoteAddr.getHostAddress());
        }

        Enumeration<String> xffHeaders = request.getHeaders("X-Forwarded-For");
        if (xffHeaders == null || !xffHeaders.hasMoreElements()) {
            return normalizeLoopback(remoteAddr.getHostAddress());
        }

        List<String> hops = new ArrayList<>();
        while (xffHeaders.hasMoreElements()) {
            String headerValue = xffHeaders.nextElement();
            if (headerValue == null || headerValue.isBlank()) {
                continue;
            }
            String[] entries = headerValue.split(",", -1);
            for (String entry : entries) {
                hops.add(entry.trim());
            }
        }

        if (hops.isEmpty()) {
            return normalizeLoopback(remoteAddr.getHostAddress());
        }

        InetAddress lastValidTrustedHop = remoteAddr;

        // Telusuri seluruh rantai X-Forwarded-For (termasuk multi-header) dari kanan ke kiri
        for (int i = hops.size() - 1; i >= 0; i--) {
            String candidateRaw = hops.get(i);
            InetAddress candidate = parseIpLiteral(candidateRaw);
            if (candidate == null) {
                // Hop rusak / tidak valid (indikasi manipulasi) -> hentikan traversal secara aman
                return normalizeLoopback(lastValidTrustedHop.getHostAddress());
            }
            if (!isTrustedProxy(candidate)) {
                // Hop pertama dari kanan yang bukan trusted proxy adalah IP klien sebenarnya
                return normalizeLoopback(candidate.getHostAddress());
            }
            lastValidTrustedHop = candidate;
        }

        // Seluruh rantai adalah trusted proxy -> gunakan hop paling ujung yang valid
        return normalizeLoopback(lastValidTrustedHop.getHostAddress());
    }

    boolean isTrustedProxy(InetAddress address) {
        if (address == null || trustedProxyRanges.isEmpty()) {
            return false;
        }
        for (CidrRange range : trustedProxyRanges) {
            if (range.matches(address)) {
                return true;
            }
        }
        return false;
    }

    static InetAddress parseIpLiteral(String rawIp) {
        byte[] rawBytes = parseRawIpBytes(rawIp);
        if (rawBytes == null) {
            return null;
        }
        // Normalisasi IPv4-mapped IPv6 (::ffff:a.b.c.d) ke IPv4 4-byte agar pencocokan IP/CIDR konsisten
        byte[] normalizedBytes = (rawBytes.length == 16 && isIpv4MappedIpv6(rawBytes))
                ? Arrays.copyOfRange(rawBytes, 12, 16)
                : rawBytes;
        try {
            return InetAddress.getByAddress(normalizedBytes);
        } catch (UnknownHostException ex) {
            return null;
        }
    }

    private static byte[] parseRawIpBytes(String rawIp) {
        if (rawIp == null) {
            return null;
        }
        String candidate = rawIp.trim();
        if (candidate.isEmpty()) {
            return null;
        }

        // Hilangkan bracket hanya untuk literal IPv6, mis. [::1]
        if (candidate.startsWith("[") || candidate.endsWith("]")) {
            if (!(candidate.startsWith("[") && candidate.endsWith("]") && candidate.length() > 2)) {
                return null;
            }
            candidate = candidate.substring(1, candidate.length() - 1);
            if (!candidate.contains(":")) {
                return null;
            }
        }

        // Hilangkan zone index hanya untuk literal IPv6, mis. fe80::1%eth0
        int percentIdx = candidate.indexOf('%');
        if (percentIdx >= 0) {
            if (!candidate.contains(":") || percentIdx == 0 || percentIdx == candidate.length() - 1) {
                return null;
            }
            candidate = candidate.substring(0, percentIdx);
        }

        if (candidate.contains(":")) {
            return parseIpv6Bytes(candidate);
        }
        return parseIpv4Bytes(candidate);
    }

    private static byte[] parseIpv4Bytes(String candidate) {
        if (!IPV4_LITERAL.matcher(candidate).matches()) {
            return null;
        }
        String[] octets = candidate.split("\\.", -1);
        byte[] bytes = new byte[4];
        for (int i = 0; i < 4; i++) {
            bytes[i] = (byte) Integer.parseInt(octets[i]);
        }
        return bytes;
    }

    private static byte[] parseIpv6Bytes(String candidate) {
        if (candidate.isEmpty() || !IPV6_CHARS.matcher(candidate).matches()) {
            return null;
        }
        if (candidate.contains(":::")) {
            return null;
        }

        String normalized = candidate;
        // Tangani IPv4 tertanam di akhir alamat IPv6 (mis. ::ffff:10.0.0.1 atau 2001:db8::192.0.2.1)
        if (normalized.contains(".")) {
            int lastColon = normalized.lastIndexOf(':');
            if (lastColon < 0) {
                return null;
            }
            String prefixPart = normalized.substring(0, lastColon + 1);
            if (prefixPart.contains(".")) {
                return null;
            }
            byte[] embeddedV4 = parseIpv4Bytes(normalized.substring(lastColon + 1));
            if (embeddedV4 == null) {
                return null;
            }
            int g1 = ((embeddedV4[0] & 0xFF) << 8) | (embeddedV4[1] & 0xFF);
            int g2 = ((embeddedV4[2] & 0xFF) << 8) | (embeddedV4[3] & 0xFF);
            normalized = prefixPart + Integer.toHexString(g1) + ":" + Integer.toHexString(g2);
        }

        // Tolak titik dua tunggal di awal atau akhir (hanya "::" yang sah)
        if ((normalized.startsWith(":") && !normalized.startsWith("::"))
                || (normalized.endsWith(":") && !normalized.endsWith("::"))) {
            return null;
        }

        int[] hextets = new int[8];
        int doubleColonIdx = normalized.indexOf("::");
        if (doubleColonIdx >= 0) {
            // Hanya boleh terdapat paling banyak satu "::"
            if (normalized.indexOf("::", doubleColonIdx + 2) >= 0) {
                return null;
            }
            String leftPart = normalized.substring(0, doubleColonIdx);
            String rightPart = normalized.substring(doubleColonIdx + 2);

            String[] leftGroups = leftPart.isEmpty() ? new String[0] : leftPart.split(":", -1);
            String[] rightGroups = rightPart.isEmpty() ? new String[0] : rightPart.split(":", -1);

            // "::" wajib mengompres minimal 1 grup nol sehingga total grup harus < 8
            if (leftGroups.length + rightGroups.length >= 8) {
                return null;
            }

            for (int i = 0; i < leftGroups.length; i++) {
                if (!IPV6_HEX_GROUP.matcher(leftGroups[i]).matches()) {
                    return null;
                }
                hextets[i] = Integer.parseInt(leftGroups[i], 16);
            }

            int rightStart = 8 - rightGroups.length;
            for (int i = 0; i < rightGroups.length; i++) {
                if (!IPV6_HEX_GROUP.matcher(rightGroups[i]).matches()) {
                    return null;
                }
                hextets[rightStart + i] = Integer.parseInt(rightGroups[i], 16);
            }
        } else {
            String[] groups = normalized.split(":", -1);
            if (groups.length != 8) {
                return null;
            }
            for (int i = 0; i < 8; i++) {
                if (!IPV6_HEX_GROUP.matcher(groups[i]).matches()) {
                    return null;
                }
                hextets[i] = Integer.parseInt(groups[i], 16);
            }
        }

        byte[] bytes = new byte[16];
        for (int i = 0; i < 8; i++) {
            bytes[i * 2] = (byte) ((hextets[i] >>> 8) & 0xFF);
            bytes[i * 2 + 1] = (byte) (hextets[i] & 0xFF);
        }
        return bytes;
    }

    private static boolean isIpv4MappedIpv6(byte[] bytes) {
        if (bytes == null || bytes.length != 16) {
            return false;
        }
        for (int i = 0; i < 10; i++) {
            if (bytes[i] != 0) {
                return false;
            }
        }
        return bytes[10] == (byte) 0xFF && bytes[11] == (byte) 0xFF;
    }

    private String normalizeLoopback(String hostAddress) {
        if (hostAddress == null || hostAddress.isBlank()
                || "0:0:0:0:0:0:0:1".equals(hostAddress)
                || "::1".equals(hostAddress)) {
            return "127.0.0.1";
        }
        return hostAddress;
    }

    private static final class CidrRange {
        private final byte[] networkBytes;
        private final int prefixLength;

        private CidrRange(byte[] networkBytes, int prefixLength) {
            this.networkBytes = networkBytes;
            this.prefixLength = prefixLength;
        }

        static CidrRange parse(String entry) {
            String[] parts = entry.split("/", -1);
            if (parts.length > 2) {
                throw new IllegalStateException("Format trusted proxy CIDR tidak valid: '" + entry + "'");
            }
            byte[] rawBytes = parseRawIpBytes(parts[0]);
            if (rawBytes == null) {
                throw new IllegalStateException("Alamat IP trusted proxy tidak valid: '" + entry + "'");
            }
            int maxBits = rawBytes.length * 8;
            int prefix = maxBits;
            if (parts.length == 2) {
                String prefixStr = parts[1].trim();
                if (!CIDR_PREFIX_DIGITS.matcher(prefixStr).matches()) {
                    throw new IllegalStateException("Prefix CIDR trusted proxy tidak valid: '" + entry + "'");
                }
                prefix = Integer.parseInt(prefixStr);
                if (prefix < 0 || prefix > maxBits) {
                    throw new IllegalStateException(
                            "Prefix CIDR trusted proxy di luar rentang (0-" + maxBits + "): '" + entry + "'"
                    );
                }
            }

            // Normalisasi CIDR IPv4-mapped IPv6 (mis. ::ffff:10.0.0.0/104 -> IPv4 10.0.0.0/8)
            // agar cocok dengan alamat IPv4 maupun ::ffff:a.b.c.d yang telah dinormalisasi
            if (rawBytes.length == 16 && isIpv4MappedIpv6(rawBytes) && prefix >= 96) {
                return new CidrRange(Arrays.copyOfRange(rawBytes, 12, 16), prefix - 96);
            }
            return new CidrRange(rawBytes, prefix);
        }

        boolean matches(InetAddress candidate) {
            byte[] candidateBytes = candidate.getAddress();
            if (candidateBytes.length != networkBytes.length) {
                return false;
            }
            int fullBytes = prefixLength / 8;
            int remainingBits = prefixLength % 8;

            for (int i = 0; i < fullBytes; i++) {
                if (networkBytes[i] != candidateBytes[i]) {
                    return false;
                }
            }
            if (remainingBits > 0) {
                int mask = (0xFF << (8 - remainingBits)) & 0xFF;
                return (networkBytes[fullBytes] & mask) == (candidateBytes[fullBytes] & mask);
            }
            return true;
        }
    }
}
