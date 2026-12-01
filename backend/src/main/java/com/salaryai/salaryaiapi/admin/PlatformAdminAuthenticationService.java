package com.salaryai.salaryaiapi.admin;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;

import java.util.Locale;

@Service
public class PlatformAdminAuthenticationService {

    private final AuthenticationManager authenticationManager;

public PlatformAdminAuthenticationService(
        @Qualifier("platformAdminAuthenticationManager")
        AuthenticationManager authenticationManager) {

    this.authenticationManager = authenticationManager;
}

    public Authentication authenticate(
            String email,
            String password) {

        String normalizedEmail = email.trim().toLowerCase(Locale.ROOT);

        return authenticationManager.authenticate(
                UsernamePasswordAuthenticationToken.unauthenticated(
                        normalizedEmail,
                        password
                )
        );
    }
}