package com.scan2play.service;

import com.scan2play.entity.DjAccountEntity;
import com.scan2play.entity.DjPlanEntity;
import com.scan2play.entity.PartySettingsEntity;
import com.scan2play.model.CommentStyle;
import com.scan2play.model.Plan;
import com.scan2play.model.PlanFeature;
import com.scan2play.model.PlanSource;
import com.scan2play.repository.DjPlanRepository;
import com.scan2play.util.AccountIds;
import com.scan2play.util.EmailAddresses;
import com.scan2play.util.AfterCommit;
import com.scan2play.util.Times;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * The one place that decides what a party may do by its organiser's plan (V35, the owner 2026-10-14: the app stays free, some
 * features may one day be "Pro"). As {@code DjSessionHelper.require} for the staff's permissions: {@link #require} on the server for
 * every endpoint of a Pro feature, {@link #asPlanned} for what the guests and the AI get, {@link #view} for what the pages show.
 * <p>
 * <b>{@code scan2play.plans.enforce=false}</b> (the start): every party is {@link Plan#PRO} — no row is read, no page says "Pro";
 * nothing changes for anyone. Enforced: the organiser's plan — Pro for ever when their Google subject is in
 * {@code scan2play.plans.pro-owners}, else their row of {@code dj_plan} while it is valid, else {@link Plan#FREE}. The staff work an
 * organiser's party with the organiser's plan (the party's {@code ownerId} decides, never the person). Leaving Pro deletes nothing:
 * the hosts' lists, the profiles, the tip link, the comment style and the limits stay saved and only stop working until Pro is back.
 */
@Service
@Slf4j
public class PlanService {

    /**
     * The organisers' plans by their Google subject (AppConfig): read once per {@code CACHE_TTL}, emptied after a plan is written. What
     * is kept is the row's plan with its end ({@link Read}), so a plan ends when its row says, not up to {@code CACHE_TTL} later.
     */
    public static final String CACHE = "accountPlan";
    public static final Duration CACHE_TTL = Duration.ofMinutes(10);

    private final DjPlanRepository planRepository;
    private final CacheManager cacheManager;
    private final boolean enforced;
    private final Set<String> proOwners;
    private final int trialDays;
    /**
     * The gift of Pro when the plans are switched on ({@code scan2play.plans.gift-until}, a day; empty: none): until the end of that
     * day, Polish time, every organiser without a Pro row has Pro — the accounts of before the switch get their 30 days without a row
     * written, so nothing waits in the database for a switch that has not come, and the gift ends by itself. Null: none.
     */
    private final Instant giftEnds;

    public PlanService(DjPlanRepository planRepository, CacheManager cacheManager, boolean enforced, String proOwners, int trialDays) {
        this(planRepository, cacheManager, enforced, proOwners, trialDays, "");
    }

    @Autowired
    public PlanService(DjPlanRepository planRepository, CacheManager cacheManager,
                       @Value("${scan2play.plans.enforce:false}") boolean enforced,
                       @Value("${scan2play.plans.pro-owners:}") String proOwners,
                       @Value("${scan2play.plans.trial-days:0}") int trialDays,
                       @Value("${scan2play.plans.gift-until:}") String giftUntil) {
        this.giftEnds = giftEnd(giftUntil);
        this.planRepository = planRepository;
        this.cacheManager = cacheManager;
        this.enforced = enforced;
        this.proOwners = Arrays.stream(proOwners.split(",")).map(String::strip).filter(s -> !s.isEmpty()).collect(Collectors.toSet());
        this.trialDays = Math.max(0, trialDays);
        log.info("Plans {}", enforced ? "enforced (" + this.proOwners.size() + " Pro for ever, trial " + this.trialDays + " days"
                + (giftEnds == null ? "" : ", Pro for everyone until " + giftUntil.strip()) + ")"
                : "not enforced: every party has every feature");
    }

    /** The end of the gift's day, Polish time; null for none. A day not written as 2026-12-09 stops the start, saying which variable. */
    static Instant giftEnd(String giftUntil) {
        if (giftUntil == null || giftUntil.isBlank()) {
            return null;
        }
        try {
            return LocalDate.parse(giftUntil.strip()).plusDays(1).atStartOfDay(Times.DISPLAY_ZONE).toInstant();
        } catch (DateTimeParseException e) {
            throw new IllegalStateException("PLANS_GIFT_UNTIL (scan2play.plans.gift-until) must be a day written as 2026-12-09, not '"
                    + giftUntil + "'", e);
        }
    }

    /**
     * What a page shows of the plans: {@link #allows} a feature, and whether to offer it as "Pro" ({@link #pro}) — only to the
     * organiser (the staff cannot buy it: theirs stays hidden, 6.7) and only while the plans are enforced.
     */
    public record View(Plan plan, boolean offered) {

        /** For the templates: {@code plan.allows('HOST_LISTS')}. */
        public boolean allows(String feature) {
            return plan.includes(PlanFeature.valueOf(feature));
        }

        /** The feature shown with "PRO" in place of its form: the organiser's party has no Pro. */
        public boolean pro(String feature) {
            return offered && !allows(feature);
        }

        public int staffPlaces() {
            return plan.staffPlaces();
        }

        /** The places of the Pro plan: what the organiser without it is told of ("Do 10 osób w planie Pro"). */
        public int proStaffPlaces() {
            return Plan.PRO.staffPlaces();
        }

        /** The staff's places shown as "PRO" to the organiser: their plan has fewer than Pro. */
        public boolean proStaff() {
            return offered && plan.staffPlaces() < Plan.PRO.staffPlaces();
        }
    }

    /** A plan as its row says it: the plan and its end (null: none) — the same rule as {@link DjPlanEntity#planAt}. */
    record Read(Plan plan, Instant until) {

        static final Read NONE = new Read(Plan.FREE, null);

        Plan at(Instant now) {
            return until == null || until.isAfter(now) ? plan : Plan.FREE;
        }
    }

    public boolean isEnforced() {
        return enforced;
    }

    /** The organiser's plan: {@link Plan#PRO} while the plans are not enforced (and then no row is read), and during the gift. */
    public Plan planOf(String ownerId) {
        if (!enforced) {
            return Plan.PRO;
        }
        Plan own = ownPlan(ownerId);
        return own == Plan.FREE && onGift() ? Plan.PRO : own;
    }

    /**
     * The end of the gift of Pro for this party's organiser, while it is what gives them Pro (their own plan is Free): the panel's
     * note "Do 7.12 masz Pro w prezencie". Null otherwise — not enforced, no gift, or Pro of their own.
     */
    public Instant giftEndsFor(PartySettingsEntity party) {
        return enforced && onGift() && ownPlan(party.getOwnerId()) == Plan.FREE ? giftEnds : null;
    }

    private boolean onGift() {
        return giftEnds != null && Instant.now().isBefore(giftEnds);
    }

    /** The organiser's plan by the list of Pro owners and their row, without the gift. */
    private Plan ownPlan(String ownerId) {
        if (ownerId == null) {
            return Plan.FREE;
        }
        if (proOwners.contains(ownerId)) {
            return Plan.PRO;
        }
        // read and kept in one step of the cache: an eviction after a plan's change waits for a read in flight and removes what
        // it kept — a read put in by hand afterwards could keep the plan before the change for the cache's whole life
        Read cached = cache().get(ownerId,
                () -> planRepository.findById(ownerId).map(row -> new Read(row.getPlan(), row.getValidUntil())).orElse(Read.NONE));
        return cached.at(Instant.now());
    }

    /** The plan the party works with: its organiser's. */
    public Plan planOf(PartySettingsEntity party) {
        return enforced ? planOf(party.getOwnerId()) : Plan.PRO;
    }

    public boolean allows(PartySettingsEntity party, PlanFeature feature) {
        return planOf(party).includes(feature);
    }

    /** The party, when its organiser's plan has the feature; else a 403 ({@link PlanRequiredException}). */
    public PartySettingsEntity require(PartySettingsEntity party, PlanFeature feature) {
        if (!allows(party, feature)) {
            log.info("Party [{}]: {} needs the Pro plan", party.getPartyCode(), feature);
            throw new PlanRequiredException(feature);
        }
        return party;
    }

    /** The most people on the party's staff (with the invitations by e-mail waiting): 10 with Pro, 1 without. */
    public int staffPlaces(PartySettingsEntity party) {
        return planOf(party).staffPlaces();
    }

    /** What the pages show for this party; {@code organiser}: the person looking owns it. */
    public View view(PartySettingsEntity party, boolean organiser) {
        return new View(planOf(party), enforced && organiser);
    }

    /**
     * The party as its plan lets it work — for the guests, the AI and the queue's marks, never for saving: a copy without what the
     * plan does not have (the hosts' lists and link, the profiles, the tip link, the logo) and with the defaults for what it does not let the
     * DJ change (the comment style "Klasyczne", the guests' limits of a new party). With every feature, the party as it is.
     */
    public PartySettingsEntity asPlanned(PartySettingsEntity party) {
        Plan plan = planOf(party);
        if (plan == Plan.PRO) {
            return party;
        }
        PartySettingsEntity planned = party.toBuilder().build();
        if (!plan.includes(PlanFeature.HOST_LISTS)) {
            planned.setHostBlocked(null);
            planned.setHostWanted(null);
            planned.setHostToken(null);
        }
        if (!plan.includes(PlanFeature.PROFILES)) {
            planned.setInstagramUrl(null);
            planned.setFacebookUrl(null);
            planned.setTiktokUrl(null);
            planned.setBookingEmail(null);
            planned.setBookingPhone(null);
        }
        if (!plan.includes(PlanFeature.TIPS)) {
            planned.setTipUrl(null);
        }
        if (!plan.includes(PlanFeature.LOGO)) {
            planned.setLogoVersion(null);
        }
        if (!plan.includes(PlanFeature.COMMENT_STYLES)) {
            planned.setCommentStyle(CommentStyle.CLASSIC);
        }
        if (!plan.includes(PlanFeature.GUEST_LIMITS)) {
            planned.setRequestLimit(PartySettingsEntity.DEFAULT_REQUEST_LIMIT);
            planned.setCooldownMinutes(PartySettingsEntity.DEFAULT_COOLDOWN_MINUTES);
            planned.setDuplicateCheckWindow(PartySettingsEntity.DEFAULT_DUPLICATE_CHECK_WINDOW);
        }
        return planned;
    }

    /**
     * A new DJ's trial of Pro ({@code scan2play.plans.trial-days}), when their party is made: only while the plans are enforced and
     * only once per Google account or e-mail address of a password account (V72) — a DJ with a row of {@code dj_plan} gets none, and neither does one who had a trial and deleted
     * the account since ({@code trial_used}, V36: only the account's {@link #trialKey} outlives it — the owner, 2026-10-15). The
     * caller's transaction (the party's creation); the cached plan goes after its commit — before it, a request reading the plan
     * meanwhile found no row and kept Free for {@code CACHE_TTL} (the review of 2026-10-14).
     */
    public void startTrial(String ownerId) {
        if (!enforced || trialDays == 0 || planRepository.existsById(ownerId)) {
            return;
        }
        String key = trialKeyOf(ownerId);
        if (planRepository.trialUsed(key)) {
            log.info("DJ {}: had a trial of Pro before (an account deleted since) — none again", AccountIds.forLog(ownerId));
            return;
        }
        Instant now = Instant.now();
        // during the gift of Pro the trial starts when the gift ends: its days are not spent while the account has Pro anyway
        Instant from = onGift() ? giftEnds : now;
        planRepository.save(DjPlanEntity.builder().ownerId(ownerId).plan(Plan.PRO).source(PlanSource.TRIAL)
                .validUntil(from.plus(Duration.ofDays(trialDays))).updatedAt(now).build());
        planRepository.markTrialUsed(key);
        AfterCommit.run(() -> cache().evict(ownerId));
        log.info("DJ {}: a trial of Pro for {} days", AccountIds.forLog(ownerId), trialDays);
    }

    /**
     * The key an account's trial is remembered by: a Google account's {@link #trialKey} of its subject; a password account's (V72)
     * of its address as an account is matched by ({@code "email:" + EmailAddresses.key}, Gmail's dots and "+…" not counting) — its
     * id is new when it is made again, its address is not. Its id's key when the account is gone already.
     */
    String trialKeyOf(String ownerId) {
        if (ownerId.startsWith(DjAccountEntity.USER_ID_PREFIX)) {
            try {
                String email = planRepository.passwordAccountEmail(Long.parseLong(ownerId.substring(DjAccountEntity.USER_ID_PREFIX.length())));
                if (email != null) {
                    return trialKey("email:" + EmailAddresses.key(email));
                }
            } catch (NumberFormatException notAnAccount) {
                // not a password account's id: its own key
            }
        }
        return trialKey(ownerId);
    }

    /**
     * The key a Google account is remembered by in {@code trial_used} (V36): the SHA-256 of its Google subject, in lower-case hex —
     * PostgreSQL's {@code encode(sha256(convert_to(owner_id, 'UTF8')), 'hex')}, which V36 used for the trials before it.
     */
    public static String trialKey(String ownerId) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(ownerId.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is in every JVM", e);
        }
    }


    private Cache cache() {
        return Objects.requireNonNull(cacheManager.getCache(CACHE), CACHE);
    }
}
