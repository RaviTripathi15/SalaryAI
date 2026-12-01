package com.salaryai.salaryaiapi.admin;

import com.salaryai.salaryaiapi.admin.dto.AdminLoginRequest;
import com.salaryai.salaryaiapi.admin.dto.AdminLoginResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.logout.SecurityContextLogoutHandler;
import org.springframework.security.web.authentication.session.SessionAuthenticationStrategy;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CsrfTokenRepository;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/v1/platform-admin")
public class PlatformAdminAuthController {

    private static final Logger log =
            LoggerFactory.getLogger(PlatformAdminAuthController.class);

    private static final String GENERIC_FAILURE_MESSAGE =
            "Invalid email or password.";

    private static final String THROTTLE_MESSAGE =
            "Too many sign-in attempts. Try again later.";

    private static final String LIMITER_UNAVAILABLE_MESSAGE =
            "Sign-in is temporarily unavailable. Please try again later.";

    private static final String PLATFORM_ADMIN_ROLE = "ROLE_PLATFORM_ADMIN";

    private final PlatformAdminAuthenticationService authenticationService;
    private final PlatformAdminRepository platformAdminRepository;
    private final PlatformAdminLoginAttemptGuard loginAttemptGuard;
    private final TrustedClientAddressResolver clientAddressResolver;
    private final SessionAuthenticationStrategy sessionAuthenticationStrategy;
    private final SecurityContextRepository securityContextRepository;
    private final CsrfTokenRepository csrfTokenRepository;

    public PlatformAdminAuthController(
            PlatformAdminAuthenticationService authenticationService,
            PlatformAdminRepository platformAdminRepository,
            PlatformAdminLoginAttemptGuard loginAttemptGuard,
            TrustedClientAddressResolver clientAddressResolver,
            @Qualifier("platformAdminSessionAuthenticationStrategy")
            SessionAuthenticationStrategy sessionAuthenticationStrategy,
            SecurityContextRepository securityContextRepository,
            CsrfTokenRepository csrfTokenRepository) {

        this.authenticationService = authenticationService;
        this.platformAdminRepository = platformAdminRepository;
        this.loginAttemptGuard = loginAttemptGuard;
        this.clientAddressResolver = clientAddressResolver;
        this.sessionAuthenticationStrategy = sessionAuthenticationStrategy;
        this.securityContextRepository = securityContextRepository;
        this.csrfTokenRepository = csrfTokenRepository;
    }

    @PostMapping("/login")
    public ResponseEntity<?> login(
            @Valid @RequestBody AdminLoginRequest request,
            HttpServletRequest httpRequest,
            HttpServletResponse httpResponse) {

        String sourceAddress = clientAddressResolver.resolve(httpRequest);

        boolean attemptPermitted;
        try {
            attemptPermitted = loginAttemptGuard.acquireSlot(sourceAddress);
        } catch (RuntimeException exception) {
            // Fail closed for every limiter failure, including transaction
            // commit failures that occur after the guarded method returns.
            log.warn("security_event=PLATFORM_ADMIN_LOGIN_LIMITER_UNAVAILABLE "
                    + "outcome=UNAVAILABLE");
            return ResponseEntity
                    .status(HttpStatus.SERVICE_UNAVAILABLE)
                    .cacheControl(CacheControl.noStore())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("error", LIMITER_UNAVAILABLE_MESSAGE));
        }

        if (!attemptPermitted) {
            log.warn("security_event=PLATFORM_ADMIN_LOGIN_THROTTLED "
                    + "outcome=THROTTLED");
            return ResponseEntity
                    .status(HttpStatus.TOO_MANY_REQUESTS)
                    .cacheControl(CacheControl.noStore())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("error", THROTTLE_MESSAGE));
        }

        Authentication authentication;
        try {
            authentication = authenticationService.authenticate(
                    request.email(), request.password());
        } catch (AuthenticationException e) {
            log.warn("security_event=PLATFORM_ADMIN_LOGIN_FAILED outcome=FAILED");
            SecurityContextHolder.clearContext();
            throw e;
        }

        if (!hasPlatformAdminRole(authentication)) {
            log.warn("security_event=PLATFORM_ADMIN_LOGIN_REJECTED outcome=FAILED");
            SecurityContextHolder.clearContext();
            throw new BadCredentialsException(GENERIC_FAILURE_MESSAGE);
        }

        // Match the organization login lifecycle: rotate the session ID first,
        // then expire the pre-login CSRF token, then persist the new context.
        sessionAuthenticationStrategy.onAuthentication(
                authentication, httpRequest, httpResponse);

        csrfTokenRepository.saveToken(null, httpRequest, httpResponse);

        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(authentication);
        SecurityContextHolder.setContext(context);

        securityContextRepository.saveContext(
                context, httpRequest, httpResponse);

        PlatformAdmin admin = platformAdminRepository
                .findByEmail(authentication.getName())
                .orElseThrow();

        log.info(
                "security_event=PLATFORM_ADMIN_LOGIN_SUCCESS "
                        + "outcome=SUCCESS adminId={}",
                admin.getId());

        AdminLoginResponse response = new AdminLoginResponse(
                admin.getId(),
                admin.getEmail(),
                "PLATFORM_ADMIN"
        );

        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(response);
    }

    @GetMapping("/me")
    public ResponseEntity<AdminLoginResponse> getCurrentAdmin(
            Authentication authentication) {

        PlatformAdmin admin = platformAdminRepository
                .findByEmail(authentication.getName())
                .orElseThrow();

        return ResponseEntity.ok(
                new AdminLoginResponse(
                        admin.getId(),
                        admin.getEmail(),
                        "PLATFORM_ADMIN"
                )
        );
    }

    @PostMapping("/logout")
    public ResponseEntity<String> logout(
            Authentication authentication,
            HttpServletRequest request,
            HttpServletResponse response) {

        csrfTokenRepository.saveToken(null, request, response);

        SecurityContextLogoutHandler logoutHandler =
                new SecurityContextLogoutHandler();
        logoutHandler.setInvalidateHttpSession(true);
        logoutHandler.setClearAuthentication(true);
        logoutHandler.logout(request, response, authentication);

        SecurityContextHolder.clearContext();

        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body("Logged out successfully.");
    }

    @ExceptionHandler(AuthenticationException.class)
    public ResponseEntity<Map<String, String>> handleAuthenticationFailure(
            AuthenticationException exception) {

        return ResponseEntity
                .status(HttpStatus.UNAUTHORIZED)
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("error", GENERIC_FAILURE_MESSAGE));
    }

    private static boolean hasPlatformAdminRole(Authentication authentication) {
        return authentication != null
                && authentication.getAuthorities().stream()
                        .map(GrantedAuthority::getAuthority)
                        .anyMatch(PLATFORM_ADMIN_ROLE::equals);
    }
}
