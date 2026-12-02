package com.scan2play.controller;

import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ModelAttribute;

/**
 * Who is logged in, for every DJ page: the account menu's first line ("Zalogowano jako …") and the card "Twoje konto" of the
 * settings. Read from the login itself — a Google login's user and a password account's ({@link PasswordLoginController#authentication})
 * say the same attributes —, so it costs no query. None for a visitor.
 */
@ControllerAdvice
public class AccountAdvice {

    /** The model's name of {@link Account}. */
    public static final String ACCOUNT = "account";

    /**
     * The logged-in account as its pages show it.
     *
     * @param email    the address the person logs in with (Google's, or the password account's); null if Google gave none
     * @param name     the name it carries, or null
     * @param password whether it logs in with our password (it can be changed here), not with Google
     */
    public record Account(String email, String name, boolean password) {
    }

    @ModelAttribute(ACCOUNT)
    public Account account(Authentication authentication) {
        if (!(authentication instanceof OAuth2AuthenticationToken login) || !login.isAuthenticated()) {
            return null;
        }
        return new Account(text(login.getPrincipal().getAttribute("email")), text(login.getPrincipal().getAttribute("name")),
                PasswordLoginController.REGISTRATION_ID.equals(login.getAuthorizedClientRegistrationId()));
    }

    private static String text(Object value) {
        return value instanceof String s && !s.isBlank() ? s.strip() : null;
    }
}
