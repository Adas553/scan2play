package com.scan2play.controller;

import com.scan2play.service.AccountDeletionService;
import com.scan2play.service.AccountSessions;
import com.scan2play.service.GuestRequestLimiter;
import com.scan2play.service.PasswordAccountService;
import com.scan2play.service.PasswordAccountService.ChangeOutcome;
import com.scan2play.service.PasswordAccountService.PasswordProblem;
import com.scan2play.util.AccountIds;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import org.springframework.web.util.UriComponentsBuilder;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * "Zmień hasło" of the card "Twoje konto" (settings.html): a password account's new password, the current one asked first
 * ({@link PasswordAccountService#changePassword}). A page load back to the card, its answer in a flash — the passwords are never
 * put back into the page. A new password ends every other session of the account (a stolen session ends with the old password) and
 * gives this one a new id. A Google account has no password of ours: its card says so and leads to Google's.
 * <p>
 * "Usuń konto" (Google's user data policy: a person must be able to delete their data): everything of the logged-in account
 * ({@link AccountDeletionService}), then the session ends and the home page opens. A password account types its current password
 * first, as for a new one; a Google account has none of ours — the menu's question is its check.
 */
@Controller
@RequiredArgsConstructor
@Slf4j
public class AccountController {

    /** Flash: the message key of what was wrong with the form ({@code account.change.*}, {@code account.password.*}). */
    public static final String ACCOUNT_ERROR = "accountError";
    /** Flash: the message key of why "Usuń konto" was refused (a password account's current password). */
    public static final String DELETE_ERROR = "accountDeleteError";
    /** Flash: the password was changed. */
    public static final String ACCOUNT_CHANGED = "accountChanged";
    /** A party code as the settings' address may carry it back; anything else is left out (the default panel's settings). */
    private static final Pattern PARTY_CODE = Pattern.compile("[A-Za-z0-9]{1,32}");

    private final PasswordAccountService accounts;
    private final AccountSessions sessions;
    private final GuestRequestLimiter clientAddress;
    private final AccountDeletionService deletion;

    @PostMapping("/dj/account/password")
    public String changePassword(@RequestParam(defaultValue = "") String partyCode,
                                 @RequestParam(defaultValue = "") String currentPassword,
                                 @RequestParam(defaultValue = "") String newPassword,
                                 @RequestParam(defaultValue = "") String repeatPassword,
                                 OAuth2AuthenticationToken authentication, HttpServletRequest request, Locale locale,
                                 RedirectAttributes redirect) {
        String back = backToTheCard(partyCode);
        if (!PasswordLoginController.REGISTRATION_ID.equals(authentication.getAuthorizedClientRegistrationId())) {
            redirect.addFlashAttribute(ACCOUNT_ERROR, "account.change.google");
            return back;
        }
        if (currentPassword.isEmpty()) {
            redirect.addFlashAttribute(ACCOUNT_ERROR, "account.change.current_missing");
            return back;
        }
        PasswordProblem problem = PasswordAccountService.passwordProblem(newPassword);
        if (problem != null) {
            redirect.addFlashAttribute(ACCOUNT_ERROR, "account.password." + problem.name().toLowerCase(Locale.ROOT));
            return back;
        }
        if (!newPassword.equals(repeatPassword)) {
            redirect.addFlashAttribute(ACCOUNT_ERROR, "account.change.mismatch");
            return back;
        }
        ChangeOutcome outcome = accounts.changePassword(authentication.getName(), currentPassword, newPassword,
                clientAddress.clientIp(request), locale);
        switch (outcome) {
            case OK -> {
                // every other device of the account logged out; this one stays, under a new session id
                sessions.endAllBut(authentication.getName(), request.getSession().getId());
                request.changeSessionId();
                redirect.addFlashAttribute(ACCOUNT_CHANGED, true);
            }
            case WRONG -> redirect.addFlashAttribute(ACCOUNT_ERROR, "account.change.wrong");
            case LOCKED -> redirect.addFlashAttribute(ACCOUNT_ERROR, "account.change.locked");
            case SAME -> redirect.addFlashAttribute(ACCOUNT_ERROR, "account.change.same");
            case NO_ACCOUNT -> redirect.addFlashAttribute(ACCOUNT_ERROR, "account.change.google");
        }
        return back;
    }

    @PostMapping("/dj/delete-account")
    public String deleteAccount(@RequestParam(defaultValue = "") String partyCode,
                                @RequestParam(defaultValue = "") String currentPassword,
                                OAuth2AuthenticationToken authentication, HttpServletRequest request, RedirectAttributes redirect) {
        String ownerId = authentication.getName();
        if (PasswordLoginController.REGISTRATION_ID.equals(authentication.getAuthorizedClientRegistrationId())) {
            String refused = currentPassword.isEmpty() ? "account.change.current_missing"
                    : switch (accounts.checkPassword(ownerId, currentPassword, clientAddress.clientIp(request))) {
                        case OK -> null;
                        case LOCKED -> "account.change.locked";
                        case WRONG, SAME, NO_ACCOUNT -> "account.change.wrong";
                    };
            if (refused != null) {
                redirect.addFlashAttribute(DELETE_ERROR, refused);
                return backToTheCard(partyCode);
            }
        }
        log.info("Account deletion requested by ownerId={}", AccountIds.forLog(ownerId));
        deletion.deleteAllUserData(ownerId);
        HttpSession session = request.getSession(false);
        if (session != null) {
            session.invalidate();
        }
        return ViewAttributes.REDIRECT_HOME;
    }

    /**
     * The settings of the party the form came from; the card unfolded by its answer (settings.html). No {@code #accountCard}: an
     * anchor scrolls the card's top to the screen's, a jump from the button just pressed — without one the page comes back where it
     * was (scroll-restore.js).
     */
    static String backToTheCard(String partyCode) {
        UriComponentsBuilder settings = UriComponentsBuilder.fromPath("/dj/settings");
        if (PARTY_CODE.matcher(partyCode).matches()) {
            settings.queryParam("party", partyCode);
        }
        return "redirect:" + settings.build().toUriString();
    }
}
