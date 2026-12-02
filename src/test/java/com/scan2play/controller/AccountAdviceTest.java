package com.scan2play.controller;

import com.scan2play.controller.AccountAdvice.Account;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.core.user.DefaultOAuth2User;

import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Who is logged in, as the account menu and the card "Twoje konto" show it: read from the login alone — a password account's and a
 * Google login's alike —, nothing for a visitor.
 */
class AccountAdviceTest {

    private final AccountAdvice advice = new AccountAdvice();

    private static OAuth2AuthenticationToken login(String registration, Map<String, Object> extra) {
        var authorities = AuthorityUtils.createAuthorityList("OAUTH2_USER");
        Map<String, Object> attributes = new HashMap<>(extra);
        attributes.put("sub", "local:7");
        return new OAuth2AuthenticationToken(new DefaultOAuth2User(authorities, attributes, "sub"), authorities, registration);
    }

    @Test
    void aPasswordAccount_andAGoogleOne() {
        assertThat(advice.account(login(PasswordLoginController.REGISTRATION_ID, Map.of("email", "ola@example.com", "name", "DJ Ola"))))
                .isEqualTo(new Account("ola@example.com", "DJ Ola", true));
        assertThat(advice.account(login("google", Map.of("email", " ola@gmail.com ", "name", "Ola"))))
                .isEqualTo(new Account("ola@gmail.com", "Ola", false));
    }

    @Test
    void googleGaveNoAddress_norName() {
        assertThat(advice.account(login("google", Map.of("email", "  ")))).isEqualTo(new Account(null, null, false));
    }

    @Test
    void aVisitor_hasNoAccount() {
        assertThat(advice.account(null)).isNull();
        assertThat(advice.account(new AnonymousAuthenticationToken("key", "anonymousUser",
                AuthorityUtils.createAuthorityList("ROLE_ANONYMOUS")))).isNull();
    }
}
