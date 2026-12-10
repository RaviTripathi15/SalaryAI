package com.salaryai.salaryaiapi.organization;

import com.salaryai.salaryaiapi.admin.TrustedClientAddressResolver;
import com.salaryai.salaryaiapi.organization.dto.OrganizationLoginRequest;
import com.salaryai.salaryaiapi.organization.dto.OrganizationLoginResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.AuthenticationTrustResolver;
import org.springframework.security.authentication.AuthenticationTrustResolverImpl;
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
@RequestMapping("/api/v1/organizations")
public class OrganizationAuthController {

    private static final Logger log =
            LoggerFactory.getLogger(OrganizationAuthController.class);

    private static final String GENERIC_FAILURE_MESSAGE =
            "Invalid organization name, email or password.";

    private static final String THROTTLE_MESSAGE =
            "Too many sign-in attempts. Try again later.";

    private static final String LIMITER_UNAVAILABLE_MESSAGE =
            "Sign-in is temporarily unavailable. Please try again later.";

    private static final String SESSION_FAILURE_MESSAGE =
            "Your organization session is not active. Please sign in again.";

    private static final String WRONG_PRINCIPAL_MESSAGE =
            "This account is not authorized for the organization workspace.";

    private static final AuthenticationTrustResolver TRUST_RESOLVER =
            new AuthenticationTrustResolverImpl();

    private final OrganizationAuthenticationService authenticationService;
    private final OrganizationLoginAttemptGuard loginAttemptGuard;
    private final TrustedClientAddressResolver clientAddressResolver;
    private final SessionAuthenticationStrategy sessionAuthenticationStrategy;
    private final SecurityContextRepository securityContextRepository;
    private final CsrfTokenRepository csrfTokenRepository;

    public OrganizationAuthController(
            OrganizationAuthenticationService authenticationService,
            OrganizationLoginAttemptGuard loginAttemptGuard,
            TrustedClientAddressResolver clientAddressResolver,
            @Qualifier("organizationSessionAuthenticationStrategy")
            SessionAuthenticationStrategy sessionAuthenticationStrategy,
            SecurityContextRepository securityContextRepository,
            CsrfTokenRepository csrfTokenRepository) {

        this.authenticationService = authenticationService;
        this.loginAttemptGuard = loginAttemptGuard;
        this.clientAddressResolver = clientAddressResolver;
        this.sessionAuthenticationStrategy = sessionAuthenticationStrategy;
        this.securityContextRepository = securityContextRepository;
        this.csrfTokenRepository = csrfTokenRepository;
    }

    @PostMapping("/login")
    public ResponseEntity<?> login(
            @Valid @RequestBody OrganizationLoginRequest request,
            HttpServletRequest httpRequest,
            HttpServletResponse httpResponse) {

        String sourceAddress = clientAddressResolver.resolve(httpRequest);

        boolean attemptPermitted;
        try {
            attemptPermitted = loginAttemptGuard.acquireSlot(sourceAddress);
        } catch (RuntimeException exception) {
            // Fail closed for every limiter failure, including transaction
            // commit failures that occur after the guarded method returns.
            log.warn("security_event=ORGANIZATION_LOGIN_LIMITER_UNAVAILABLE "
                    + "outcome=UNAVAILABLE");
            return ResponseEntity
                    .status(HttpStatus.SERVICE_UNAVAILABLE)
                    .cacheControl(CacheControl.noStore())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("error", LIMITER_UNAVAILABLE_MESSAGE));
        }

        if (!attemptPermitted) {
            log.warn("security_event=ORGANIZATION_LOGIN_THROTTLED "
                    + "outcome=THROTTLED");
            return ResponseEntity
                    .status(HttpStatus.TOO_MANY_REQUESTS)
                    .cacheControl(CacheControl.noStore())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("error", THROTTLE_MESSAGE));
        }

        Authentication authentication = authenticationService.authenticate(
                request.organizationName(),
                request.email(),
                request.password()
        );

        if (!(authentication.getPrincipal()
                instanceof OrganizationPrincipal principal)) {

            throw new BadCredentialsException(GENERIC_FAILURE_MESSAGE);
        }

        sessionAuthenticationStrategy.onAuthentication(
                authentication,
                httpRequest,
                httpResponse
        );

        csrfTokenRepository.saveToken(null, httpRequest, httpResponse);

        SecurityContext context =
                SecurityContextHolder.createEmptyContext();

        context.setAuthentication(authentication);
        SecurityContextHolder.setContext(context);

        securityContextRepository.saveContext(
                context,
                httpRequest,
                httpResponse
        );

        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(OrganizationLoginResponse.from(principal));
    }

    @GetMapping("/me")
    public ResponseEntity<?> getCurrentOrganization(
            Authentication authentication) {

        if (authentication == null
                || !authentication.isAuthenticated()
                || TRUST_RESOLVER.isAnonymous(authentication)) {

            return ResponseEntity
                    .status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("error", SESSION_FAILURE_MESSAGE));
        }

        if (!(authentication.getPrincipal()
                instanceof OrganizationPrincipal principal)) {

            return ResponseEntity
                    .status(HttpStatus.FORBIDDEN)
                    .body(Map.of("error", WRONG_PRINCIPAL_MESSAGE));
        }

        boolean hasOrganizationRole = authentication.getAuthorities()
                .stream()
                .map(GrantedAuthority::getAuthority)
                .anyMatch(OrganizationPrincipal.ROLE_ORGANIZATION_ADMIN::equals);

        if (!hasOrganizationRole) {
            return ResponseEntity
                    .status(HttpStatus.FORBIDDEN)
                    .body(Map.of("error", WRONG_PRINCIPAL_MESSAGE));
        }

        return ResponseEntity.ok(
                OrganizationLoginResponse.from(principal)
        );
    }

    @PostMapping("/logout")
    public ResponseEntity<Map<String, String>> logout(
            Authentication authentication,
            HttpServletRequest httpRequest,
            HttpServletResponse httpResponse) {

        if (authentication == null
                || !authentication.isAuthenticated()
                || TRUST_RESOLVER.isAnonymous(authentication)) {

            return ResponseEntity
                    .status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("error", SESSION_FAILURE_MESSAGE));
        }

        if (!(authentication.getPrincipal()
                instanceof OrganizationPrincipal)) {

            return ResponseEntity
                    .status(HttpStatus.FORBIDDEN)
                    .body(Map.of("error", WRONG_PRINCIPAL_MESSAGE));
        }

        boolean hasOrganizationRole = authentication.getAuthorities()
                .stream()
                .map(GrantedAuthority::getAuthority)
                .anyMatch(OrganizationPrincipal.ROLE_ORGANIZATION_ADMIN::equals);

        if (!hasOrganizationRole) {
            return ResponseEntity
                    .status(HttpStatus.FORBIDDEN)
                    .body(Map.of("error", WRONG_PRINCIPAL_MESSAGE));
        }

        csrfTokenRepository.saveToken(null, httpRequest, httpResponse);

        SecurityContextLogoutHandler logoutHandler =
                new SecurityContextLogoutHandler();

        logoutHandler.setInvalidateHttpSession(true);
        logoutHandler.setClearAuthentication(true);
        logoutHandler.logout(httpRequest, httpResponse, authentication);

        SecurityContextHolder.clearContext();

        return ResponseEntity.ok(
                Map.of("message", "Logged out successfully.")
        );
    }

    @ExceptionHandler(AuthenticationException.class)
    public ResponseEntity<Map<String, String>> handleAuthenticationFailure(
            AuthenticationException exception) {

        log.warn("security_event=ORGANIZATION_LOGIN_FAILED outcome=FAILED");

        return ResponseEntity
                .status(HttpStatus.UNAUTHORIZED)
                .cacheControl(CacheControl.noStore())
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("error", GENERIC_FAILURE_MESSAGE));
    }
}
