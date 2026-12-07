package com.knowflow.common.security;

import com.knowflow.auth.mapper.SysRefreshTokenMapper;
import com.knowflow.user.entity.SysUser;
import com.knowflow.user.enums.UserStatus;
import com.knowflow.user.mapper.SysUserMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.security.authentication.DisabledException;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

import java.util.UUID;

/**
 * Lookup service for login (account) and for per-request JWT validation (user id +
 * session family). The session check makes logout/reuse revocation effective for
 * already-issued Access Tokens.
 */
@Service
@RequiredArgsConstructor
public class CustomUserDetailsService implements UserDetailsService {

    private final SysUserMapper userMapper;
    private final SysRefreshTokenMapper refreshTokenMapper;

    @Override
    public UserDetails loadUserByUsername(String account) throws UsernameNotFoundException {
        SysUser user = userMapper.findByAccount(account);
        if (user == null) {
            throw new UsernameNotFoundException("User not found");
        }
        return new CustomUserDetails(user, null);
    }

    public CustomUserDetails loadUserForSession(Long userId, UUID sessionId) {
        SysUser user = userMapper.selectById(userId);
        if (user == null) {
            throw new UsernameNotFoundException("User not found");
        }
        if (user.getStatus() != UserStatus.ACTIVE) {
            throw new DisabledException("User is disabled");
        }
        if (sessionId == null || !refreshTokenMapper.existsActiveFamily(userId, sessionId)) {
            throw new UsernameNotFoundException("Session is not active");
        }
        return new CustomUserDetails(user, sessionId);
    }
}
