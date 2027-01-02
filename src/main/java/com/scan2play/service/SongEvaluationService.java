package com.scan2play.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.genai.Client;
import com.google.genai.types.GenerateContentConfig;
import com.google.genai.types.ThinkingConfig;
import com.google.genai.types.ThinkingLevel;
import com.google.genai.types.GenerateContentResponse;
import com.google.genai.types.Schema;
import com.google.genai.types.Type;
import com.scan2play.entity.PartySettingsEntity;
import com.scan2play.entity.SongRequestDedicationEntity;
import com.scan2play.entity.SongRequestEntity;
import com.scan2play.model.CommentStyle;
import com.scan2play.model.DjResponse;
import com.scan2play.model.RefusalReason;
import com.scan2play.model.PlanFeature;
import com.scan2play.model.RejectReason;
import com.scan2play.repository.SongRequestRepository;
import com.scan2play.util.SongNames;
import com.scan2play.util.Texts;
import com.scan2play.util.Times;
import com.scan2play.util.YouTubeSearchLinks;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

import static com.scan2play.service.DjService.DECISION_ACCEPTED;
import static com.scan2play.service.DjService.DECISION_REJECTED;

/**
 * Handles the full AI-powered song evaluation pipeline:
 * <ol>
 *     <li>Asks Google Gemini to evaluate the song request against the party vibe.</li>
 *     <li>Gives an accepted song its "🔍 Podejrzyj" link (YouTube's search results — no API).</li>
 *     <li>Persists the evaluation result.</li>
 * </ol>
 *
 * Extracted from {@link DjService} to keep each service focused on a single responsibility.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class SongEvaluationService {

    /** The longest guest's text that reaches the prompt ({@link #forPrompt}). */
    static final int GUEST_TEXT_MAX = 150;

    /**
     * The shape of the AI's answer ({@link DjResponse}), given to Gemini with the request: JSON mode alone promises valid JSON, not
     * its fields — Gemini could add one, leave the decision out or write "Accepted". The schema makes every field required and
     * names the only words a decision and a kind of request may be. The reading of the answer stays defensive anyway
     * ({@link #withKnownDecision}, unknown fields ignored by {@code DjResponse}).
     */
    static final Schema ANSWER_SCHEMA = Schema.builder()
            .type(Type.Known.OBJECT)
            .properties(Map.of(
                    "decision", Schema.builder().type(Type.Known.STRING).enum_(DECISION_ACCEPTED, DECISION_REJECTED).build(),
                    "comment", Schema.builder().type(Type.Known.STRING).build(),
                    "songName", Schema.builder().type(Type.Known.STRING).build(),
                    "requestKind", Schema.builder().type(Type.Known.STRING)
                            .enum_(DjResponse.KIND_TITLE, DjResponse.KIND_ARTIST, DjResponse.KIND_LYRICS, DjResponse.KIND_MOOD)
                            .build()))
            .required("decision", "comment", "songName", "requestKind")
            // the song first, the verdict and the comment last: the model works out which song it is before it judges it (the
            // prompt's steps, 2026-10-07 — the verdict first let it judge a song it had not named yet)
            .propertyOrdering("songName", "requestKind", "decision", "comment")
            .build();

    /**
     * The answer's shape for a request with a dedication (V38): the same, and {@code dedicationOk} required — whether the dedication
     * may go to the DJ. A request without one is asked with {@link #ANSWER_SCHEMA}, as before V38.
     */
    static final Schema ANSWER_WITH_DEDICATION_SCHEMA = Schema.builder()
            .type(Type.Known.OBJECT)
            .properties(Map.of(
                    "decision", Schema.builder().type(Type.Known.STRING).enum_(DECISION_ACCEPTED, DECISION_REJECTED).build(),
                    "comment", Schema.builder().type(Type.Known.STRING).build(),
                    "songName", Schema.builder().type(Type.Known.STRING).build(),
                    "requestKind", Schema.builder().type(Type.Known.STRING)
                            .enum_(DjResponse.KIND_TITLE, DjResponse.KIND_ARTIST, DjResponse.KIND_LYRICS, DjResponse.KIND_MOOD)
                            .build(),
                    "dedicationOk", Schema.builder().type(Type.Known.BOOLEAN).build()))
            .required("decision", "comment", "songName", "requestKind", "dedicationOk")
            .propertyOrdering("songName", "requestKind", "decision", "comment", "dedicationOk")
            .build();

    @Value("${google.ai.model-name}")
    private String modelName;

    /**
     * How many tokens the model may think before it answers a guest's request ({@code google.ai.thinking-budget}): working out
     * which song a line of lyrics comes from needs a little, and every thinking token is paid as output and adds to the guest's
     * wait (the call times out after 15 s, {@code GeminiConfig}). 0 = no thinking, -1 = the model decides.
     */
    @Value("${google.ai.thinking-budget:1024}")
    private int thinkingBudget;

    /**
     * How much a Gemini 3 model thinks ({@code google.ai.thinking-level}: minimal / low / medium / high): those models take a level
     * instead of a budget of tokens ({@link #thinkingConfig}).
     */
    @Value("${google.ai.thinking-level:low}")
    private String thinkingLevel;

    /** Config for AI evaluation requests — default temperature allows creative DJ comments; built in {@link #init()}. */
    private GenerateContentConfig aiJsonConfig;
    /** The same for a request with a dedication: {@link #ANSWER_WITH_DEDICATION_SCHEMA}. */
    private GenerateContentConfig aiJsonDedicationConfig;

    private final Client client;
    private final ObjectMapper objectMapper;
    private final SongRequestRepository songRequestRepository;
    private final PartySettingsQueryService partySettingsQueryService;
    private final MessageSource messageSource;
    private final PromptBuilder promptBuilder;
    private final SongRequestCommandService songRequestCommandService;
    private final AiHealthMonitor aiHealthMonitor;
    private final PushNotificationService pushNotificationService;
    private final PartyStaffService partyStaffService;
    private final PlanService planService;
    /** The requests refused before the AI judged a song, counted for the evening summary (V63). */
    private final EveningRefusals eveningRefusals;
    /** The Free plan's AI checks an evening: past it a request goes to the DJ unchecked. */
    private final FreeAiLimit freeAiLimit;
    /** The night's set (V83): "Już leciało o 21:30". */
    private final DeckSetService deckSetService;
    /** Tonight's event: its hosts' lists and the DJ's ★ work beside the party's list ({@link EveningLists}). */
    private final EventPlanService eventPlanService;

    /** The answer's configs: the model, its thinking, the schema (with the dedication's field or without). */
    @PostConstruct
    public void init() {
        this.aiJsonConfig = GenerateContentConfig.builder()
                .responseMimeType("application/json")
                .responseSchema(ANSWER_SCHEMA)
                .thinkingConfig(thinkingConfig(modelName, thinkingBudget, thinkingLevel))
                .build();
        this.aiJsonDedicationConfig = aiJsonConfig.toBuilder().responseSchema(ANSWER_WITH_DEDICATION_SCHEMA).build();
    }

    /**
     * How much the model thinks: a Gemini 2.x model by a budget of tokens, a later one (Gemini 3, 3.5…) by a level — those take
     * a level, and Google's documentation no longer gives them a budget. An unknown level is a start-up error, not a silent
     * default.
     */
    static ThinkingConfig thinkingConfig(String model, int budget, String level) {
        if (model == null || model.startsWith("gemini-2")) {
            return ThinkingConfig.builder().thinkingBudget(budget).build();
        }
        return ThinkingConfig.builder()
                .thinkingLevel(new ThinkingLevel(ThinkingLevel.Known.valueOf(level.strip().toUpperCase(Locale.ROOT))))
                .build();
    }

    /**
     * Core evaluation pipeline: AI evaluation → the song's link → save.
     *
     * @param partyCode The unique code of the party.
     * @param guestText What the guest typed: a title, an artist or a line of the lyrics; cut to one short line before the AI sees
     *                  it ({@link #forPrompt}).
     * @param style     The party's vibe the AI judges the request against.
     * @return Complete AI response (decision + comment). A request the AI reads as a mood is <b>not saved</b> — the
     *         response says so ({@link DjResponse#isMood()}) and the caller asks the guest for a song.
     */
    public DjResponse evaluateAndSaveSong(String partyCode, String guestText, String style) {
        return evaluateAndSaveSong(partyCode, guestText, style, Set.of());
    }

    /**
     * The same, for a guest whose earlier requests at the party are known: an accepted song that already waits in the queue is
     * counted as one more vote on it ({@link SongRequestCommandService}), unless it is one of {@code guestsOwnIds}.
     */
    public DjResponse evaluateAndSaveSong(String partyCode, String guestText, String style, Set<Long> guestsOwnIds) {
        return evaluateAndSaveSong(partyCode, guestText, style, guestsOwnIds, null);
    }

    /**
     * The same, with the guest's dedication (V38; null or blank: none): one line of at most
     * {@value SongRequestDedicationEntity#TEXT_MAX} characters, checked by the AI in the same call. It goes to the DJ with the song —
     * unchecked when the AI could not be asked —, unless the AI found it offensive; the answer says which
     * ({@link DjResponse#dedicationOk()}). With a song the AI rejected it is kept for when the DJ takes the song, and the answer says nothing
     * of it. A request without one is asked exactly as before V38.
     */
    public DjResponse evaluateAndSaveSong(String partyCode, String guestText, String style, Set<Long> guestsOwnIds,
                                          String dedication) {
        return evaluateAndSaveSong(partyCode, guestText, style, guestsOwnIds, dedication, false);
    }

    /** The same, from the venue's kiosk ({@code viaKiosk}, V56): a new request is marked so, the DJ's queue shows it. */
    public DjResponse evaluateAndSaveSong(String partyCode, String guestText, String style, Set<Long> guestsOwnIds,
                                          String dedication, boolean viaKiosk) {
        return evaluateAndSaveSong(partyCode, guestText, style, guestsOwnIds, dedication, viaKiosk, false);
    }

    /**
     * The same, for a request the guest picked from the suggestions ({@code picked}: {@code guestText} is a song of the catalogue, "Artist –
     * Title"): when the AI names a song of another title, the guest's pick stays ({@link #anotherTitle}).
     */
    public DjResponse evaluateAndSaveSong(String partyCode, String guestText, String style, Set<Long> guestsOwnIds,
                                          String dedication, boolean viaKiosk, boolean picked) {
        String songName = forPrompt(guestText);
        String dedicationText = asDedication(dedication);
        log.info("Party [{}]: Evaluating request: '{}' with style: '{}'", partyCode, songName, style);

        // as the organiser's plan lets it work (V35): without Pro no hosts' lists, the classic comments, the default repeats' window
        PartySettingsEntity settings = planService.asPlanned(partySettingsQueryService.getSettings(partyCode));

        // Capture locale in the main thread (where LocaleContextHolder is available)
        Locale locale = LocaleContextHolder.getLocale();

        // The hosts asked not to play it (V29) and the guest named it: refused before the AI is asked — nothing to judge
        EveningLists lists = EveningLists.of(settings, planService.allows(settings, PlanFeature.WISHES)
                ? eventPlanService.tonight(partyCode, Instant.now()) : Optional.empty());
        if (lists.blocks(songName)) {
            return blockedByTheHosts(partyCode, songName, DjResponse.KIND_TITLE, locale);
        }

        // "Już leciało o 21:30" (V83): one of the DJ's last "Bez powtórek z ostatnich N" of tonight's set, by the guest's own words
        // ("Wilki - Baśka") — said at once, before the AI is asked and paid for
        Optional<DjResponse> repeat = alreadyPlayed(partyCode, songName, settings, locale);
        if (repeat.isPresent()) {
            return repeat.get();
        }

        List<String> recentlyPlayed = recentlyPlayed(partyCode, settings);
        String recentSongs = recentSongsContext(recentlyPlayed, settings.getDuplicateCheckWindow());

        // 1. External API Call: AI Evaluation (prompt language matches guest's locale)
        // the demo party (DemoParty) asks no AI: a ready verdict — no Gemini call to pay for, and no free AI for anyone
        // past the Free plan's AI checks of the evening (FreeAiLimit) no call: the request reaches the DJ unchecked, the party goes on
        boolean demo = DemoParty.isDemo(partyCode);
        boolean beyondTheFreeLimit = !demo && !freeAiLimit.tryAcquire(settings);
        DjResponse aiResponse = demo ? demoAnswer(songName, dedicationText, locale)
                : beyondTheFreeLimit ? beyondTheFreeLimit(partyCode, songName, locale)
                : evaluateWithAi(songName, style, recentSongs, settings.getVibeNote(), settings.getCommentStyle(), dedicationText, locale);
        if (demo) {
            log.info("Party [{}]: the demo's ready answer, no AI", partyCode);
        } else if (beyondTheFreeLimit) {
            // not an outage: the AI's health is not touched — recordAnswered would clear an outage that goes on
        } else if (aiResponse == null) {
            aiHealthMonitor.recordUnchecked();
            freeAiLimit.giveBack(settings);   // the AI judged nothing: not one of the Free plan's checks
            aiResponse = withoutTheAi(partyCode, songName, locale);
        } else {
            aiHealthMonitor.recordAnswered();
        }
        // unchecked (the AI down, or past the Free plan's checks): the DJ's rule of no repeats still holds where the code can tell it —
        // the guest named a song played lately — refused as the AI would refuse it, the guest asked for another one
        if (aiResponse.isUnchecked() && playedLately(songName, recentlyPlayed)) {
            log.info("Party [{}]: '{}' unchecked, but it played lately — refused", partyCode, songName);
            aiResponse = new DjResponse(DECISION_REJECTED, messageSource.getMessage("guest.played_lately", null, locale), songName,
                    DjResponse.KIND_REPEAT);
        }
        if (aiResponse.isMood()) {
            log.info("Party [{}]: '{}' reads as a mood, not a song — not saved", partyCode, songName);
            eveningRefusals.count(partyCode, RefusalReason.NOT_A_SONG);
            return aiResponse;
        }
        // the song the AI worked out from a line of the lyrics or an artist may be one the hosts asked not to play. Asked before the guest's
        // pick takes its place: "picked" is the word of the guest's browser, and would let any song of the list in under other words
        if (lists.blocks(aiResponse.songName())) {
            return blockedByTheHosts(partyCode, aiResponse.songName(), aiResponse.requestKind(), locale);
        }
        // the guest picked a song that exists: another one in its place is the AI's mistake. The name is then the guest's words, which the
        // AI did not write: unchecked, so the other guests' phones and the TV do not show it
        boolean keptAsPicked = picked && anotherTitle(songName, aiResponse.songName());
        if (keptAsPicked) {
            log.info("Party [{}]: '{}' picked from the suggestions, the AI named '{}' — the guest's pick stays", partyCode, songName,
                    aiResponse.songName());
            // …and its comment is about that other song: a plain sentence in its place
            String plainly = DECISION_ACCEPTED.equals(aiResponse.decision()) ? "ai.limit.to_dj" : "ai.rejected.plainly";
            aiResponse = aiResponse.withSongName(SongNames.tidy(asTyped(guestText)))
                    .withVerdict(aiResponse.decision(), messageSource.getMessage(plainly, null, locale));
        }
        aiResponse = withTheHostsWish(partyCode, aiResponse, lists, recentlyPlayed, locale);
        aiResponse = withTheDjsYes(partyCode, aiResponse, recentlyPlayed, locale);
        // the song the AI worked out ("baśka wilki", a line of the lyrics) may be one of the set too: the guest is told the truth
        if (DECISION_ACCEPTED.equalsIgnoreCase(aiResponse.decision()) && !SongNames.same(aiResponse.songName(), songName)) {
            repeat = alreadyPlayed(partyCode, aiResponse.songName(), settings, locale);
            if (repeat.isPresent()) {
                return repeat.get();
            }
        }

        // 2. The "🔍 Podejrzyj" link of an accepted song: YouTube's search results (a page the DJ's browser opens, no API)
        String trackUrl = DECISION_ACCEPTED.equalsIgnoreCase(aiResponse.decision())
                ? YouTubeSearchLinks.forQuery(searchQueryFor(aiResponse, songName))
                : null;

        // the dedication: the AI's word on it, or unchecked when the AI could not be asked
        boolean dedicationLetThrough = dedicationText != null
                && (aiResponse.isUnchecked() || Boolean.TRUE.equals(aiResponse.dedicationOk()));
        SongRequestCommandService.Dedication toSave = dedicationLetThrough
                ? new SongRequestCommandService.Dedication(dedicationText, !aiResponse.isUnchecked())
                : null;

        // 3. Database Operations: a new row, or one more vote on the same song waiting in the queue
        RejectReason rejectReason = rejectReason(aiResponse, recentlyPlayed);
        SongRequestCommandService.Saved saved = saveSongRequest(partyCode, aiResponse, asTyped(guestText), style, trackUrl, guestsOwnIds,
                toSave, viaKiosk, rejectReason, !aiResponse.isUnchecked() && !keptAsPicked);
        // one line a judged request, to see afterwards what the AI rejects and how it names the songs; search the log for "verdict="
        log.info("Party [{}]: verdict={} kind={} reason={} outcome={} id={} number={} votes={} asked='{}' song='{}'", partyCode,
                aiResponse.decision(), aiResponse.requestKind(), rejectReason, saved.outcome(), saved.request().getId(),
                saved.request().getRequestNumber(), saved.request().getVotes(), songName, aiResponse.songName());
        if (saved.outcome() == SongRequestCommandService.Outcome.SKIPPED_BY_DJ) {
            // The DJ skipped this song lately (usually: they do not have it): nothing saved, the guest is told to pick another one
            eveningRefusals.count(partyCode, RefusalReason.SKIPPED_BY_DJ);
            return new DjResponse(DECISION_REJECTED, messageSource.getMessage("guest.skipped_by_dj", null, locale),
                    saved.request().getSongName(), aiResponse.requestKind());
        }
        SongRequestEntity savedRequest = saved.request();
        if (saved.outcome() == SongRequestCommandService.Outcome.NEW && DECISION_ACCEPTED.equals(savedRequest.getDecision())) {
            // A new song on the DJ's list (a vote on a waiting one is not news): the devices that asked for it get a notification —
            // the owner's and the staff's (V30)
            pushNotificationService.notifyNewRequest(settings.getOwnerId(), partyCode, savedRequest.getSongName());
            for (String member : partyStaffService.memberIds(partyCode)) {
                pushNotificationService.notifyNewRequest(member, partyCode, savedRequest.getSongName());
            }
        }
        if (DECISION_ACCEPTED.equals(savedRequest.getDecision()) && !DECISION_ACCEPTED.equalsIgnoreCase(aiResponse.decision())) {
            // The AI rejected this time a song the party took already and that still waits: the guest hears the verdict it was taken with
            log.info("Party [{}]: '{}' rejected this time, but it waits in the queue — counted on it", partyCode, savedRequest.getSongName());
            aiResponse = aiResponse.withVerdict(savedRequest.getDecision(), savedRequest.getDjComment());
        }

        // what the guest hears of the dedication: it went to the DJ, or the AI kept it out of a song that went; else nothing
        boolean inTheQueue = DECISION_ACCEPTED.equals(savedRequest.getDecision());
        Boolean dedicationOk = saved.dedicationAdded() && inTheQueue ? Boolean.TRUE
                : dedicationText != null && !dedicationLetThrough && inTheQueue ? Boolean.FALSE : null;
        if (dedicationText != null) {
            log.info("Party [{}]: a dedication ({} characters) {}", partyCode, dedicationText.length(),
                    saved.dedicationAdded() ? inTheQueue ? "went to the DJ" : "kept with the rejected song" : dedicationOk == Boolean.FALSE ? "refused by the AI" : "not saved");
        }
        return aiResponse.savedAs(savedRequest.getId(), savedRequest.getRequestNumber(), savedRequest.getSongName(),
                savedRequest.getVotes(), saved.outcome() == SongRequestCommandService.Outcome.ALREADY_YOURS).withDedication(dedicationOk);
    }

    /**
     * What song the guest's words are, asked for a wish before a party ({@link WishCheck}): the question of the party's requests with
     * nothing of tonight in it — any genre, no DJ's notes, no played songs —, so that every song passes and only what is no song (an
     * insult, a joke, a mood) is refused. Nothing is saved. Null when the AI could not be asked.
     */
    DjResponse askWhatSong(String guestText, Locale locale) {
        return evaluateWithAi(forPrompt(guestText), null, null, null, CommentStyle.CLASSIC, null, locale);
    }

    /** The guest's dedication as it is kept and given to the AI: one line, at most 100 characters; null for none. */
    public static String asDedication(String dedication) {
        String line = Texts.oneLine(dedication, SongRequestDedicationEntity.TEXT_MAX);
        return line.isEmpty() ? null : line;
    }

    // ---- Private helpers ----

    /**
     * "Już leciało o 21:30": the song among the party's last {@code duplicateCheckWindow} of tonight's set ({@link DeckSetService},
     * the same "Bez powtórek z ostatnich N" the AI keeps for the played requests; 0 — repeats allowed — never). Not saved, counted for
     * the summary as the other refusals before the AI. None for the demo party (no set).
     */
    private Optional<DjResponse> alreadyPlayed(String partyCode, String songName, PartySettingsEntity settings, Locale locale) {
        if (DemoParty.isDemo(partyCode)) {
            return Optional.empty();
        }
        return deckSetService.playedLately(partyCode, songName, settings.getDuplicateCheckWindow(), Instant.now()).map(at -> {
            log.info("Party [{}]: '{}' played at {} tonight — refused before the AI", partyCode, songName, at);
            eveningRefusals.count(partyCode, RefusalReason.ALREADY_PLAYED);
            return new DjResponse(DECISION_REJECTED, messageSource.getMessage("guest.already_played",
                    new Object[]{Times.clock(at)}, locale), songName, DjResponse.KIND_REPEAT);
        });
    }

    /**
     * A request for a song on the hosts' "nie grać" list (V29): not saved, the guest is asked for another one — the way a song the
     * DJ skipped is refused. The DJ does not see it: the hosts decided.
     */
    private DjResponse blockedByTheHosts(String partyCode, String songName, String requestKind, Locale locale) {
        log.info("Party [{}]: '{}' is on the hosts' do-not-play list — refused", partyCode, songName);
        eveningRefusals.count(partyCode, RefusalReason.HOSTS_BLOCKED);
        return new DjResponse(DECISION_REJECTED, messageSource.getMessage("guest.host_blocked", null, locale), songName,
                requestKind);
    }

    /**
     * The AI's verdict, unless it rejected a song on the hosts' "koniecznie zagrać" list (V29) or one the DJ picked ★ for tonight: they
     * want it whatever the vibe, so it goes to the DJ — marked in the queue — with a comment that says why. Not when the song played
     * lately (the duplicate rule the DJ set still holds): then the AI's refusal stands.
     */
    DjResponse withTheHostsWish(String partyCode, DjResponse aiResponse, EveningLists lists, List<String> recentlyPlayed,
                                Locale locale) {
        boolean wanted = lists.wants(aiResponse.songName());
        if (DECISION_ACCEPTED.equals(aiResponse.decision()) || !wanted && !lists.picks(aiResponse.songName())
                || recentlyPlayed.stream().anyMatch(played -> SongNames.same(played, aiResponse.songName()))) {
            return aiResponse;
        }
        log.info("Party [{}]: '{}' rejected by the AI, but the {} it — accepted", partyCode, aiResponse.songName(),
                wanted ? "hosts want" : "DJ picked");
        return aiResponse.withVerdict(DECISION_ACCEPTED,
                messageSource.getMessage(wanted ? "guest.host_wanted" : "guest.dj_picked", null, locale));
    }

    /**
     * How long the DJ's "✓ Przyjmij" holds for a song: longer than songs are collected before a party, shorter than the gap to the next
     * week's one, which is another crowd under the same code.
     */
    static final Duration DJ_ACCEPTED_REMEMBERED = Duration.ofDays(5);

    /** The most of the songs the DJ took that a rejected one is compared with (a bounded read). */
    private static final int DJ_ACCEPTED_READ = 200;

    /**
     * The AI's verdict, unless it rejected a song the DJ took lately though it had been rejected ("✓ Przyjmij", V102): the DJ has decided,
     * and the next guest who asks for it after it played, or after the night cleared it, must not be refused. As {@link #withTheHostsWish},
     * not when the song played lately — the DJ's rule of no repeats stands. Nor when the DJ skipped the song since: the later word counts.
     */
    DjResponse withTheDjsYes(String partyCode, DjResponse aiResponse, List<String> recentlyPlayed, Locale locale) {
        String song = aiResponse.songName();
        if (DECISION_ACCEPTED.equals(aiResponse.decision()) || playedLately(song, recentlyPlayed)) {
            return aiResponse;
        }
        // the latest first, so this is the DJ's last yes to the song
        Optional<SongRequestEntity> taken = SongRequestCommandService.sameSong(songRequestRepository.findAcceptedByTheDj(partyCode,
                Instant.now().minus(DJ_ACCEPTED_REMEMBERED), PageRequest.of(0, DJ_ACCEPTED_READ)), song);
        if (taken.isEmpty() || SongRequestCommandService.sameSong(songRequestRepository.findSkippedByTheDj(partyCode,
                taken.get().getDjAcceptedAt(), PageRequest.of(0, SongRequestCommandService.SKIPS_READ)), song).isPresent()) {
            return aiResponse;
        }
        log.info("Party [{}]: '{}' rejected by the AI, but the DJ took it before — accepted", partyCode, aiResponse.songName());
        return aiResponse.withVerdict(DECISION_ACCEPTED, messageSource.getMessage("guest.dj_took", null, locale));
    }

    /**
     * The names of the party's recently PLAYED songs — the ones the AI must not accept again; none when the DJ's duplicate window is
     * 0. A song that still waits is not on the list — a request for it becomes one more vote on it ({@link SongRequestCommandService}).
     * Only tonight's ({@link DeckSetService#TONIGHT}, as "Już leciało"): the party's earlier events do not count,
     * nor does one of the same day before "Zacznij nową imprezę".
     */
    private List<String> recentlyPlayed(String partyCode, PartySettingsEntity settings) {
        int duplicateCheckWindow = settings.getDuplicateCheckWindow();
        if (duplicateCheckWindow <= 0) {
            return List.of();
        }
        Instant tonight = Instant.now().minus(DeckSetService.TONIGHT);
        Instant from = settings.getHistoryClearedAt();
        return songRequestRepository.findRecentlyPlayed(partyCode, from != null && from.isAfter(tonight) ? from : tonight,
                        PageRequest.of(0, duplicateCheckWindow)).stream()
                .map(SongRequestEntity::getSongName)
                .toList();
    }

    /** The recently played songs as the prompt's duplicate rule lists them: null without the rule, "None" when none played. */
    private static String recentSongsContext(List<String> recentlyPlayed, int duplicateCheckWindow) {
        if (duplicateCheckWindow <= 0) {
            return null;
        }
        return recentlyPlayed.isEmpty() ? "None" : String.join(", ", recentlyPlayed);
    }

    /** The AI's answer, or null when the AI could not be asked (an error, a timeout, an answer that is not JSON). */
    private DjResponse evaluateWithAi(String songName, String style, String recentSongs, String vibeNote, CommentStyle commentStyle,
                                      String dedication, Locale locale) {
        try {
            String prompt = promptBuilder.build(songName, style, recentSongs, vibeNote, commentStyle, dedication, locale);
            long started = System.nanoTime();
            String text = askAi(prompt, dedication == null ? aiJsonConfig : aiJsonDedicationConfig);
            // how long the guest waited for the AI: search the log for "AI answered" (2026-10-07: 3.5 Flash timed out a while)
            log.info("AI answered in {} ms ({})", (System.nanoTime() - started) / 1_000_000, modelName);
            DjResponse answer = objectMapper.readValue(text, DjResponse.class);
            // The AI may leave the name of a rejected song empty (the Polish prompt once allowed it): the history would show a
            // row without a song, so it keeps what the guest asked for.
            if (answer.songName() == null || answer.songName().isBlank()) {
                answer = answer.withSongName(songName);
            } else if (!SongNames.tidy(answer.songName()).equals(answer.songName())) {
                // a control character in place of a dash (the page shows "□"), a line break in the middle of the name
                answer = answer.withSongName(SongNames.tidy(answer.songName()));
            }
            return withKnownDecision(answer);
        } catch (JsonProcessingException e) {
            // not the exception: it quotes the answer, which may repeat the guest's words — a wish's are not to be in the log (the
            // privacy policy)
            log.error("AI evaluation failed: the answer is no JSON ({})", e.getClass().getSimpleName());
            return null;
        } catch (Exception e) {
            log.error("AI evaluation failed", e);
            return null;
        }
    }

    /**
     * The AI's decision as the app keeps it: {@code accepted}, whatever its case, or else {@code rejected} (another word, or none).
     * The queue, the votes and the history match the decision exactly — an "Accepted" row would be shown nowhere.
     */
    static DjResponse withKnownDecision(DjResponse answer) {
        String decision = answer.decision() != null && DECISION_ACCEPTED.equalsIgnoreCase(answer.decision().strip())
                ? DECISION_ACCEPTED
                : DECISION_REJECTED;
        return decision.equals(answer.decision()) ? answer : answer.withVerdict(decision, answer.comment());
    }

    /** Past the Free plan's AI checks of the evening: unchecked, as {@link #withoutTheAi}; the guest is told nothing of a limit. */
    DjResponse beyondTheFreeLimit(String partyCode, String songName, Locale locale) {
        log.info("Party [{}]: '{}' goes to the DJ unchecked — the Free plan's AI checks of the evening are used", partyCode, songName);
        return new DjResponse(DECISION_ACCEPTED, messageSource.getMessage("ai.limit.to_dj", null, locale), songName,
                DjResponse.KIND_UNCHECKED);
    }

    /**
     * The answer when the AI could not be asked: the request goes on to the DJ unchecked (accepted, the guest's own words, a note
     * instead of the AI's comment) — the DJ looks at every request anyway, and a wedding should not lose requests while the AI is
     * down.
     */
    DjResponse withoutTheAi(String partyCode, String songName, Locale locale) {
        log.warn("Party [{}]: the AI could not be asked — '{}' goes to the DJ unchecked", partyCode, songName);
        return new DjResponse(DECISION_ACCEPTED, messageSource.getMessage("ai.unavailable.to_dj", null, locale), songName,
                DjResponse.KIND_UNCHECKED);
    }

    /**
     * What the link searches for: the AI's name of the song — except when the guest typed a line of the lyrics, then the guest's
     * own words. The AI does not know lyrics reliably (a line of a well-known Polish song got a different made-up artist and title
     * on each try), while YouTube's search matches lyrics well. The guest's words too when the AI's song has none of them
     * ({@link SongNames#sharesNoWord}, marked "⚠ Sprawdź"): the DJ checks it against what the guest asked for.
     *
     * @param guestText what the guest typed
     */
    static String searchQueryFor(DjResponse aiResponse, String guestText) {
        if (guestText != null && !guestText.isBlank()
                && (aiResponse.isLyrics() || SongNames.sharesNoWord(guestText, aiResponse.songName()))) {
            return guestText.strip();
        }
        return aiResponse.songName();
    }

    private static final Pattern LATIN = Pattern.compile("\\p{IsLatin}");
    private static final Pattern BRACKETS = Pattern.compile("\\([^)]*\\)|\\[[^]]*]");

    /**
     * Whether the AI's song has another title than the picked one ("Akcent - Gwiazda" became "Akcent - Przez twe oczy zielone"): none of
     * the title's words in it. Another artist of the same title is not one — the catalogue has covers and karaoke, the AI the band people
     * mean —, nor is a title in another alphabet, which the AI may have written in ours.
     */
    static boolean anotherTitle(String picked, String aiSong) {
        int dash = picked.indexOf(" - ");
        String title = dash < 0 ? "" : BRACKETS.matcher(picked.substring(dash + 3)).replaceAll(" ");
        return LATIN.matcher(title).find() && SongNames.sharesNoWord(title, aiSong);
    }

    /** How many ready comments the demo has ({@code demo.ai.comment.1} …). */
    static final int DEMO_COMMENTS = 4;

    /**
     * The demo party's answer (DemoParty): the song as the guest wrote it, accepted, with one of the ready comments — the same text
     * always the same comment; a dedication let through.
     */
    DjResponse demoAnswer(String songName, String dedication, Locale locale) {
        String comment = messageSource.getMessage("demo.ai.comment." + (1 + Math.floorMod(songName.hashCode(), DEMO_COMMENTS)), null,
                locale);
        DjResponse answer = new DjResponse(DECISION_ACCEPTED, comment, SongNames.tidy(songName), DjResponse.KIND_TITLE);
        return dedication == null ? answer : answer.withDedication(true);
    }

    /** One call to Gemini; the text of its answer. Package-private so a test can answer instead of Gemini. */
    String askAi(String prompt, GenerateContentConfig config) {
        GenerateContentResponse response = client.models.generateContent(modelName, prompt, config);
        return response.text();
    }

    /**
     * What the guest typed, as it goes into the prompt (review item 4.6): one line, at most {@value #GUEST_TEXT_MAX} characters,
     * without the double quotes the prompt puts around it — a song name needs no more, and a longer text is only a way to steer
     * the AI (or to pay for its tokens). The form allows up to 32 KB. Every kind of dash is "-": the AI copied a "–" back as a
     * control character ({@link SongNames#tidy}).
     */
    static String forPrompt(String guestText) {
        return asTyped(guestText).replace('"', '\'').replaceAll("[\\u2010-\\u2015\\u2212]", "-");
    }

    /**
     * What the guest typed as the DJ is shown it beside the AI's song: the line the AI is given ({@link #forPrompt}), with the
     * guest's double quotes.
     */
    public static String asTyped(String guestText) {
        return Texts.oneLine(guestText, GUEST_TEXT_MAX);
    }

    /**
     * Whether the guest's words name a song of the recently played list without the AI: the whole name ("Zenek - Przez twe oczy
     * zielone", as the guests' suggestions give it) or its title alone ("przez twe oczy zielone"), in any spelling
     * ({@link SongNames#same}). A line of the lyrics or an artist alone is not caught — only the AI tells those.
     */
    static boolean playedLately(String guestWords, List<String> recentlyPlayed) {
        return recentlyPlayed.stream().anyMatch(played -> SongNames.same(played, guestWords)
                || (played.lastIndexOf(" - ") > 0 && SongNames.same(played.substring(played.lastIndexOf(" - ") + 3), guestWords)));
    }

    static RejectReason rejectReason(DjResponse aiResponse, List<String> recentlyPlayed) {
        if (!DECISION_REJECTED.equalsIgnoreCase(aiResponse.decision())) {
            return null;
        }
        return playedLately(aiResponse.songName(), recentlyPlayed) ? RejectReason.DUPLICATE : RejectReason.OFF_VIBE;
    }

    private SongRequestCommandService.Saved saveSongRequest(String partyCode, DjResponse aiResponse, String guestText, String style,
                                                            String trackUrl, Set<Long> guestsOwnIds,
                                                            SongRequestCommandService.Dedication dedication, boolean viaKiosk,
                                                            RejectReason rejectReason, boolean checked) {
        SongRequestEntity entity = SongRequestEntity.builder()
                .partyCode(partyCode)
                .songName(aiResponse.songName())
                .guestText(guestText.isEmpty() ? null : guestText)
                .style(style)
                .decision(aiResponse.decision())
                .djComment(aiResponse.comment())
                .trackUrl(trackUrl)
                // a visitor's request to the demo is theirs alone (DemoParty): the other visitors and the demo's TV never see it
                .checked(checked && !DemoParty.isDemo(partyCode))
                .viaKiosk(viaKiosk)
                .rejectReason(rejectReason)
                .requestedAt(Instant.now())
                .build();

        return songRequestCommandService.saveOrVote(entity, guestsOwnIds, dedication);
    }
}

