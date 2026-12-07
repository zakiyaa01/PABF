package com.unand.asrama.security;

import com.unand.asrama.entity.User;
import com.unand.asrama.repository.UserRepository;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Collections;
import java.util.Optional;

@Component
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    @Autowired
    private JwtTokenProvider tokenProvider;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private TokenRevocationService tokenRevocationService;

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        try {
            String jwt = getJwtFromRequest(request);

            if (StringUtils.hasText(jwt) && tokenProvider.validateToken(jwt)) {
                // 0. Pastikan hanya Access Token yang diterima untuk mengakses API (tolak Refresh Token / token tanpa tipe)
                if (!tokenProvider.isAccessToken(jwt)) {
                    writeUnauthorized(response, "Jenis token tidak valid untuk akses API. Gunakan Access Token yang sah.");
                    return;
                }

                // 1. Tolak JWT yang sudah dicabut melalui Logout (persisten lintas restart)
                if (tokenRevocationService.isTokenRevoked(jwt)) {
                    writeUnauthorized(response, "Sesi telah berakhir (logout). Silakan login kembali.");
                    return;
                }

                String email = tokenProvider.getEmailFromToken(jwt);
                Integer userId = tokenProvider.getUserIdFromToken(jwt);

                Optional<User> userOpt = userId != null
                        ? userRepository.findById(userId)
                        : (email != null ? userRepository.findByEmail(email) : Optional.empty());

                if (userOpt.isEmpty() || Boolean.FALSE.equals(userOpt.get().getIsActive())) {
                    writeUnauthorized(response, "Akun Anda telah dinonaktifkan atau tidak ditemukan. Sesi tidak lagi berlaku.");
                    return;
                }

                User activeUser = userOpt.get();

                // 2. Tolak JWT lama setelah perubahan/reset password (persisten via hash password di DB)
                String tokenPwdVer = tokenProvider.getPasswordVersionFromToken(jwt);
                String currentPwdVer = tokenProvider.computePasswordVersion(activeUser.getPassword());
                if (tokenPwdVer != null && !tokenPwdVer.isEmpty()) {
                    if (!tokenPwdVer.equals(currentPwdVer)) {
                        writeUnauthorized(response, "Kata sandi akun telah diubah. Silakan login kembali dengan kata sandi baru.");
                        return;
                    }
                } else {
                    Long iatMs = tokenProvider.getIssuedAtEpochMs(jwt);
                    if (tokenRevocationService.isUserTokenRevoked(activeUser.getId(), iatMs)) {
                        writeUnauthorized(response, "Sesi tidak lagi berlaku karena kata sandi telah diubah. Silakan login kembali.");
                        return;
                    }
                }

                String activeRole = activeUser.getRole().name();
                SimpleGrantedAuthority authority = new SimpleGrantedAuthority("ROLE_" + activeRole.toUpperCase());
                UsernamePasswordAuthenticationToken authentication = new UsernamePasswordAuthenticationToken(
                        activeUser.getEmail(), null, Collections.singletonList(authority)
                );
                authentication.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));
                SecurityContextHolder.getContext().setAuthentication(authentication);

                request.setAttribute("authenticatedUserId", activeUser.getId());
                request.setAttribute("authenticatedUserRole", activeRole);
                request.setAttribute("authenticatedEmail", activeUser.getEmail());
                request.setAttribute("authenticatedUserNama", activeUser.getNama());
            }
        } catch (Exception ex) {
            logger.error("Could not set user authentication in security context", ex);
        }

        filterChain.doFilter(request, response);
    }

    private void writeUnauthorized(HttpServletResponse response, String message) throws IOException {
        SecurityContextHolder.clearContext();
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        response.setContentType("application/json;charset=UTF-8");
        response.getWriter().write("{\"success\":false,\"message\":\"" + message + "\",\"data\":null}");
    }

    private String getJwtFromRequest(HttpServletRequest request) {
        String bearerToken = request.getHeader("Authorization");
        if (StringUtils.hasText(bearerToken) && bearerToken.startsWith("Bearer ")) {
            return bearerToken.substring(7);
        }
        return null;
    }
}
