-- V87 — "Zgadnij piosenkę": a question of "Pytanie do gości" may have one right answer (the DJ plays an intro, "Co to za piosenka?").
-- correct: the right answer's index (0 … 3), NULL for a question without one (every question made before). While such a question is
-- asked the guests' page and the TV show neither the right answer nor the numbers (they would give it away); once it ends, the right
-- answer is marked and the share of the room that got it right is shown (PollService.Poll.answerShown).
ALTER TABLE public.party_poll ADD COLUMN correct smallint;
ALTER TABLE public.party_poll ADD CONSTRAINT ck_party_poll_correct
    CHECK (correct IS NULL OR (correct >= 0 AND correct < cardinality(answers)));
