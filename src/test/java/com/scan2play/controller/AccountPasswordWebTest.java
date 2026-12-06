package com.scan2play.controller;

import com.scan2play.config.SecurityConfig;
import com.scan2play.service.AccountDeletionService;
import com.scan2play.service.AccountSessions;
import com.scan2play.service.GuestRequestLimiter;
import com.scan2play.service.PasswordAccountService;
import com.scan2play.service.PasswordAccountService.ChangeOutcome;
import com.scan2play.service.SiteCounter;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.core.user.DefaultOAuth2User;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * "Zmień hasło" of the card "Twoje konto" ({@link AccountController}) through the real security: only with the page's CSRF token, only
 * for a password account, the form's checks before any bcrypt; a new password ends the account's other sessions and gives this one a
 * new id; every answer goes back to the card, never with a password in it.
 */
@WebMvcTest({AccountController.class, PasswordLoginController.class})
@Import({SecurityConfig.class, com.scan2play.service.PlansOffConfig.class, GuestRequestLimiter.class})
class AccountPasswordWebTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private PasswordAccountService accounts;
    @MockitoBean
    private SiteCounter siteCounter;
    @MockitoBean
    private AccountSessions accountSessions;
    @MockitoBean
    private AccountDeletionService deletion;

    private MockHttpSession session;

    private static OAuth2AuthenticationToken login(String sub, String registration) {
        var authorities = AuthorityUtils.createAuthorityList("OAUTH2_USER");
        return new OAuth2AuthenticationToken(new DefaultOAuth2User(authorities,
                Map.of("sub", sub, "email", "ola@example.com", "email_verified", true), "sub"), authorities, registration);
    }

    /** A logged-in session and the CSRF token of a page it opened, as the settings page gives it. */
    private MockHttpServletRequestBuilder changeAs(OAuth2AuthenticationToken who) throws Exception {
        session = new MockHttpSession();
        session.setAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY, new SecurityContextImpl(who));
        MvcResult page = mockMvc.perform(get("/password/forgot").session(session)).andReturn();
        return post("/dj/account/password").session(session).param("_csrf", WishWebTest.csrf(WishWebTest.html(page)))
                .param("partyCode", "ABC12");
    }

    /** "Usuń konto" as {@link #changeAs} sends "Zmień hasło": a logged-in session with its page's CSRF token. */
    private MockHttpServletRequestBuilder deleteAs(OAuth2AuthenticationToken who) throws Exception {
        session = new MockHttpSession();
        session.setAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY, new SecurityContextImpl(who));
        MvcResult page = mockMvc.perform(get("/password/forgot").session(session)).andReturn();
        return post("/dj/delete-account").session(session).param("_csrf", WishWebTest.csrf(WishWebTest.html(page)))
                .param("partyCode", "ABC12");
    }

    /**
     * A password account deletes itself only with its current password (counted as a login's, {@link PasswordAccountService#checkPassword}):
     * a session left open on someone else's device is not enough. A wrong or missing one goes back to the card, nothing deleted.
     */
    @Test
    void usunKonto_ofAPasswordAccount_asksTheCurrentPassword() throws Exception {
        when(accounts.checkPassword(eq("local:7"), eq("zle-haslo"), any())).thenReturn(ChangeOutcome.WRONG);
        when(accounts.checkPassword(eq("local:7"), eq("za-duzo"), any())).thenReturn(ChangeOutcome.LOCKED);
        when(accounts.checkPassword(eq("local:7"), eq("stare-haslo-1"), any())).thenReturn(ChangeOutcome.OK);
        OAuth2AuthenticationToken ola = login("local:7", PasswordLoginController.REGISTRATION_ID);

        mockMvc.perform(deleteAs(ola)).andExpect(redirectedUrl("/dj/settings?party=ABC12"))
                .andExpect(flash().attribute(AccountController.DELETE_ERROR, "account.change.current_missing"));
        mockMvc.perform(deleteAs(ola).param("currentPassword", "zle-haslo")).andExpect(redirectedUrl("/dj/settings?party=ABC12"))
                .andExpect(flash().attribute(AccountController.DELETE_ERROR, "account.change.wrong"));
        mockMvc.perform(deleteAs(ola).param("currentPassword", "za-duzo"))
                .andExpect(flash().attribute(AccountController.DELETE_ERROR, "account.change.locked"));
        verifyNoInteractions(deletion);

        mockMvc.perform(deleteAs(ola).param("currentPassword", "stare-haslo-1")).andExpect(redirectedUrl("/"));
        verify(deletion).deleteAllUserData("local:7");
        assertThat(session.isInvalid()).as("logged out").isTrue();
    }

    /** A Google account has no password of ours: the menu's question is its check. */
    @Test
    void usunKonto_ofAGoogleAccount_deletesWithoutAPassword() throws Exception {
        mockMvc.perform(deleteAs(login("google-sub-1", "google"))).andExpect(redirectedUrl("/"));
        verify(deletion).deleteAllUserData("google-sub-1");
        verify(accounts, never()).checkPassword(anyString(), anyString(), any());
        assertThat(session.isInvalid()).isTrue();
    }

    @Test
    void usunKonto_withoutThePagesCsrfToken_deletesNothing() throws Exception {
        session = new MockHttpSession();
        session.setAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY,
                new SecurityContextImpl(login("google-sub-1", "google")));
        mockMvc.perform(post("/dj/delete-account").session(session)).andExpect(status().isForbidden());
        verifyNoInteractions(deletion);
    }

    private MockHttpServletRequestBuilder passwordAccount() throws Exception {
        return changeAs(login("local:7", PasswordLoginController.REGISTRATION_ID));
    }

    @Test
    void aNewPassword_endsTheOtherSessions_andKeepsThisOneUnderANewId() throws Exception {
        when(accounts.changePassword(eq("local:7"), eq("stare-haslo-1"), eq("nowe-haslo-22"), any(), any())).thenReturn(ChangeOutcome.OK);
        MockHttpServletRequestBuilder form = passwordAccount();
        String before = session.getId();

        MvcResult result = mockMvc.perform(form.param("currentPassword", "stare-haslo-1").param("newPassword", "nowe-haslo-22")
                        .param("repeatPassword", "nowe-haslo-22"))
                .andExpect(status().is3xxRedirection()).andExpect(redirectedUrl("/dj/settings?party=ABC12"))
                .andExpect(flash().attribute(AccountController.ACCOUNT_CHANGED, true)).andReturn();

        verify(accountSessions).endAllBut("local:7", before);
        assertThat(result.getRequest().getSession().getId()).as("a new session id after the password changed").isNotEqualTo(before);
        assertThat(result.getRequest().getSession().getAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY))
                .as("still logged in").isNotNull();
    }

    @Test
    void withoutThePagesCsrfToken_nothingChanges() throws Exception {
        session = new MockHttpSession();
        session.setAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY,
                new SecurityContextImpl(login("local:7", PasswordLoginController.REGISTRATION_ID)));
        mockMvc.perform(post("/dj/account/password").session(session).param("currentPassword", "stare-haslo-1")
                        .param("newPassword", "nowe-haslo-22").param("repeatPassword", "nowe-haslo-22"))
                .andExpect(status().isForbidden());
        verifyNoInteractions(accounts);
    }

    @Test
    void notLoggedIn_nothingChanges() throws Exception {
        mockMvc.perform(post("/dj/account/password").param("currentPassword", "a").param("newPassword", "nowe-haslo-22"))
                .andExpect(result -> assertThat(result.getResponse().getStatus()).isIn(302, 403, 404));
        verifyNoInteractions(accounts);
    }

    /** What the form says wrong is said before any password is compared (no bcrypt, no count of a wrong password). */
    @Test
    void theFormsOwnMistakes_areSaidWithoutComparingThePassword() throws Exception {
        mockMvc.perform(passwordAccount().param("currentPassword", "").param("newPassword", "nowe-haslo-22").param("repeatPassword", "nowe-haslo-22"))
                .andExpect(flash().attribute(AccountController.ACCOUNT_ERROR, "account.change.current_missing"));
        mockMvc.perform(passwordAccount().param("currentPassword", "stare-haslo-1").param("newPassword", "krotkie").param("repeatPassword", "krotkie"))
                .andExpect(flash().attribute(AccountController.ACCOUNT_ERROR, "account.password.short"));
        mockMvc.perform(passwordAccount().param("currentPassword", "stare-haslo-1").param("newPassword", "x".repeat(65))
                        .param("repeatPassword", "x".repeat(65)))
                .andExpect(flash().attribute(AccountController.ACCOUNT_ERROR, "account.password.long"));
        mockMvc.perform(passwordAccount().param("currentPassword", "stare-haslo-1").param("newPassword", "nowe-haslo-22")
                        .param("repeatPassword", "nowe-haslo-23"))
                .andExpect(redirectedUrl("/dj/settings?party=ABC12"))
                .andExpect(flash().attribute(AccountController.ACCOUNT_ERROR, "account.change.mismatch"));
        verifyNoInteractions(accounts);
    }

    @Test
    void theServicesAnswers_goBackToTheCard_andNoSessionEnds() throws Exception {
        Map<ChangeOutcome, String> keys = Map.of(ChangeOutcome.WRONG, "account.change.wrong", ChangeOutcome.LOCKED, "account.change.locked",
                ChangeOutcome.SAME, "account.change.same", ChangeOutcome.NO_ACCOUNT, "account.change.google");
        for (Map.Entry<ChangeOutcome, String> answer : keys.entrySet()) {
            when(accounts.changePassword(anyString(), anyString(), anyString(), any(), any())).thenReturn(answer.getKey());
            mockMvc.perform(passwordAccount().param("currentPassword", "stare-haslo-1").param("newPassword", "nowe-haslo-22")
                            .param("repeatPassword", "nowe-haslo-22"))
                    .andExpect(redirectedUrl("/dj/settings?party=ABC12"))
                    .andExpect(flash().attribute(AccountController.ACCOUNT_ERROR, answer.getValue()))
                    .andExpect(flash().attributeCount(1));
        }
        verify(accountSessions, never()).endAllBut(anyString(), anyString());
    }

    @Test
    void aGoogleAccount_hasNoPasswordOfOurs() throws Exception {
        mockMvc.perform(changeAs(login("1234567890", "google")).param("currentPassword", "cokolwiek-1").param("newPassword", "nowe-haslo-22")
                        .param("repeatPassword", "nowe-haslo-22"))
                .andExpect(flash().attribute(AccountController.ACCOUNT_ERROR, "account.change.google"));
        verifyNoInteractions(accounts);
    }

    /** The party code goes back into the address only as a code: anything else is the default panel's settings. */
    @Test
    void theWayBack_carriesOnlyAPartyCode() {
        assertThat(AccountController.backToTheCard("ABC12")).isEqualTo("redirect:/dj/settings?party=ABC12");
        assertThat(AccountController.backToTheCard("")).isEqualTo("redirect:/dj/settings");
        assertThat(AccountController.backToTheCard("x&y=//evil.example")).isEqualTo("redirect:/dj/settings");
        assertThat(AccountController.backToTheCard("ABC12\r\nSet-Cookie: a=b")).isEqualTo("redirect:/dj/settings");
    }
}
