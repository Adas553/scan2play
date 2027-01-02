package com.scan2play.entity;

import com.scan2play.util.SongNames;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.DynamicUpdate;

import java.time.Instant;
import java.util.List;

/**
 * A guest's song request.
 * <p>
 * {@link DynamicUpdate}: an UPDATE writes only the columns that changed. The DJ's actions read a row, change its decision and save
 * it, while a guest's vote ({@code SongRequestRepository.addVote}) may commit in between — writing the whole row back would put
 * the votes as they were read and lose that vote ({@code SongRequestVotesIT}).
 */
@Entity
@DynamicUpdate
@Table(name = "song_requests", indexes = {
    @Index(name = "idx_party_decision_time", columnList = "partyCode, decision, requestedAt DESC")
})
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class SongRequestEntity {

    /**
     * How long a request is kept, counted from {@link #requestedAt}: a request older than this many days is deleted
     * (nightly, see {@code SongRequestRetentionService}); the privacy pages say the same.
     */
    public static final int MAX_AGE_DAYS = 30;

    private static final int DJ_COMMENT_MAX = 500;
    private static final int SONG_NAME_MAX = 255;
    private static final int TRACK_URL_MAX = 500;
    private static final int GUEST_TEXT_MAX = 150;
    private static final int OTHER_VERSIONS_MAX = 800;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 5)
    private String partyCode;

    private String songName;

    /**
     * What the guest typed, as typed (one line, at most 150 characters — what the AI is given; V14), so that the DJ can check the
     * song the AI made of it. {@code null} for requests from before V14.
     */
    @Column(length = GUEST_TEXT_MAX)
    private String guestText;

    /**
     * How many guests asked for this song (V15): a request for a song that already waits in the queue adds a vote here instead of
     * a row of its own ({@code SongRequestCommandService}). 1 for a new request.
     */
    @Column(nullable = false)
    @Builder.Default
    private int votes = 1;

    /**
     * The song's number at its party (V28): "#27" — the guests see it beside the song and write it in the title of a tip, the DJ
     * finds the song by it. Given to a request that reaches the queue, from the party's own count (never used twice, also after
     * "Wyczyść historię"); a vote on a waiting song keeps that song's number. {@code null} for a request the AI rejected.
     */
    private Integer requestNumber;

    /**
     * How many tips the DJ counted for this song (V28): the DJ sees a payment titled "#27" in their bank and taps "💸" at the song.
     * Scan2Play never sees the money. Changed only by one atomic {@code UPDATE} ({@code SongRequestRepository.addTip}).
     */
    @Column(nullable = false)
    @Builder.Default
    private int tips = 0;

    /**
     * How many guests' dedications the song has (V38, {@code SongRequestDedicationEntity}): the queue shows the newest few and
     * "+N", and its fingerprint counts this, so a dedication added without a vote reaches the DJ's open panel. A request the AI rejected
     * keeps its guest's one too, for when the DJ takes it. Changed only by one atomic {@code UPDATE} ({@code SongRequestRepository.addDedication}).
     */
    @Column(nullable = false)
    @Builder.Default
    private int dedications = 0;

    /**
     * Whether the AI judged the request (V39): false when it could not be asked and the request went to the DJ with the guest's own
     * words. The guests' list and the TV screen leave such a request out ({@code GuestQueueService}) — only the guest who sent it and
     * the DJ see it — until a request for the same song that the AI judged counts on it ({@code SongRequestRepository.addVote}).
     */
    @Column(nullable = false)
    @Builder.Default
    private boolean checked = true;

    /**
     * Whether the DJ or the staff added the song in the panel (V44, {@code SongRequestCommandService.addByTheDj}): a guest asked
     * at the booth. No guest's words, no AI's verdict; the queue and the history mark it, the evening summary counts it apart.
     */
    @Column(nullable = false)
    @Builder.Default
    private boolean addedByDj = false;

    /** Whether a guest sent it at the venue's kiosk (V56, {@code /k/{token}}): the queue marks it. */
    @Column(nullable = false)
    @Builder.Default
    private boolean viaKiosk = false;

    /**
     * Whether it came from the wishes of the evening's event (V92, {@code SongRequestCommandService.addWishes}); always with
     * {@link #addedByDj}. Its votes are the guests' from the first one — unlike those of a song the DJ typed.
     */
    @Column(nullable = false)
    @Builder.Default
    private boolean fromWishes = false;

    private String style;
    private String decision;

    @Column(length = DJ_COMMENT_MAX)
    private String djComment;

    private Instant requestedAt;

    @Column(length = TRACK_URL_MAX)
    private String trackUrl;

    /**
     * When the request became "played" (V6); {@code null} until then, for rejected requests, and for requests that
     * were played before V6 (the history then falls back to {@link #requestedAt}).
     */
    private Instant playedAt;

    /**
     * When the DJ skipped the request ("Pomiń", V20); {@code null} for every other request (one cleared with the whole queue too)
     * and once the DJ put it back. The same song stays out of the queue for a while from then ({@code SongRequestCommandService}).
     */
    private Instant skippedAt;

    /**
     * When the request was cleared from the queue: by the DJ with the whole of it ("Wyczyść kolejkę", V25), or by the app's own cleanup
     * ({@link #clearedByApp}); {@code null} for every other request. The AI's comment stays, the history says it was cleared. Unlike a
     * skip, it keeps no song out of the queue; "↩ Przywróć" only when the app cleared it.
     */
    private Instant clearedAt;

    /** Whether the app's cleanup cleared it (V98, {@code SongRequestRetentionService.clearOldWaitingRequests}), not the DJ. */
    @Column(nullable = false)
    private boolean clearedByApp;

    /**
     * When the DJ put the request back into the queue (V99, {@code DjService.restoreSong}) or kept it there for another day
     * ({@code DjService.keepWaiting}); {@code null}: never. To the nightly cleanup it is as good as a new request ({@link #waitsSince()}).
     */
    private Instant restoredAt;

    /**
     * When the DJ took it into the queue though the AI had rejected it ("✓ Przyjmij", V102); {@code null}: never. Stays on the row once the
     * song has played or the night has cleared it: for a few days the AI does not refuse the same song again
     * ({@code SongEvaluationService.DJ_ACCEPTED_REMEMBERED}).
     */
    private Instant djAcceptedAt;

    /**
     * The other versions guests asked for (V100): a request for the remix of a waiting song is a vote on it, and the DJ reads which one was
     * meant. One song's name a line ({@link #otherVersionNames()}), of which the panel shows the version ({@code LibraryKey.versionOf}); a name
     * may be a guest's own words, so only the DJ's panel shows it.
     */
    @Column(length = OTHER_VERSIONS_MAX)
    private String otherVersions;

    /** Why the AI rejected it (V62): the song played lately, or against the vibe; {@code null} for every other request. */
    @Enumerated(EnumType.STRING)
    @Column(length = 16)
    private com.scan2play.model.RejectReason rejectReason;

    /** Since when it waits in the queue: when it came, or when the DJ put it back or kept it; {@code null} for a request without a time. */
    public Instant waitsSince() {
        return restoredAt == null || requestedAt != null && requestedAt.isAfter(restoredAt) ? requestedAt : restoredAt;
    }

    /** The names in {@link #otherVersions}, the first asked for first. */
    public List<String> otherVersionNames() {
        return otherVersions == null ? List.of() : otherVersions.lines().toList();
    }

    /** Whether the AI's song has none of the guest's words in it: the queue marks it "⚠ Sprawdź" ({@code SongNames.sharesNoWord}). */
    public boolean needsCheck() {
        return SongNames.sharesNoWord(guestText, songName);
    }

    /**
     * Defensive truncation of all free-text fields before persist/update.
     * Prevents DataIntegrityViolationException from AI-generated content
     * that may exceed column limits.
     */
    @PrePersist
    @PreUpdate
    void truncateFields() {
        songName = truncate(songName, SONG_NAME_MAX);
        djComment = truncate(djComment, DJ_COMMENT_MAX);
        trackUrl = truncate(trackUrl, TRACK_URL_MAX);
        guestText = truncate(guestText, GUEST_TEXT_MAX);
        otherVersions = truncate(otherVersions, OTHER_VERSIONS_MAX);
    }

    /** A song's name as its column takes it, for an update that does not go through {@link #truncateFields()}. */
    public static String fittingName(String songName) {
        return truncate(songName, SONG_NAME_MAX);
    }

    private static String truncate(String value, int maxLength) {
        return (value != null && value.length() > maxLength)
                ? value.substring(0, maxLength)
                : value;
    }
}
