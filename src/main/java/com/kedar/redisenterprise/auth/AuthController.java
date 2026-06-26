package com.kedar.redisenterprise.auth;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class AuthController {

    static final String USERNAME_ATTRIBUTE = "username";

    @PostMapping("/login")
    public ResponseEntity<SessionUserResponse> login(
            @Valid @RequestBody LoginRequest request,
            HttpServletRequest servletRequest) {
        HttpSession session = servletRequest.getSession(true);
        session.setAttribute(USERNAME_ATTRIBUTE, request.username());
        return ResponseEntity.ok(toResponse(session, request.username()));
    }

    @GetMapping("/me")
    public ResponseEntity<SessionUserResponse> me(HttpServletRequest servletRequest) {
        HttpSession session = servletRequest.getSession(false);
        if (session == null) {
            throw new UnauthenticatedSessionException();
        }

        Object username = session.getAttribute(USERNAME_ATTRIBUTE);
        if (!(username instanceof String sessionUsername) || sessionUsername.isBlank()) {
            throw new UnauthenticatedSessionException();
        }

        return ResponseEntity.ok(toResponse(session, sessionUsername));
    }

    @PostMapping("/logout")
    public ResponseEntity<Void> logout(HttpServletRequest servletRequest) {
        HttpSession session = servletRequest.getSession(false);
        if (session != null) {
            session.invalidate();
        }
        return ResponseEntity.status(HttpStatus.NO_CONTENT).build();
    }

    private static SessionUserResponse toResponse(HttpSession session, String username) {
        return new SessionUserResponse(username, session.getId(), true);
    }
}
