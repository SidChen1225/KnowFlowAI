package com.knowflow.auth.service;

import com.knowflow.auth.dto.LoginRequest;
import com.knowflow.auth.dto.RefreshRequest;
import com.knowflow.auth.dto.RegisterRequest;
import com.knowflow.auth.vo.AuthResultVO;
import com.knowflow.auth.vo.MeVO;
import com.knowflow.auth.vo.TokenPairVO;
import com.knowflow.auth.vo.UserInfoVO;
import com.knowflow.auth.vo.WorkspaceVO;
import com.knowflow.common.exception.BusinessException;
import com.knowflow.common.exception.ErrorCode;
import com.knowflow.common.security.CustomUserDetails;
import com.knowflow.common.security.JwtTokenProvider;
import com.knowflow.tenant.context.TenantContext;
import com.knowflow.tenant.context.TenantContextHolder;
import com.knowflow.tenant.entity.SysTenant;
import com.knowflow.tenant.entity.SysTenantMember;
import com.knowflow.tenant.enums.MemberStatus;
import com.knowflow.tenant.enums.TenantPlan;
import com.knowflow.tenant.enums.TenantRole;
import com.knowflow.tenant.enums.TenantStatus;
import com.knowflow.tenant.mapper.SysTenantMapper;
import com.knowflow.tenant.mapper.SysTenantMemberMapper;
import com.knowflow.tenant.mapper.WorkspaceMembershipRow;
import com.knowflow.user.entity.SysUser;
import com.knowflow.user.enums.UserStatus;
import com.knowflow.user.mapper.SysUserMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class AuthService {

    private static final String TOKEN_TYPE = "Bearer";
    private static final String INVALID_CREDENTIALS = "账号或密码错误";

    private final SysUserMapper userMapper;
    private final SysTenantMapper tenantMapper;
    private final SysTenantMemberMapper memberMapper;
    private final PasswordEncoder passwordEncoder;
    private final AuthenticationManager authenticationManager;
    private final RefreshTokenService refreshTokenService;
    private final JwtTokenProvider jwtTokenProvider;
    private final Clock clock;

    @Transactional(rollbackFor = Exception.class)
    public AuthResultVO register(RegisterRequest request) {
        String username = normalize(request.username());
        String email = normalize(request.email());

        if (userMapper.existsByUsername(username)) {
            throw new BusinessException(ErrorCode.CONFLICT, "用户名已存在");
        }
        if (userMapper.existsByEmail(email)) {
            throw new BusinessException(ErrorCode.CONFLICT, "邮箱已存在");
        }

        try {
            SysUser user = new SysUser();
            user.setUsername(username);
            user.setEmail(email);
            user.setPasswordHash(passwordEncoder.encode(request.password()));
            user.setDisplayName(
                    request.displayName() == null || request.displayName().isBlank()
                            ? username
                            : request.displayName().trim()
            );
            user.setStatus(UserStatus.ACTIVE);
            userMapper.insert(user);

            SysTenant tenant = new SysTenant();
            tenant.setName(
                    request.companyName() == null || request.companyName().isBlank()
                            ? username + " 的工作空间"
                            : request.companyName().trim()
            );
            tenant.setSlug(generateSlug());
            tenant.setPlan(TenantPlan.TEAM);
            tenant.setStatus(TenantStatus.ACTIVE);
            tenant.setOwnerUserId(user.getId());
            tenantMapper.insert(tenant);

            SysTenantMember member = new SysTenantMember();
            member.setTenantId(tenant.getId());
            member.setUserId(user.getId());
            member.setRole(TenantRole.OWNER);
            member.setStatus(MemberStatus.ACTIVE);
            member.setJoinedAt(OffsetDateTime.now(clock));
            memberMapper.insert(member);

            RefreshTokenService.IssuedSession session =
                    refreshTokenService.issueSession(user.getId());
            return buildAuthResult(user, session, workspaces(user.getId()));
        } catch (DuplicateKeyException ex) {
            throw new BusinessException(
                    ErrorCode.CONFLICT,
                    "用户名或邮箱已被注册，请更换后重试",
                    ex
            );
        }
    }

    @Transactional(rollbackFor = Exception.class)
    public AuthResultVO login(LoginRequest request) {
        try {
            Authentication authentication = authenticationManager.authenticate(
                    new UsernamePasswordAuthenticationToken(
                            request.account().trim(),
                            request.password()
                    )
            );

            if (!(authentication.getPrincipal() instanceof CustomUserDetails principal)
                    || principal.getUserId() == null) {
                throw new BusinessException(ErrorCode.UNAUTHORIZED, INVALID_CREDENTIALS);
            }

            SysUser user = userMapper.selectById(principal.getUserId());
            if (user == null || user.getStatus() != UserStatus.ACTIVE) {
                throw new BusinessException(ErrorCode.UNAUTHORIZED, INVALID_CREDENTIALS);
            }

            userMapper.updateLastLoginAt(user.getId(), OffsetDateTime.now(clock));
            RefreshTokenService.IssuedSession session =
                    refreshTokenService.issueSession(user.getId());
            return buildAuthResult(user, session, workspaces(user.getId()));
        } catch (AuthenticationException ex) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED, INVALID_CREDENTIALS);
        }
    }

    /**
     * Rotates a refresh token. The RefreshTokenException is excluded from rollback
     * because replay detection intentionally commits the family revocation while
     * the endpoint still returns 401.
     */
    @Transactional(noRollbackFor = RefreshTokenService.RefreshTokenException.class)
    public TokenPairVO refresh(RefreshRequest request) {
        RefreshTokenService.RotatedSession session =
                refreshTokenService.rotate(request.refreshToken());
        String accessToken = jwtTokenProvider.createAccessToken(
                session.userId(),
                session.familyId()
        );
        return new TokenPairVO(
                accessToken,
                session.rawToken(),
                TOKEN_TYPE,
                jwtTokenProvider.accessTokenTtlSeconds()
        );
    }

    @Transactional(rollbackFor = Exception.class)
    public void logout(Long userId, UUID familyId) {
        refreshTokenService.revokeForUser(userId, familyId, "LOGOUT");
    }

    @Transactional(readOnly = true)
    public MeVO me(Long userId) {
        SysUser user = userMapper.selectById(userId);
        if (user == null || user.getStatus() != UserStatus.ACTIVE) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED, "用户状态无效");
        }

        TenantContext context = TenantContextHolder.get();
        WorkspaceVO currentWorkspace = null;
        TenantRole currentRole = null;
        List<String> permissions = List.of();
        if (context != null) {
            SysTenant tenant = tenantMapper.selectById(context.tenantId());
            if (tenant != null && tenant.getStatus() == TenantStatus.ACTIVE) {
                currentWorkspace = new WorkspaceVO(
                        tenant.getId(),
                        tenant.getName(),
                        tenant.getSlug(),
                        tenant.getPlan(),
                        context.role(),
                        List.copyOf(context.permissions())
                );
                currentRole = context.role();
                permissions = List.copyOf(context.permissions());
            }
        }

        return new MeVO(
                toUserInfo(user),
                workspaces(userId),
                currentWorkspace,
                currentRole,
                permissions
        );
    }

    private AuthResultVO buildAuthResult(
            SysUser user,
            RefreshTokenService.IssuedSession session,
            List<WorkspaceVO> workspaces
    ) {
        String accessToken = jwtTokenProvider.createAccessToken(
                user.getId(),
                session.familyId()
        );
        return new AuthResultVO(
                accessToken,
                session.rawToken(),
                TOKEN_TYPE,
                jwtTokenProvider.accessTokenTtlSeconds(),
                toUserInfo(user),
                workspaces
        );
    }

    private UserInfoVO toUserInfo(SysUser user) {
        return new UserInfoVO(
                user.getId(),
                user.getUsername(),
                user.getEmail(),
                user.getDisplayName(),
                user.getStatus()
        );
    }

    private List<WorkspaceVO> workspaces(Long userId) {
        return memberMapper.selectWorkspacesByUserId(userId).stream()
                .map(this::toWorkspace)
                .toList();
    }

    private WorkspaceVO toWorkspace(WorkspaceMembershipRow row) {
        List<String> permissions = row.getRole().getPermissions().stream()
                .map(permission -> permission.getCode())
                .toList();
        return new WorkspaceVO(
                row.getTenantId(),
                row.getTenantName(),
                row.getSlug(),
                row.getPlan(),
                row.getRole(),
                permissions
        );
    }

    private String normalize(String value) {
        return value.trim().toLowerCase(Locale.ROOT);
    }

    private String generateSlug() {
        return "ws-" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
    }
}
