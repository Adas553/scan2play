package com.scan2play.repository;

import com.scan2play.entity.PartySettingsEntity;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Repository
public interface PartySettingsRepository extends JpaRepository<PartySettingsEntity, Long> {

    /**
     * Finds party settings by its unique 5-character code.
     *
     * @param partyCode The unique code of the party.
     * @return An Optional containing the PartySettingsEntity if found.
     */
    Optional<PartySettingsEntity> findByPartyCode(String partyCode);

    /** Whether the party is there (its unique index): a guest's request is saved only while it is ({@code SongRequestCommandService}). */
    boolean existsByPartyCode(String partyCode);

    /**
     * Which of these codes are parties' (the unique index): a guest's typed code read with O / 0, I / 1 the other way round — at
     * most 31 codes in, as many out ({@code PartyCodes.lookalikeReadings}).
     */
    @Query("SELECT p.partyCode FROM PartySettingsEntity p WHERE p.partyCode IN :codes")
    List<String> findExistingCodes(@Param("codes") Collection<String> codes);

    /**
     * Finds party settings by the owner's unique ID (OAuth2 ID).
     *
     * @param ownerId The unique identifier of the DJ/Owner.
     * @return An Optional containing the PartySettingsEntity if found.
     */
    Optional<PartySettingsEntity> findByOwnerId(String ownerId);

    /**
     * The organisers new since {@code since} who have an address to write to (V48), the newest first, as many as {@code limit} — for
     * the site's owner on {@code /dj/stats}. The parties of before have no day and are never here; neither is the demo, which has no
     * address.
     */
    @Query("SELECT p FROM PartySettingsEntity p WHERE p.createdAt >= :since AND p.ownerEmail IS NOT NULL ORDER BY p.createdAt DESC")
    List<PartySettingsEntity> newOrganisers(@Param("since") Instant since, Limit limit);

    /** The party whose hosts' link (V29, {@code /h/{token}}) has this secret — the unique index of the column. */
    Optional<PartySettingsEntity> findByHostToken(String hostToken);

    /** The party whose kiosk link (V56, {@code /k/{token}}) has this secret — the unique index of the column. */
    Optional<PartySettingsEntity> findByKioskToken(String kioskToken);

    /** The party whose staff invitation link (V30, {@code /join/{token}}) has this secret — the unique index of the column. */
    Optional<PartySettingsEntity> findByStaffToken(String staffToken);

    /**
     * The party, its row locked until the transaction ends ({@code SELECT … FOR UPDATE}): people joining its staff at the same moment
     * are counted one after another, so the staff never passes its limit ({@code PartyStaffService.join}, {@code StaffJoinIT}); two
     * writes of the settings take turns ({@code PartySettingsCommandService.updateSettings}); the account's deletion waits for them
     * ({@code AccountDeletionService}).
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT p FROM PartySettingsEntity p WHERE p.partyCode = :partyCode")
    Optional<PartySettingsEntity> lockByPartyCode(@Param("partyCode") String partyCode);

    /**
     * The party whose invitation link this is, its row locked as {@link #lockByPartyCode} — the first read of a join, so the link's
     * role is read under the lock: an organiser making a new link at that moment is waited for, and PostgreSQL then checks the token
     * again — the old link joins nobody, not even with its old role ({@code PartyStaffRepositoryIT}).
     */
    /**
     * Opens or closes, in one statement, the parties whose planned moment (V55) has come by {@code now}, at most {@code limit} of them:
     * open by a due open, closed by a due close — both due (the server was down), as the later one left it —, and the due moments
     * cleared. Each row is found by the partial indexes of {@code next_open_at} / {@code next_close_at}; a row someone holds (a DJ's
     * write, another instance's run) is skipped until the next run, so a moment is never applied twice ({@code PartyScheduleIT}). The
     * rows are picked once, in a CTE: as {@code id IN (SELECT … LIMIT … SKIP LOCKED)} the planner may run the subquery again for every
     * row, each run skipping the rows the statement had just changed and taking others — the limit was not kept. Only through
     * {@code PartySettingsCommandService.applyDueSchedule}, which empties the cache.
     *
     * @return each party changed: its code and whether it is open now
     */
    @Query(value = "WITH due AS MATERIALIZED (SELECT d.id FROM party_settings d"
            + "     WHERE d.next_open_at <= :now OR d.next_close_at <= :now LIMIT :limit FOR UPDATE SKIP LOCKED)"
            + " UPDATE party_settings p SET"
            + " active = CASE WHEN p.next_open_at <= :now AND p.next_close_at <= :now THEN p.next_open_at > p.next_close_at"
            + "               WHEN p.next_open_at <= :now THEN true ELSE false END,"
            + " next_open_at = CASE WHEN p.next_open_at <= :now THEN NULL ELSE p.next_open_at END,"
            + " next_close_at = CASE WHEN p.next_close_at <= :now THEN NULL ELSE p.next_close_at END"
            + " FROM due WHERE p.id = due.id AND (p.next_open_at <= :now OR p.next_close_at <= :now)"
            + " RETURNING p.party_code, p.active", nativeQuery = true)
    List<Object[]> applyDueSchedule(@Param("now") Instant now, @Param("limit") int limit);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT p FROM PartySettingsEntity p WHERE p.staffToken = :staffToken")
    Optional<PartySettingsEntity> lockByStaffToken(@Param("staffToken") String staffToken);

    /** The party of a "Nie wysyłaj mi tego" link (V64): the unique index of the secret. */
    Optional<PartySettingsEntity> findByEmailToken(String emailToken);

    /**
     * The welcome e-mail claimed (V64): marked as sent at {@code now} when it was not yet and there is an address to send to — one
     * statement, so of two logins at once (or a login and the nightly job) one gets 1 and sends, the other 0. The caller empties the
     * cache ({@code PartySettingsCommandService.claimWelcome}).
     */
    @Transactional
    @Modifying
    @Query(value = "UPDATE party_settings SET welcome_sent_at = :now WHERE party_code = :partyCode AND welcome_sent_at IS NULL"
            + " AND owner_email IS NOT NULL", nativeQuery = true)
    int claimWelcome(@Param("partyCode") String partyCode, @Param("now") Instant now);

    /** A claimed welcome given back (its send failed): the nightly job tries again. */
    @Transactional
    @Modifying
    @Query(value = "UPDATE party_settings SET welcome_sent_at = NULL WHERE party_code = :partyCode", nativeQuery = true)
    int releaseWelcome(@Param("partyCode") String partyCode);

    /**
     * The parties made since {@code since} whose welcome has not gone and that have an address, the oldest first, at most
     * {@code limit} — the nightly retry; {@code idx_party_settings_welcome_due} finds them.
     */
    @Query(value = "SELECT party_code FROM party_settings WHERE welcome_sent_at IS NULL AND created_at >= :since"
            + " AND owner_email IS NOT NULL ORDER BY created_at LIMIT :limit", nativeQuery = true)
    List<String> welcomesDue(@Param("since") Instant since, @Param("limit") int limit);

    /** "Pokazuj na TV i kiosku, co teraz leci" (V84): one column, the row's other columns untouched. */
    @Transactional
    @Modifying
    @Query(value = "UPDATE party_settings SET now_playing_shown = :on WHERE party_code = :partyCode", nativeQuery = true)
    int setNowPlayingShown(@Param("partyCode") String partyCode, @Param("on") boolean on);

    /**
     * "Nowości mailem" (V80) switched on or off at {@code now} — the time is the proof of the consent. The news they have had is
     * {@link #markNewsKnown}'s: whoever says yes is logged in, so the news now is in their panel already. The caller empties the cache.
     */
    @Transactional
    @Modifying
    @Query(value = "UPDATE party_settings SET news_emails = :on, news_emails_at = :now WHERE party_code = :partyCode",
            nativeQuery = true)
    int setNewsEmails(@Param("partyCode") String partyCode, @Param("on") boolean on, @Param("now") Instant now);

    /** The organisers the news {@code number} is due to: said yes, have an address, have not had it — at most {@code limit}. */
    @Query(value = "SELECT party_code FROM party_settings WHERE news_emails AND news_sent < :number AND owner_email IS NOT NULL"
            + " ORDER BY party_code LIMIT :limit", nativeQuery = true)
    List<String> newsDue(@Param("number") int number, @Param("limit") int limit);

    /** How many organisers said yes to the news e-mails, and how many of them have had the news {@code number}: [yes, had]. */
    @Query(value = "SELECT count(*), count(*) FILTER (WHERE news_sent >= :number) FROM party_settings"
            + " WHERE news_emails AND owner_email IS NOT NULL", nativeQuery = true)
    List<Object[]> newsCounts(@Param("number") int number);

    /**
     * The news {@code number}'s e-mail claimed for one organiser: one statement, so of two sends at once one gets 1 and sends. Only
     * while they still say yes — switched off meanwhile, nothing goes.
     */
    @Transactional
    @Modifying
    @Query(value = "UPDATE party_settings SET news_sent = :number WHERE party_code = :partyCode AND news_emails"
            + " AND news_sent < :number AND owner_email IS NOT NULL", nativeQuery = true)
    int claimNews(@Param("partyCode") String partyCode, @Param("number") int number);

    /**
     * The news {@code number} known to the organiser without an e-mail: they are logged in while it is there (their panel opened, or
     * the consent given — only ever by someone logged in), so its e-mail would tell them what they already have. Counted with the
     * e-mailed ones ({@code news_sent}); a later news is due to them as to anyone. 1 when this call marked it.
     */
    @Transactional
    @Modifying
    @Query(value = "UPDATE party_settings SET news_sent = :number WHERE party_code = :partyCode AND news_sent < :number",
            nativeQuery = true)
    int markNewsKnown(@Param("partyCode") String partyCode, @Param("number") int number);

    /** A claimed news e-mail given back (its send failed): due again, to the next send. */
    @Transactional
    @Modifying
    @Query(value = "UPDATE party_settings SET news_sent = :number - 1 WHERE party_code = :partyCode AND news_sent = :number",
            nativeQuery = true)
    int releaseNews(@Param("partyCode") String partyCode, @Param("number") int number);
}
