-- V101 — the DJ's library: a version named in Polish after a dash ("- remiks", "- na żywo", "- wersja akustyczna") is cut from the
-- title's key as "- Remix" and "- Live" are (LibraryKey.VERSION_AFTER_DASH). The new keys are made so; without this a library uploaded
-- before would lose its "✓" for such a track until uploaded again.
--
-- The steps and the rules are V79's, where each is explained: a key is made again from title_name as LibraryKey does, a track changes
-- only when its whole title made so is exactly the key saved beside it, one whose new key the library has already goes, and of two with
-- one new key the one with the shortest name stays. Not changed, as there: guest_wish.wish_key; deck_play's keys serve one evening.
CREATE FUNCTION pg_temp.library_title(title text) RETURNS text LANGUAGE sql IMMUTABLE AS $$
SELECT btrim(regexp_replace(
           regexp_replace(' ' || regexp_replace(
               regexp_replace(regexp_replace(translate(
                   regexp_replace(title, '[ \t\n\r\f\v]*[[:cntrl:]]+[ \t\n\r\f\v]*', ' - ', 'g'),
                   '‐‑‒–—―−', '-------'), '-(?:[ \t\n\r\f\v]*-)+', '-', 'g'), '[ \t\n\r\f\v]+', ' ', 'g'),
               '\([^)]*\)|\[[^]]*\]', ' ', 'g'),
               '[ \t\n\r\f\v](?:feat\.?|ft\.?|featuring)[ \t\n\r\f\v][^-]*', ' ', 'gi'),
           '^[ \t\n\r\f\v]+|[ \t\n\r\f\v]+$', '', 'g'))
$$;

CREATE FUNCTION pg_temp.library_key(title text) RETURNS text LANGUAGE sql IMMUTABLE AS $$
SELECT left(replace(replace(
           regexp_replace(lower(regexp_replace(normalize(translate(title, 'łŁ', 'lL'), NFD), '[̀-ͯ]', '', 'g')), '[^[:alnum:]]', '', 'g'),
           'ing', 'in'), 'number', 'no'), 200)
$$;

CREATE TEMPORARY TABLE library_polish_version ON COMMIT DROP AS
SELECT party_code, title_key, artists, title_name, pg_temp.library_key(without) AS new_key
FROM (SELECT party_code, title_key, artists, title_name, core,
             regexp_replace(core, '[ \t\n\r\f\v]-[ \t\n\r\f\v][^-]*\y(?:remiks|wersja|na[ \t\n\r\f\v]+[żŻz]ywo)\y[^-]*$',
                            '', 'i') AS without
      FROM (SELECT party_code, title_key, artists, title_name, pg_temp.library_title(title_name) AS core
            FROM public.dj_library_track
            WHERE title_name ~* 'remiks|wersja|ywo') AS named) AS cut
WHERE without <> core
  AND pg_temp.library_key(core) = title_key;

DELETE FROM library_polish_version WHERE new_key = '' OR new_key = title_key;

CREATE INDEX ON library_polish_version (party_code, artists, title_key);
ANALYZE library_polish_version;

DELETE FROM library_polish_version AS chained
    WHERE EXISTS (SELECT 1 FROM library_polish_version AS moving
                  WHERE moving.party_code = chained.party_code
                    AND moving.artists = chained.artists
                    AND moving.title_key = chained.new_key);

DELETE FROM public.dj_library_track AS track
    USING (SELECT party_code, title_key, artists, new_key,
                  row_number() OVER (PARTITION BY party_code, artists, new_key
                                     ORDER BY length(title_name), title_key) AS place
           FROM library_polish_version) AS fixed
    WHERE track.party_code = fixed.party_code
      AND track.title_key = fixed.title_key
      AND track.artists = fixed.artists
      AND (fixed.place > 1
           OR EXISTS (SELECT 1 FROM public.dj_library_track AS there
                      WHERE there.party_code = fixed.party_code
                        AND there.artists = fixed.artists
                        AND there.title_key = fixed.new_key));

UPDATE public.dj_library_track AS track
    SET title_key = fixed.new_key
    FROM library_polish_version AS fixed
    WHERE track.party_code = fixed.party_code
      AND track.title_key = fixed.title_key
      AND track.artists = fixed.artists;

DROP FUNCTION pg_temp.library_key(text);
DROP FUNCTION pg_temp.library_title(text);
