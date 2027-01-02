package com.scan2play.repository;

import com.scan2play.entity.SongRequestEntity;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;

@Repository
public interface SongRequestRepository extends JpaRepository<SongRequestEntity, Long> {

    /**
     * What "Podsumowanie wieczoru" keeps of the requests a statement deletes (V61): appended to a {@code WITH gone AS (DELETE …
     * RETURNING *)}, it copies each deleted request into {@code evening_song} — its song's name (none for a request the AI rejected:
     * that name is what the guest typed), its times, how it ended (as {@code EveningSummaryService.statusOf}), its votes, tips and
     * counts, why the AI rejected it (V62); never a guest's words. Only a party's that is still there (a request without a party row has no evening to keep). Its
     * own CTE: PostgreSQL runs it whether the final SELECT reads it or not.
     */
    String KEEP_FOR_THE_SUMMARY = ", kept AS (INSERT INTO evening_song (song_request_id, party_code, song_name, requested_at,"
            + " played_at, status, votes, tips, dedications, added_by_dj, via_kiosk, from_wishes, reject_reason)"
            + " SELECT g.id, g.party_code, CASE WHEN g.status = 'REJECTED_BY_AI' THEN NULL ELSE g.song_name END, g.requested_at,"
            + " g.played_at, g.status, g.votes, g.tips, g.dedications, g.added_by_dj, g.via_kiosk, g.from_wishes,"
            + " CASE WHEN g.status = 'REJECTED_BY_AI' THEN g.reject_reason END FROM (SELECT gone.*, CASE"
            + " WHEN gone.decision = 'played' THEN 'PLAYED'"
            + " WHEN gone.decision = 'rejected' AND gone.skipped_at IS NOT NULL THEN 'SKIPPED'"
            + " WHEN gone.decision = 'rejected' AND gone.cleared_at IS NOT NULL THEN 'CLEARED'"
            + " WHEN gone.decision = 'rejected' THEN 'REJECTED_BY_AI' ELSE 'WAITING' END AS status FROM gone) g"
            + " WHERE g.requested_at IS NOT NULL AND EXISTS (SELECT 1 FROM party_settings p WHERE p.party_code = g.party_code)"
            + " ON CONFLICT (song_request_id) DO NOTHING)";


    /**
     * The party's waiting requests, the newest first, so that a bound reached leaves out the oldest and never the one just sent. Read through
     * {@code DjService.getWaiting}, which bounds it with {@code SongRequestCommandService.QUEUE_READ}: the match of a request for a song
     * that waits already (a vote, not a second row) needs every one of them. {@code idx_party_decision_time} finds the rows.
     */
    @Query("SELECT s FROM SongRequestEntity s WHERE s.partyCode = :partyCode AND s.decision = 'accepted' ORDER BY s.requestedAt DESC, s.id DESC")
    List<SongRequestEntity> findNewestWaiting(@Param("partyCode") String partyCode, Pageable pageable);

    /**
     * The party's requests the DJ skipped ("Pomiń", {@code skipped_at}, V20) after {@code since}, the latest skip first — a request
     * for one of them again does not come back to the DJ's queue ({@code SongRequestCommandService}). Bounded by the pageable;
     * {@code idx_party_decision_time} narrows it to the party's rejected requests.
     */
    @Query("SELECT s FROM SongRequestEntity s WHERE s.partyCode = :partyCode AND s.decision = 'rejected' AND s.skippedAt > :since "
            + "ORDER BY s.skippedAt DESC")
    List<SongRequestEntity> findSkippedByTheDj(@Param("partyCode") String partyCode, @Param("since") Instant since,
                                               Pageable pageable);

    /**
     * Those of {@code ids} — what one guest's session remembers, so a bounded list — that the AI rejected at this party and that are
     * still so: not skipped, nor cleared from the queue.
     */
    @Query("SELECT s FROM SongRequestEntity s WHERE s.id IN :ids AND s.partyCode = :partyCode AND s.decision = 'rejected' "
            + "AND s.skippedAt IS NULL AND s.clearedAt IS NULL")
    List<SongRequestEntity> findRejectedByTheAi(@Param("partyCode") String partyCode, @Param("ids") Collection<Long> ids);

    /**
     * The party's songs the DJ took though the AI had rejected them ("✓ Przyjmij", V102) after {@code since}, the latest first: played
     * since, cleared by the night or waiting, all the same. Not one that was itself skipped afterwards; a skip of another request for
     * the same song is the caller's to look for. Asked for only when the AI rejects a request ({@code SongEvaluationService});
     * {@code idx_party_decision_time} narrows it to the party's rows.
     */
    @Query("SELECT s FROM SongRequestEntity s WHERE s.partyCode = :partyCode AND s.djAcceptedAt > :since AND s.skippedAt IS NULL "
            + "ORDER BY s.djAcceptedAt DESC")
    List<SongRequestEntity> findAcceptedByTheDj(@Param("partyCode") String partyCode, @Param("since") Instant since, Pageable pageable);

    /**
     * The DJ's "✓ Przyjmij" of the party's songs no longer hold (another vibe, the next party: {@code NewPartyService}) — but for those
     * that wait, which the DJ has in the queue. Only the ones after {@code since}: an older one holds no longer anyway, and the DJ is
     * told the number. Under the party's requests' lock.
     *
     * @return how many there were
     */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("UPDATE SongRequestEntity s SET s.djAcceptedAt = NULL WHERE s.partyCode = :partyCode AND s.djAcceptedAt > :since "
            + "AND s.decision <> 'accepted'")
    int forgetAcceptedByTheDj(@Param("partyCode") String partyCode, @Param("since") Instant since);

    /** How many requests wait in the party's queue. */
    @Query("SELECT COUNT(s) FROM SongRequestEntity s WHERE s.partyCode = :partyCode AND s.decision = 'accepted'")
    long countWaiting(@Param("partyCode") String partyCode);

    /**
     * The party's songs that played most recently — the ones the AI must not accept again (its duplicate rule). By the moment they
     * played, not when they were asked for: a song asked for early and played just now is one of the last. A song played before
     * V6 (no {@code played_at}) counts by its request time, as in the history. Only those played after {@code since}: a party's code
     * serves the DJ's next event too, and a song of last Saturday is no repeat tonight.
     *
     * @param partyCode The unique code of the party.
     * @param since     The oldest moment of play that still counts.
     * @param pageable  How many to read.
     * @return The songs that played, the latest first.
     */
    @Query("SELECT s FROM SongRequestEntity s WHERE s.partyCode = :partyCode AND s.decision = 'played' "
            + "AND COALESCE(s.playedAt, s.requestedAt) > :since "
            + "ORDER BY COALESCE(s.playedAt, s.requestedAt) DESC, s.id DESC")
    List<SongRequestEntity> findRecentlyPlayed(@Param("partyCode") String partyCode, @Param("since") Instant since,
                                               Pageable pageable);

    /**
     * The party's played and/or rejected requests, the most recent event first — for the DJ history
     * ({@code PlayHistoryService}). The moment of an event is the DJ's: when the request was played, skipped ("Pomiń", V20) or
     * cleared with the queue (V25); for one the AI rejected, or one played before V6 (no {@code played_at}), when it was requested
     * (the owner, 2026-10-12: a skip stood among the requests of its time, a "Zagrane" at the top). The read is bounded by the pageable and
     * limited to one party and the given decisions; sorting the party's rows on the expression is cheap next to that.
     *
     * @param partyCode The unique code of the party.
     * @param decisions The decisions to include (played, rejected).
     * @param pageable  How many to read.
     * @return The most recent requests, newest event first.
     */
    @Query("SELECT s FROM SongRequestEntity s WHERE s.partyCode = :partyCode AND s.decision IN :decisions "
            + "ORDER BY COALESCE(s.playedAt, s.skippedAt, s.clearedAt, s.requestedAt) DESC, s.id DESC")
    List<SongRequestEntity> findHistory(@Param("partyCode") String partyCode,
                                        @Param("decisions") Collection<String> decisions,
                                        Pageable pageable);

    /**
     * The party's evenings, the latest first: each day ({@code "2026-10-03"}) a request was made on, with the guests' votes of it, its
     * played requests, the ones the AI rejected and its first and last request (the summary's "Ostatnie wieczory") —
     * the day in Polish time, moved back by {@code EveningSummaryService.EVENING_STARTS} (6 hours), so a request at 01:30 belongs to
     * the evening before. Its requests and the songs kept of the ones gone ({@code evening_song}, V61; a request is in one of them,
     * never in both). The votes as the summary counts them: of the songs the AI let through (a skipped or cleared one too, not one it
     * rejected), without the DJ's own first vote of a song they added (V44; the first vote of one from the wishes is a guest's, V92 —
     * and its moment is the DJ's click, not the first or the last request, unless the evening has no other); an evening of rejections alone is there with 0. A row
     * is {@code [day as text, votes, played, rejected by the AI, first request, last request]}. Bounded by {@code limit}; a party's rows are what 30 days of requests (≤ 300 a day) and
     * 13 months of kept songs are, found by {@code idx_party_decision_time} and {@code idx_evening_song_party_time}.
     */
    @Query(value = "SELECT to_char(CAST((r.requested_at AT TIME ZONE 'Europe/Warsaw') - INTERVAL '6 hours' AS date), 'YYYY-MM-DD'),"
            + " COALESCE(SUM(r.votes - CASE WHEN r.added_by_dj AND NOT r.from_wishes THEN 1 ELSE 0 END) FILTER (WHERE r.status <> 'REJECTED_BY_AI'), 0),"
            + " COUNT(*) FILTER (WHERE r.status = 'PLAYED'), COUNT(*) FILTER (WHERE r.status = 'REJECTED_BY_AI'),"
            + " COALESCE(MIN(r.requested_at) FILTER (WHERE NOT r.from_wishes), MIN(r.requested_at)),"
            + " COALESCE(MAX(r.requested_at) FILTER (WHERE NOT r.from_wishes), MAX(r.requested_at))"
            + " FROM (SELECT requested_at, votes, added_by_dj, from_wishes, CASE WHEN decision = 'played' THEN 'PLAYED'"
            + " WHEN decision = 'rejected' AND skipped_at IS NULL AND cleared_at IS NULL THEN 'REJECTED_BY_AI' ELSE 'OTHER' END AS status"
            + " FROM song_requests WHERE party_code = :partyCode AND requested_at IS NOT NULL"
            + " UNION ALL SELECT requested_at, votes, added_by_dj, from_wishes, status FROM evening_song"
            + " WHERE party_code = :partyCode) r GROUP BY 1 ORDER BY 1 DESC LIMIT :limit",
            nativeQuery = true)
    List<Object[]> findEvenings(@Param("partyCode") String partyCode, @Param("limit") int limit);

    /**
     * The party's requests made in {@code [from, to)}, every decision, the first asked first — one evening of the summary
     * ({@code EveningSummaryService}). Bounded by the pageable.
     */
    @Query("SELECT s FROM SongRequestEntity s WHERE s.partyCode = :partyCode AND s.requestedAt >= :from AND s.requestedAt < :to "
            + "ORDER BY s.requestedAt, s.id")
    List<SongRequestEntity> findRequestedBetween(@Param("partyCode") String partyCode, @Param("from") Instant from,
                                                 @Param("to") Instant to, Pageable pageable);

    /**
     * A fingerprint of the queue state: how many wait, the newest id, and an md5 of every waiting row's id, votes, tips, dedications,
     * other versions and the moment it was put back or kept (the DJ's tips change no row count; what a guest adds to their own waiting song
     * changes no vote; the line of what the next night takes changes with that moment alone). Part of
     * the version the panel's poll compares (a 204 when nothing changed). The hash, not sums of them: a "Zagrane" and a restore of an
     * older request with as many votes, or a 👍 moved from one song to another, leaves the sums as they are and the DJ's other windows
     * on the old list. One pass over the party's waiting rows; {@code idx_party_decision_time} finds them.
     *
     * @param partyCode The unique code of the party.
     * @param decisions The list of statuses to include.
     * @return A string like "12-487-9e107d9d372bb6826bd81d3542a419d6" (count-maxId-md5); "0-0-" and the md5 of nothing if empty.
     */
    @Query(value = "SELECT CONCAT_WS('-', COUNT(*), COALESCE(MAX(id), 0),"
            + " md5(COALESCE(string_agg(CONCAT_WS(':', id, votes, tips, dedications, other_versions, EXTRACT(EPOCH FROM restored_at)),"
            + " ',' ORDER BY id), '')))"
            + " FROM song_requests WHERE party_code = :partyCode AND decision IN (:decisions)", nativeQuery = true)
    String computeFingerprint(@Param("partyCode") String partyCode,
                              @Param("decisions") Collection<String> decisions);

    /**
     * The DJ's "Zagrane": one atomic {@code UPDATE}, only a request of this party that waits — or has played already (a second
     * confirmation, its first moment kept). A window with an old list cannot turn a request the DJ skipped meanwhile (its two hours
     * out of the queue would be lost), cleared with the queue or rejected by the AI into a played one (review 2026-10-14 W5); the
     * DJ's action read the row and saved it before, whatever its decision. No lock needed, as {@link #addVote}: a "Zagrane" that
     * meets a skip either finds the request waiting or finds it skipped.
     *
     * @return 1 when the request is played now, 0 when it is not this party's, is gone or no longer waits
     */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("UPDATE SongRequestEntity s SET s.decision = 'played', s.playedAt = COALESCE(s.playedAt, :now) "
            + "WHERE s.id = :id AND s.partyCode = :partyCode AND s.decision IN ('accepted', 'played')")
    int markPlayed(@Param("id") Long id, @Param("partyCode") String partyCode, @Param("now") Instant now);

    /**
     * "Pomiń": the party's request leaves the queue as rejected, skipped {@code now} — only while it waits. A request played,
     * cleared or skipped meanwhile in another window is left as it is (PostgreSQL asks the condition again of the row that
     * committed first).
     *
     * @return 1 when it was skipped, 0 when it is not the party's or no longer waits
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("UPDATE SongRequestEntity s SET s.decision = 'rejected', s.skippedAt = :now "
            + "WHERE s.id = :id AND s.partyCode = :partyCode AND s.decision = 'accepted'")
    int skip(@Param("id") Long id, @Param("partyCode") String partyCode, @Param("now") Instant now);

    /**
     * Takes a transaction-scoped PostgreSQL advisory lock on the party's guest requests: saving a request and adding a vote to a
     * waiting one take turns, so two guests who ask for the same song at the same moment make one row with two votes, not two
     * rows. Released when the transaction ends.
     *
     * @param key identifies the party's requests, see {@code SongRequestCommandService#lockKey}
     * @return always 1 (the select only exists to run the locking function)
     */
    @Query(value = "SELECT 1 FROM (SELECT pg_advisory_xact_lock(:key)) l", nativeQuery = true)
    int lockRequests(@Param("key") long key);

    /**
     * One more guest asked for this song — only while it still waits ({@code accepted}): a song that has just been played or
     * skipped is not counted.
     *
     * Clears the persistence context afterwards: the caller's copy of the row is then detached, so changing its count in memory
     * never writes the whole row back (it could put back a decision the DJ has just changed).
     *
     * @return 1 when the vote was added, 0 when the song no longer waits
     */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("UPDATE SongRequestEntity s SET s.votes = s.votes + 1 WHERE s.id = :id AND s.decision = 'accepted'")
    int addVote(@Param("id") Long id);

    /**
     * Another row of the same song joins this one ({@code DjService.join}): its votes, its tips and the count of its dedications are added —
     * only while this one still waits, as {@link #addVote} — and the DJ's own yes to the song goes with them (null: it had none).
     *
     * @return 1 when they were added, 0 when the song no longer waits
     */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("UPDATE SongRequestEntity s SET s.votes = s.votes + :votes, s.tips = s.tips + :tips, s.dedications = s.dedications + :dedications, "
            + "s.djAcceptedAt = COALESCE(:djAcceptedAt, s.djAcceptedAt) WHERE s.id = :id AND s.decision = 'accepted'")
    int joinWaiting(@Param("id") Long id, @Param("votes") int votes, @Param("tips") int tips, @Param("dedications") int dedications,
                    @Param("djAcceptedAt") Instant djAcceptedAt);

    /** The other versions guests asked for of a waiting song (V100), as {@code SongRequestCommandService.noteVersion} worked them out. */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("UPDATE SongRequestEntity s SET s.otherVersions = :versions WHERE s.id = :id")
    int setOtherVersions(@Param("id") Long id, @Param("versions") String versions);

    /**
     * A waiting song has at least as many votes as guests wished for it before the party (V92): raised to that number, never lowered
     * and never added to — the same wishes sent twice count once. Only while it still waits, as {@link #addVote}.
     *
     * @return 1 when the votes went up, 0 when it has as many already or no longer waits
     */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("UPDATE SongRequestEntity s SET s.votes = :votes WHERE s.id = :id AND s.decision = 'accepted' AND s.votes < :votes")
    int raiseVotes(@Param("id") Long id, @Param("votes") int votes);

    /**
     * What the event's wishes are compared with ({@code WishQueue}, V92), a row {@code [id, song name, votes, place]}: {@code WAITING}
     * — at most {@code queueLimit}; {@code OVER} — played or skipped since {@code from}, the evening's start, whenever it was asked for; {@code CLEARED} — a wish put into the queue
     * since then and cleared with it: one of the evening before is that evening's, whose summary it would leave with its votes. One
     * statement, so one snapshot: read apart, a song played between the two reads was in neither and came back to the queue.
     * {@code idx_party_decision_time} finds the party's rows.
     */
    @Query(value = "(SELECT id, song_name, votes, 'WAITING' FROM song_requests WHERE party_code = :partyCode AND decision = 'accepted'"
            + " ORDER BY requested_at LIMIT :queueLimit)"
            + " UNION ALL"
            + " (SELECT id, song_name, votes, CASE WHEN decision = 'played' OR skipped_at IS NOT NULL THEN 'OVER' ELSE 'CLEARED' END"
            + " FROM song_requests WHERE party_code = :partyCode AND (decision = 'played' AND played_at >= :from"
            + " OR decision = 'rejected' AND (skipped_at >= :from OR from_wishes AND cleared_at IS NOT NULL AND requested_at >= :from))"
            + " ORDER BY id DESC LIMIT :overLimit)", nativeQuery = true)
    List<Object[]> findForWishes(@Param("partyCode") String partyCode, @Param("from") Instant from,
                                 @Param("queueLimit") int queueLimit, @Param("overLimit") int overLimit);

    /**
     * A wish cleared with the queue waits again (V92): the same row, asked for {@code at}, with the votes it had or {@code votes},
     * whichever is more. Only while it is cleared.
     *
     * @return 1 when it waits again, 0 when it is gone or no longer cleared
     */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("UPDATE SongRequestEntity s SET s.decision = 'accepted', s.clearedAt = NULL, s.clearedByApp = false, s.requestedAt = :at, "
            + "s.votes = CASE WHEN s.votes < :votes THEN :votes ELSE s.votes END "
            + "WHERE s.id = :id AND s.decision = 'rejected' AND s.clearedAt IS NOT NULL AND s.skippedAt IS NULL")
    int takeBackCleared(@Param("id") Long id, @Param("votes") int votes, @Param("at") Instant at);

    /**
     * The wishes put into the queue as the new rows {@code ids} which the evening's summary keeps as cleared since {@code from} (the
     * queue cleared, then the history; V92): the kept ones go, else the summary counts the same guests' votes twice.
     * {@code idx_evening_song_party_time} finds them.
     */
    @Transactional
    @Modifying
    @Query(value = "DELETE FROM evening_song e USING song_requests s WHERE s.id IN (:ids) AND e.party_code = s.party_code"
            + " AND e.song_name = s.song_name AND e.requested_at >= :from AND e.from_wishes AND e.status = 'CLEARED'", nativeQuery = true)
    int forgetClearedWishes(@Param("ids") Collection<Long> ids, @Param("from") Instant from);

    /**
     * As {@link #forgetClearedWishes}, for the ones kept as played or skipped: they stay, the song did play, without the votes the new
     * rows bring again — what is left are the votes of tonight's guests.
     */
    @Transactional
    @Modifying
    @Query(value = "UPDATE evening_song e SET votes = GREATEST(e.votes - s.votes, 0) FROM song_requests s WHERE s.id IN (:ids)"
            + " AND e.party_code = s.party_code AND e.song_name = s.song_name AND e.requested_at >= :from AND e.from_wishes"
            + " AND e.status IN ('PLAYED', 'SKIPPED')", nativeQuery = true)
    int takeTheirVotesFromTheKept(@Param("ids") Collection<Long> ids, @Param("from") Instant from);

    /**
     * The AI judged a request for this song after all (V39): a request that went to the DJ unchecked, with the guest's own words, got
     * a vote from a request the AI accepted under the same name — it may be on the guests' list and the TV screen now, as the AI writes
     * it ({@code name}), like every checked song. Called under the party's requests' lock with {@link #addVote}.
     */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("UPDATE SongRequestEntity s SET s.checked = true, s.songName = :name WHERE s.id = :id")
    int markChecked(@Param("id") Long id, @Param("name") String name);

    /**
     * One dedication more on a song (V38): its count, which the queue's fingerprint reads. Atomic, as {@link #addVote}; called under
     * the party's requests' lock with the dedication's row ({@code SongRequestCommandService}).
     */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("UPDATE SongRequestEntity s SET s.dedications = s.dedications + 1 WHERE s.id = :id")
    int addDedication(@Param("id") Long id);

    /**
     * A guest's 👍 on a song in the list of the party page ({@code GuestVoteService}): one vote more, only for a song of this party
     * that still waits — the id comes from the guest, so the party is part of the condition — and that the AI checked: the guests'
     * list hides a song let through unchecked (V39), so a guessed id must not reach it either. Atomic, as {@link #addVote}: no lock
     * needed, a vote that meets the DJ's "played" either counts or finds the song gone.
     *
     * @return 1 when the vote was added, 0 when the song no longer waits (or is not this party's, or is unchecked)
     */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("UPDATE SongRequestEntity s SET s.votes = s.votes + 1 "
            + "WHERE s.id = :id AND s.partyCode = :partyCode AND s.decision = 'accepted' AND s.checked = true")
    int addGuestVote(@Param("id") Long id, @Param("partyCode") String partyCode);

    /**
     * A guest takes their 👍 back: one vote less, never below 1 — the guest who asked for the song first is not a 👍 to take back.
     *
     * @return 1 when a vote was taken back, 0 when the song no longer waits (or has one vote, or is not this party's)
     */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("UPDATE SongRequestEntity s SET s.votes = s.votes - 1 "
            + "WHERE s.id = :id AND s.partyCode = :partyCode AND s.decision = 'accepted' AND s.votes > 1")
    int removeGuestVote(@Param("id") Long id, @Param("partyCode") String partyCode);

    /**
     * The next number of a song at the party (V28): the party's count one up, in the same statement — a song that reaches the queue
     * gets it ({@code SongRequestCommandService}, under the party's advisory lock). The count is never lowered, so a number is never
     * given twice, also after "Wyczyść historię" deleted the songs that had the last ones.
     *
     * @return the number, from 1; null when the party has no settings row (a request is never saved for one — only a test does)
     */
    @Query(value = "UPDATE party_settings SET request_counter = request_counter + 1 WHERE party_code = :partyCode "
            + "RETURNING request_counter", nativeQuery = true)
    Integer nextRequestNumber(@Param("partyCode") String partyCode);

    /** The party's highest number so far — the next one without a settings row ({@link #nextRequestNumber}). */
    @Query(value = "SELECT COALESCE(MAX(request_number), 0) FROM song_requests WHERE party_code = :partyCode", nativeQuery = true)
    int maxRequestNumber(@Param("partyCode") String partyCode);

    /**
     * The DJ counts a tip for a song of their party (V28: a payment titled "#27" came in): one more, on a song with a number —
     * whatever its decision now (the DJ taps "💸" in the queue, the song may have played meanwhile in another window). One atomic
     * {@code UPDATE}; the party is part of the condition (the id comes from the DJ's form).
     *
     * @return 1 when it was counted, 0 when the song is not this party's or has no number
     */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("UPDATE SongRequestEntity s SET s.tips = s.tips + 1 "
            + "WHERE s.id = :id AND s.partyCode = :partyCode AND s.requestNumber IS NOT NULL")
    int addTip(@Param("id") Long id, @Param("partyCode") String partyCode);

    /**
     * The DJ takes back a tip counted by mistake: one less, never below 0.
     *
     * @return 1 when one was taken back, 0 when there was none (or the song is not this party's)
     */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("UPDATE SongRequestEntity s SET s.tips = s.tips - 1 WHERE s.id = :id AND s.partyCode = :partyCode AND s.tips > 0")
    int removeTip(@Param("id") Long id, @Param("partyCode") String partyCode);

    /**
     * The DJ clears the queue: every waiting (accepted) request of the party leaves it as rejected, with {@code clearedAt} set and
     * the AI's comment kept — it stays in the history's rejected requests, marked as cleared. One statement; a song that played
     * stays played.
     *
     * @return number of requests taken out of the queue
     */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("UPDATE SongRequestEntity s SET s.decision = 'rejected', s.clearedAt = :clearedAt "
            + "WHERE s.partyCode = :partyCode AND s.decision = 'accepted'")
    int rejectWaiting(@Param("partyCode") String partyCode, @Param("clearedAt") Instant clearedAt);

    /** The requests the app's cleanup took off one party's queue. */
    interface ClearedQueue {
        String getPartyCode();

        long getRequests();
    }

    /**
     * The app's own clearing of the queues ({@code QueueClearing}): every waiting request that came, or that the DJ put back, before
     * {@code cutoff}. They leave the queue as {@link #rejectWaiting} takes them — rejected, with {@code cleared_at} —, marked
     * {@code cleared_by_app}: the history does not name the DJ. One statement over every party, once a night: the waiting rows are few,
     * and the retention keeps the table to 30 days of requests.
     * <p>
     * Over every party's rows at once, it takes no party's lock ({@link #lockRequests}); a row someone is writing is skipped until the next
     * run instead. Waiting for it while holding others was a deadlock with a DJ's own write of several rows, which failed one of the two.
     * The rows are picked in a CTE for the reason at {@code PartySettingsRepository.applyDueSchedule}.
     *
     * @return how many were cleared at each party that had any
     */
    @Transactional
    @Query(value = "WITH old AS MATERIALIZED (SELECT id FROM song_requests"
            + "     WHERE decision = 'accepted' AND GREATEST(requested_at, restored_at) < :cutoff FOR UPDATE SKIP LOCKED),"
            + " cleared AS (UPDATE song_requests s SET decision = 'rejected', cleared_at = :clearedAt, cleared_by_app = true"
            + "     FROM old WHERE s.id = old.id RETURNING s.party_code)"
            + " SELECT party_code AS \"partyCode\", count(*) AS requests FROM cleared GROUP BY party_code", nativeQuery = true)
    List<ClearedQueue> clearWaitingSinceBefore(@Param("cutoff") Instant cutoff, @Param("clearedAt") Instant clearedAt);

    /**
     * "Zostaw na kolejną dobę": what the next night would take of the party's queue ({@link #clearWaitingSinceBefore} with this
     * {@code cutoff}) waits from {@code at} on, as if put back then. Under the party's requests' lock.
     *
     * @return how many stay
     */
    @Transactional
    @Modifying
    @Query(value = "UPDATE song_requests SET restored_at = :at WHERE party_code = :partyCode AND decision = 'accepted'"
            + " AND GREATEST(requested_at, restored_at) < :cutoff", nativeQuery = true)
    int keepWaiting(@Param("partyCode") String partyCode, @Param("cutoff") Instant cutoff, @Param("at") Instant at);

    /** What the app's cleanup cleared from {@code from} until {@code to}, the most wanted first, and how many there are in all. */
    @Query("SELECT s FROM SongRequestEntity s WHERE s.partyCode = :partyCode AND s.decision = 'rejected' AND s.clearedByApp = true"
            + " AND s.clearedAt >= :from AND s.clearedAt < :to ORDER BY s.votes DESC, s.requestedAt, s.id")
    Page<SongRequestEntity> findClearedByTheApp(@Param("partyCode") String partyCode, @Param("from") Instant from,
                                                @Param("to") Instant to, Pageable pageable);

    /** Each run of the app's cleanup that took something off the party's queue: when, and how many of them may still go back. */
    @Query("SELECT s.clearedAt AS clearedAt, COUNT(s) AS requests FROM SongRequestEntity s WHERE s.partyCode = :partyCode"
            + " AND s.decision = 'rejected' AND s.clearedByApp = true GROUP BY s.clearedAt")
    List<ClearedRun> countClearedByTheApp(@Param("partyCode") String partyCode);

    /** One run of the app's cleanup at one party ({@link #countClearedByTheApp}). */
    interface ClearedRun {
        Instant getClearedAt();

        long getRequests();
    }

    /** Puts the requests the app's cleanup cleared back into the queue, under the party's requests' lock ({@link #lockRequests}). */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("UPDATE SongRequestEntity s SET s.decision = 'accepted', s.clearedAt = NULL, s.clearedByApp = false, s.restoredAt = :at"
            + " WHERE s.id IN :ids AND s.decision = 'rejected' AND s.clearedByApp = true")
    int restoreCleared(@Param("ids") Collection<Long> ids, @Param("at") Instant at);

    /**
     * The DJ clears the history: the party's requests that played or were rejected are deleted, guests' words with them — what the
     * evening summary needs of them kept in {@code evening_song} by the same statement ({@link #KEEP_FOR_THE_SUMMARY}). Never a
     * waiting one, and never one the DJ skipped after {@code skippedAfter}: it keeps its song out of the queue
     * ({@link #findSkippedByTheDj}) and stays in the history until that ends. One statement over one party's rows — at most what
     * the retention keeps of it (30 days, ≤ 300 requests a day), found by {@code idx_party_decision_time}.
     *
     * @return number of deleted requests
     */
    @Transactional
    @Query(value = "WITH gone AS (DELETE FROM song_requests WHERE party_code = :partyCode AND decision IN ('played', 'rejected')"
            + " AND (skipped_at IS NULL OR skipped_at <= :skippedAfter) RETURNING *)" + KEEP_FOR_THE_SUMMARY
            + " SELECT COUNT(*) FROM gone", nativeQuery = true)
    int deleteHistory(@Param("partyCode") String partyCode, @Param("skippedAfter") Instant skippedAfter);

    /**
     * After "Wyczyść historię" (V28): the party's count of numbers goes back to the highest number still in use — 0 when no
     * numbered song is left (the queue empty), so the next song is #1 again; never a number a song still has. Run under the
     * party's advisory lock ({@code DjService.clearHistory}), as the numbers are given.
     */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = "UPDATE party_settings SET request_counter = (SELECT COALESCE(MAX(request_number), 0) FROM song_requests "
            + "WHERE party_code = :partyCode) WHERE party_code = :partyCode", nativeQuery = true)
    int resetRequestCounter(@Param("partyCode") String partyCode);

    /**
     * Deletes all song requests associated with a specific party.
     * Used during account deletion to comply with GDPR / Google API data deletion requirements. One {@code DELETE}: as a derived
     * query it read every row and deleted each on its own (a busy party: hundreds of statements; review 2026-10-14).
     *
     * @param partyCode The unique code of the party.
     * @return the number of requests deleted
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("DELETE FROM SongRequestEntity s WHERE s.partyCode = :partyCode")
    int deleteByPartyCode(@Param("partyCode") String partyCode);

    /**
     * Deletes at most {@code batchSize} song requests that were requested before {@code cutoff} — the retention purge
     * ({@code SongRequestRetentionService}); any decision, played or not — what the evening summary needs of them kept in
     * {@code evening_song} by the same statement ({@link #KEEP_FOR_THE_SUMMARY}). A request without a {@code requested_at} has no age
     * and is left alone. Bounded on purpose: the caller repeats it until a batch comes back short, so that a first run over
     * a long backlog is many short transactions (short locks) and not one huge DELETE. Each call is its own transaction.
     *
     * @return number of deleted rows (less than {@code batchSize} when nothing older is left)
     */
    @Transactional
    @Query(value = "WITH gone AS (DELETE FROM song_requests WHERE id IN "
            + "(SELECT id FROM song_requests WHERE requested_at < :cutoff LIMIT :batchSize) RETURNING *)" + KEEP_FOR_THE_SUMMARY
            + " SELECT COUNT(*) FROM gone", nativeQuery = true)
    int deleteRequestedBefore(@Param("cutoff") Instant cutoff, @Param("batchSize") int batchSize);
}
