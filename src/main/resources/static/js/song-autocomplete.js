/**
 * Song Autocomplete / Typeahead
 *
 * Queries the public Apple iTunes Search API (no server involvement, no YouTube quota).
 * Debounced at 300ms to avoid API spam. Results are cached per query to avoid redundant calls.
 *
 * Usage: add  data-autocomplete="songs"  to any <input> that should get suggestions.
 * The script auto-discovers all matching inputs on DOMContentLoaded.
 *
 * Keyboard navigation:
 *   ArrowDown / ArrowUp  — navigate items
 *   Enter                — confirm highlighted item
 *   Escape               — close dropdown
 *
 * iTunes matches whole words only ("shakira da" finds no "Dai Dai", "zenek prz" nothing): a word being typed is completed here.
 * With it, the words before it are asked too (more of them, kept in memory while the word grows) and the songs with a word that
 * starts so come first; both asks go at once, so the list comes as fast as before. The Polish store (it has the Polish songs the
 * American one lacks, and the international ones too). A song iTunes gives several times (albums, singles, its versions: "(Radio
 * Edit)", "- Extended Mix") is shown once, by its shortest title that names no version. Of the songs found, those with every finished
 * word (in the artist, the title or the album) come — iTunes pads its answer with songs of none of them ("sweet car" → "Calm Down").
 * After iTunes refused (its limit), nothing is asked for ITUNES_PAUSE_MS.
 *
 * iTunes's search gives no song marked explicit, whatever the store or its own "explicit=Yes" ("american idiot": a cover, not Green
 * Day's). The artist's own songs (/lookup) have them, but take a second or more: the list opens without them, and the song asked
 * for comes to it when they do (missingSongs). Asked only when a title is missing, once an artist — the limit is the address's.
 * Some songs no ask finds: a line under the list, or alone when there is none (data-suggestions-hint), says that a song may be typed
 * as well — unless the guest did, "Artist - Title" (NAMED).
 *
 * Only the answer for what the field says now is shown: one that comes after the guest typed on (or cleared the field) is
 * dropped. The field is an ARIA combobox: aria-expanded, aria-controls, aria-activedescendant on the chosen suggestion.
 *
 * The DJ's library (V58): a field with data-library-url (the party page and the kiosk, when the party has a library and its DJ lets
 * the suggestions be marked) asks our server which of the suggestions the DJ has, and shows those first with data-library-label
 * ("✓ DJ ma"), each part in iTunes's order. The list waits for that answer at most LIBRARY_WAIT_MS: a slow or failed one leaves the
 * suggestions as iTunes gave them — a guest is never held up by it, and nothing is refused by it.
 */

(function () {
    'use strict';

    // -------------------------------------------------------------------------
    // Constants
    // -------------------------------------------------------------------------
    const ITUNES_SEARCH = 'https://itunes.apple.com/search';
    const ITUNES_LOOKUP = 'https://itunes.apple.com/lookup';   // an artist's songs, the explicit ones too
    const DEBOUNCE_MS   = 300;
    const MAX_RESULTS   = 8;    // suggestions shown
    const WHOLE_LIMIT   = 15;   // asked for the whole query: room for the duplicates that go
    const ARTIST_LIMIT  = 25;   // asked for the artist a single word begins
    const ARTIST_FIRST  = 5;    // of them before iTunes's own answer for the word
    const ARTIST_MIN_CHARS = 3; // "sh" begins too many
    const ARTIST_NEXT_MIN_CHARS = 2; // after words before it: "bad b" may as well be "Bad Blood" as Bad Boys Blue
    const STEM_LIMIT    = 50;   // asked for the words before the one being typed (~10 KB gzipped, as fast as 8)
    const CATALOGUE_FIRST = 50;     // an artist's songs, the best known first: iTunes gives these in a third of the time of all
    const CATALOGUE_LIMIT = 200;    // all of them, when the song is not among the first: the most iTunes gives (~32 KB gzipped)
    const CATALOGUE_SHOWN = 3;      // of them in the list: those with the title typed
    const CATALOGUE_MIN_CHARS = 3;  // of a title's word: two letters begin a song of nearly every artist
    const CATALOGUES_KEPT = 20;     // such answers remembered, at most two an artist
    const MOVED_MS      = 400;      // how long a tap is not taken after the list moved down under it
    const STORE         = 'PL';
    const MIN_CHARS     = 2;
    const CACHE_MAX_SIZE = 50;  // evict oldest entries beyond this limit
    const LIBRARY_WAIT_MS = 600;       // the longest the list waits for "which does the DJ have"
    const LIBRARY_CACHE_MAX = 500;     // songs remembered as had / not had
    const ITUNES_PAUSE_MS = 60000;     // nothing asked after iTunes refused: its limit (~20 asks a minute) is the address's, often
                                       // a venue's Wi-Fi shared by every guest, and asking again keeps it full

    /** "Artist - Title", as our server reads it: a separator with spaces. */
    const NAMED = /\S\s+[-\u2013\u2014]\s+\S/;
    /** A guest of the song typed, as far as the end or the title after them: "… feat. Drake", "Drake feat. Rihanna - Too Good". */
    const FEAT_TYPED = /\s[(\[]?(?:feat|featuring|ft)\b.*?(?=\s[-\u2013\u2014]\s|$)/i;

    /**
     * The artists a word being typed is completed to (artistBegun; after words that begin the name too, artistOfWords): iTunes
     * knows whole words only, so "shak" never reaches Shakira by itself, nor "bad bu" Bad Bunny. Only an addition — iTunes's own answer for the word is still shown — and never the DJ's library (a guest
     * would learn it letter by letter). The first that fits wins: the likelier at a party comes earlier ("mart" → Martyniuk).
     * "Zenek Martyniuk=Zenon Martyniuk": what guests type, then the name iTunes gives the artist (asked by that); a typed word
     * iTunes does not know as theirs ("zenek") is completed even when whole, and stands for theirs ("zenon") everywhere (ALIAS_WORDS).
     * Reviewed every few months: docs/song-suggestions-artists.md.
     */
    const ARTISTS = [
        // Polish: dance, disco polo, weddings
        'Zenek Martyniuk=Zenon Martyniuk', 'Akcent', 'Boys', 'Bayer Full', 'Skolim', 'Sławomir', 'Piękni i Młodzi', 'Classic', 'Top One',
        'Łobuzy', 'Masters', 'Power Play', 'Cliver', 'Mig', 'Milano', 'Toples', 'Bracia Figo Fagot', 'Golec uOrkiestra',
        'Enej', 'Ich Troje', 'Wanda i Banda', 'Papa Dance', 'Kombi', 'Kombii', 'Big Cyc', 'Formacja Nieżywych Schabuff',
        'Exaited', 'Defis', 'After Party', 'Jorrgus', 'Diadem', 'Czadoman', 'Playboys', 'Bad Boys Blue',
        'Top Girls', 'Tomasz Niecik', 'Fanatic', 'Effect', 'Skaner', 'Long & Junior', 'Radek Liszewski', 'Mejk',
        'Ronnie Ferrari', 'Kalwi & Remi', 'Gang Albanii', 'Discoboys', 'Extazy', 'Sumptuastic', 'Cypis', 'Freaky Boys', 'Veegas',
        'Damian Holecki', 'Marcin Miller', 'Piersi', 'Bastek', 'Endriu', 'Mister Dex', 'Etna', 'Tom Swoon',
        'Gromee', 'Tribbs', 'Donatan',
        // Polish: pop, rock, rap
        'Dawid Podsiadło', 'sanah', 'Kortez', 'Daria Zawiałow', 'Krzysztof Zalewski', 'Vito Bambino', 'Ralph Kaminski', 'Kwiat Jabłoni',
        'Taco Hemingway', 'Mata', 'Bedoes', 'Young Leosia', 'Sobel', 'Smolasty', 'Kizo', 'Białas', 'Pezet', 'Kękę',
        'Doda', 'Edyta Górniak', 'Maryla Rodowicz', 'Krzysztof Krawczyk', 'Bajm', 'Lady Pank', 'Perfect', 'Budka Suflera', 'Republika',
        'Maanam', 'Kult', 'Kazik', 'Dżem', 'T.Love', 'Myslovitz', 'Hey', 'Nosowska', 'Wilki', 'Feel', 'Varius Manx', 'Kayah', 'Czerwone Gitary',
        'Trubadurzy', 'Skaldowie', 'Anna Jantar', 'Andrzej Zaucha', 'Seweryn Krajewski', 'Lombard', 'Elektryczne Gitary', 'Margaret',
        'Cleo', 'Dawid Kwiatkowski', 'Viki Gabor', 'Roksana Węgiel=Roxie Węgiel', 'Blanka', 'Brodka', 'Ania Dąbrowska', 'Sylwia Grzeszczak',
        'Andrzej Piaseczny', 'Kasia Kowalska', 'Natalia Kukulska', 'Ewelina Lisowska', 'Grzegorz Hyży', 'Mrozu',
        'Kamil Bednarek', 'Zakopower', 'Pectus', 'Edyta Bartosiewicz', 'Urszula', 'Rafał Brzozowski',
        'Natalia Szroeder', 'Organek', 'Happysad', 'Mery Spolsky', 'Męskie Granie Orkiestra',
        'Sara James', 'Oskar Cyms', 'Kaśka Sochacka', 'Ania Karwan', 'Igor Herbut', 'LemON', 'Sarsa', 'Paweł Domagała',
        'Natalia Nykiel', 'Julia Wieniawa', 'Bryska', 'PRO8L3M', 'Otsochodzi', 'Szczyl', 'Tymek',
        'Wiktoria Zwolińska', 'Kubi Producent', 'Jann', 'Zalia', 'Poparzeni Kawą Trzy',
        'Blue Café', 'Sistars', 'Virgin', 'Jamal', 'Coma', 'Lao Che', 'Paktofonika', 'Paluch', 'Żabson', 'Young Igi', 'Bambi',
        'Kaliber 44', 'Sokół', 'Mesajah',
        // Polish: the classics of weddings and dances, rock, rap
        'Zbigniew Wodecki', 'Irena Jarocka', 'Krzysztof Cugowski', 'Jerzy Połomski', 'Wojciech Gąsowski=Wojciech Gąssowski',
        'Danuta Rinn', 'Felicjan Andrzejczak', 'Ryszard Rynkowski',
        'Andrzej i Eliza', 'No To Co', 'Niebiesko-Czarni', 'Karin Stanek', 'Czesław Niemen', 'Marek Grechuta', 'Krzysztof Klenczon',
        'De Mono', 'Sztywny Pal Azji', 'Bolter', 'Oddział Zamknięty', 'Vox', '2 plus 1', 'Brathanki',
        'Raz Dwa Trzy', 'Golden Life', 'Alibabki', 'Kasia Cerekwicka', 'Ewa Farna', 'Afromental',
        'Strachy Na Lachy', 'Akurat', 'Liroy', 'Peja', 'Grubson', 'Natalia Przybysz', 'Edyta Geppert',
        // international: now
        'Shakira', 'Ed Sheeran', 'Dua Lipa', 'The Weeknd', 'Taylor Swift', 'Bruno Mars', 'Rihanna', 'Beyoncé', 'Lady Gaga', 'Ariana Grande',
        'Billie Eilish', 'Harry Styles', 'Justin Bieber', 'Justin Timberlake', 'Katy Perry', 'Miley Cyrus', 'Sabrina Carpenter',
        'Olivia Rodrigo', 'Benson Boone', 'Teddy Swims', 'Chappell Roan', 'Sia', 'Adele', 'Coldplay', 'Imagine Dragons', 'Maroon 5',
        'OneRepublic', 'Lewis Capaldi', 'Sam Smith', 'Ellie Goulding', 'Rita Ora', 'Jessie J', 'Ava Max', 'Doja Cat', 'Lizzo', 'Post Malone',
        'Drake', 'Eminem', 'Snoop Dogg', 'Black Eyed Peas', 'LMFAO', 'Usher', 'Ne-Yo', 'Chris Brown', 'Pitbull', 'Flo Rida', 'Sean Paul',
        'Jennifer Lopez', 'Enrique Iglesias', 'Ricky Martin', 'Luis Fonsi', 'Daddy Yankee', 'J Balvin', 'Bad Bunny', 'Maluma', 'Karol G',
        'Rosalía', 'Camila Cabello', 'Måneskin', 'Loreen', 'Hozier', 'Pharrell Williams', 'Mark Ronson',
        'Kendrick Lamar', 'Tate McRae', 'Zara Larsson', 'Gracie Abrams', 'Charli xcx', 'Shawn Mendes', 'Rauw Alejandro',
        'Ozuna', 'Feid', 'Anitta', 'Becky G', 'Kesha', 'Avril Lavigne',
        // international: dance
        'David Guetta', 'Calvin Harris', 'Avicii', 'Martin Garrix', 'Marshmello', 'Kygo', 'Tiësto', 'Alok', 'Robin Schulz',
        'Major Lazer', 'DJ Snake', 'Clean Bandit', 'Jax Jones', 'Joel Corry', 'Lost Frequencies',
        'Purple Disco Machine', 'Sophie Ellis-Bextor', 'Kylie Minogue', 'Gigi D\'Agostino', 'Scooter', 'Vengaboys', 'Aqua', 'Eiffel 65',
        'Haddaway', 'Dr. Alban', 'Ace of Base', '2 Unlimited', 'Lou Bega', 'Las Ketchup', 'Los del Río', 'Tones and I',
        'Shazza',   // after Shakira: "sha" is Shakira's more often
        // international: classics
        'Michael Jackson', 'Madonna', 'Whitney Houston', 'ABBA', 'Queen', 'Bon Jovi', 'AC/DC', 'Guns N\' Roses', 'The Beatles',
        'The Rolling Stones', 'Elton John', 'Boney M.', 'Modern Talking', 'Bee Gees', 'Earth, Wind & Fire', 'Kool & The Gang',
        'Gloria Gaynor', 'Village People', 'Daft Punk', 'Spice Girls', 'Backstreet Boys', 'Britney Spears', 'Christina Aguilera',
        'Linkin Park', 'Red Hot Chili Peppers', 'Nirvana', 'Metallica', 'Europe', 'Scorpions', 'Roxette', 'Eurythmics', 'Depeche Mode',
        'Pet Shop Boys', 'Duran Duran', 'Tears for Fears', 'a-ha', 'Toto', 'Journey', 'Survivor', 'Bonnie Tyler', 'Tina Turner', 'Cher',
        'Celine Dion', 'Mariah Carey', 'Wham!', 'George Michael', 'Phil Collins', 'Lionel Richie', 'Stevie Wonder', 'Prince',
        'Bruce Springsteen', 'Elvis Presley', 'Frank Sinatra', 'Dean Martin', 'Michael Bublé', 'Dire Straits', 'Pink Floyd',
        'Led Zeppelin', 'Deep Purple', 'Status Quo', 'Creedence Clearwater Revival', 'The Killers', 'Arctic Monkeys', 'Kings of Leon',
        'Franz Ferdinand', 'Oasis', 'Blur', 'U2', 'R.E.M.', 'Bob Marley', 'UB40', 'Zucchero', 'Eros Ramazzotti', 'Laura Pausini',
        'Andrea Bocelli', 'Rammstein', 'Helene Fischer', 'Nelly Furtado', 'Timbaland', '50 Cent',
        'Shania Twain', 'Cyndi Lauper', 'Natasha Bedingfield', 'Fleetwood Mac', 'Eagles', 'Bryan Adams', 'Lenny Kravitz', 'Sting',
        'The Police', 'Blondie', 'Rick Astley', 'Gwen Stefani',
        // after the artists that share their beginning and are asked for more often ("jus" → Justin Bieber, "mich" → Michael Jackson,
        // "que" → Queen, "hou" → Whitney Houston, "dee" → Deep Purple, "sco" → Scooter)
        'Quebonafide', 'Swedish House Mafia', 'Alice Deejay', 'Travis Scott',
        'Justyna Steczkowska', 'Jacek Stachursky', 'Andre', 'Kordian', 'Michał Szpak', 'Szpaku', 'Michał Bajor', 'White 2115',
        'Malik Montana', 'Andrzej Rosiewicz', 'Kasia Sobczyk=Katarzyna Sobczyk', 'Halina Frąckowiak', 'Krzysztof Kiljański', 'Camasutra'
    ];

    /** Words of the artists that begin nothing: "the" is no start of The Weeknd's name, "orkiestra" none of Golec uOrkiestra's. */
    const ARTIST_SKIPPED = new Set(['the', 'and', 'band', 'orkiestra', 'orchestra', 'feat', 'dj', 'project']);

    /**
     * ARTISTS, read once: the name asked of iTunes, the words of all its names (a typed word equal to one is whole: iTunes finds it
     * by itself), and a short word joined with its neighbour ("acdc", "dagostino", "tlove") — a guest types "ac/d" or "d'ag" as one word.
     */
    const ARTIST_ENTRIES = ARTISTS.map(function (entry) {
        const names = entry.split('=');
        const all = words(names.join(' '));
        const joined = [];
        for (let i = 1; i < all.length; i++) {
            if (all[i - 1].length <= 2 || all[i].length <= 2) joined.push(all[i - 1] + all[i]);
        }
        return { name: names[names.length - 1], typed: names.length > 1 ? words(names[0]) : [], words: all, joined: joined,
            names: names.map(words) };
    });

    /**
     * What guests type for an artist iTunes names otherwise, word for word ("zenek" → "zenon"): iTunes does not know the typed word
     * as theirs. Never a word of another artist's name as iTunes gives it ("kasia": Kasia Kowalska is Kasia there).
     */
    const ALIAS_WORDS = new Map();
    ARTIST_ENTRIES.forEach(function (entry) {
        const named = words(entry.name);
        entry.typed.forEach(function (w, i) {
            const elsewhere = ARTIST_ENTRIES.some(function (other) { return words(other.name).indexOf(w) >= 0; });
            if (named.indexOf(w) < 0 && named[i] && !elsewhere) ALIAS_WORDS.set(w, named[i]);
        });
    });

    /** The words that name a version, in a bracket or at either end of a " - " part: "(Radio Edit)", " - 2015 Remaster". */
    const VERSION_WORDS = new Set(['remix', 'rmx', 'mix', 'edit', 'version', 'wersja', 'live', 'remaster', 'remastered', 'acoustic',
        'instrumental', 'acapella', 'cappella', 'radio', 'extended', 'cover', 'karaoke']);
    /** A guest named: cut from the title like a version, but the same recording ("(feat. X)" is no remix). */
    const FEAT_WORDS = new Set(['feat', 'ft']);
    /** A part's number in brackets: another song ("Another Brick in the Wall (Part 1)" and "(Part 2)"), kept in the title. */
    const PART = /^\s*(part|pt\.?|cz\.?|część)\s*\d+\s*$/i;

    /** When iTunes may be asked again after it refused (ITUNES_PAUSE_MS). */
    let itunesQuietUntil = 0;
    /** When an ask of iTunes failed with no answer to read, none read since; 0 = the last one was answered. */
    let itunesFailedAt = 0;

    // -------------------------------------------------------------------------
    // Module-level result cache  (query string → results array)
    // Shared across all instances — if two inputs ask for the same query the
    // second one gets the cached answer instantly without a network round-trip.
    // -------------------------------------------------------------------------
    const resultCache = new Map();

    /** The artists' songs, by the artist's number at iTunes: a promise, so that the next letters typed wait for the same ask. */
    const catalogues = new Map();

    /** Whether the DJ has a song, by the field's library address and the song ("…|Wilki - Baśka" → true): asked once for each. */
    const libraryCache = new Map();

    /** Lower case, without accents ("Żółta" → "zolta"; ł has none to take away): what a guest types without Polish letters. */
    function plain(text) {
        return String(text || '').toLowerCase().normalize('NFD').replace(/\p{M}/gu, '').replace(/ł/g, 'l');
    }

    function words(text) {
        return plain(text).split(/[^\p{L}\p{N}]+/u).filter(Boolean);
    }

    /** The word being typed and the words before it ("shakira da" → "shakira", "da"); null when the last word is finished. */
    function wordBegun(typed) {
        if (/\s$/.test(typed)) return null;
        const parts = typed.trim().split(/\s+/);
        const fragment = words(parts[parts.length - 1]).join('');
        const stem = parts.slice(0, -1).join(' ');
        return parts.length > 1 && fragment && stem.length >= MIN_CHARS ? { stem: stem, fragment: fragment } : null;
    }

    /**
     * The title without what names a version, and whether it named one: "(Radio Edit)", "[Live]", " - Extended Mix", " – 2015
     * Remaster" ("Ona Tańczy Dla Mnie (Davis Rmx)" → "Ona Tańczy Dla Mnie"). "(feat. X)" goes too, as no version. A " - " part goes only
     * when it begins or ends with a version's word: "Sha - La - La - Lady" and "Video - Killed the Radio Star" are titles of their own.
     * A part's number stays: "(Part 1)" and "(Part 2)" are two songs.
     */
    function titleParts(title) {
        let bare = String(title || '');
        let version = false;
        const namesAVersion = function (text) { return words(text).some(function (w) { return VERSION_WORDS.has(w); }); };
        // the innermost brackets first: "[The Official 2010 FIFA World Cup (TM) Song]" goes whole
        for (let before = ''; before !== bare;) {
            before = bare;
            bare = bare.replace(/\(([^()]*)\)|\[([^\[\]]*)\]/g, function (all, round, square) {
                const inner = round !== undefined ? round : square;
                if (PART.test(inner)) return ' ' + inner + ' ';   // without its brackets: not taken again
                if (namesAVersion(inner)) version = true;
                return ' ';
            });
        }
        const parts = bare.split(/\s+[-–]\s+/);
        while (parts.length > 1) {
            const last = words(parts[parts.length - 1]);
            const ends = [last[0], last[last.length - 1]];
            const isVersion = ends.some(function (w) { return VERSION_WORDS.has(w); });
            if (!isVersion && !ends.some(function (w) { return FEAT_WORDS.has(w); })) break;
            if (isVersion) version = true;
            parts.pop();
        }
        return { bare: parts.join(' - ').trim(), version: version };
    }

    /**
     * Each song once: the same artist and title, whatever the album, the version, the accents or the spaces — a guest asks for a
     * song, the DJ plays their own file of it. The song keeps the place of its first version and is shown by a title that names no
     * version, the shortest of them: the guest's pick is what the DJ reads, and "[K-Mix]" would ask for a remix.
     */
    function onceEach(tracks) {
        const byKey = new Map();
        tracks.forEach(function (track) {
            const title = titleParts(track.trackName);
            const key = words(track.artistName).join(' ') + '|' + words(title.bare || track.trackName).join(' ');
            const found = { track: track, version: title.version, length: String(track.trackName || '').length };
            const kept = byKey.get(key);
            if (!kept || (kept.version && !found.version) || (kept.version === found.version && found.length < kept.length)) {
                byKey.set(key, found);   // a Map keeps the place of the key's first entry
            }
        });
        return Array.from(byKey.values()).map(function (found) { return found.track; });
    }

    /** The words of a song: its artist, title and album — iTunes matches the album too ("grease" → the film's songs). */
    function wordsOfSong(track) {
        return words(track.artistName).concat(words(track.trackName), words(track.collectionName));
    }

    /** The words typed, each as iTunes names the artist it stands for ("zenek m" → "zenon m"): asked of iTunes as such. */
    function asITunesNames(text) {
        return text.trim().split(/\s+/).map(function (w) { return ALIAS_WORDS.get(words(w).join('')) || w; }).join(' ');
    }

    /**
     * Only the songs with every finished word ("sweet car": "sweet") in their artist, title or album — or the word iTunes names the
     * artist by ("zenek": "Zenon Martyniuk") —, when there are such: iTunes fills its answer with songs of none of them ("Calm Down"
     * for "sweet car"). When no song has them all — a typo iTunes corrected, "shakria w" — its answer stays as it is.
     */
    function withTheWords(tracks, finished) {
        if (finished.length === 0) return tracks;
        const having = tracks.filter(function (track) {
            const its = wordsOfSong(track);
            return finished.every(function (w) {
                const named = ALIAS_WORDS.get(w);
                return its.some(function (it) { return it.indexOf(w) === 0 || it === named; });
            });
        });
        return having.length > 0 ? having : tracks;
    }

    /**
     * The artist a single word being typed begins ("shak" → "Shakira", "podsia" → "Dawid Podsiadło", "ac/d" → "AC/DC"), from
     * ARTISTS: the first whose word starts so and is longer — a whole word ("imagine") iTunes finds by itself, except a typed word of
     * an alias ("zenek"), which iTunes knows as someone else's. Null when none, or the word is short.
     */
    function artistBegun(typed) {
        if (/\s$/.test(typed)) return null;
        if (/\s/.test(typed.trim())) return artistOfWords(typed);
        const fragment = words(typed).join('');
        if (fragment.length < ARTIST_MIN_CHARS) return null;
        let entry;
        if (ALIAS_WORDS.has(fragment)) {
            entry = ARTIST_ENTRIES.find(function (a) { return a.typed.indexOf(fragment) >= 0; });
        } else if (!ARTIST_ENTRIES.some(function (a) { return a.words.indexOf(fragment) >= 0; })) {
            // not a word that already is an artist's ("kombi", "queen"): iTunes finds them, Kombii is not put above Kombi
            entry = ARTIST_ENTRIES.find(function (a) {
                return a.words.some(function (w) {
                    return w.length > fragment.length && w.indexOf(fragment) === 0 && !ARTIST_SKIPPED.has(w);
                })
                    || a.joined.some(function (w) { return w.indexOf(fragment) === 0; });
            });
        }
        return entry ? { name: entry.name, fragment: fragment } : null;   // asked as iTunes names them
    }

    /**
     * The artist several words typed begin, the last still being typed ("bad bu" → Bad Bunny, "lady p" → Lady Pank, "zenek m" →
     * Zenon Martyniuk, "rolling st" → The Rolling Stones): the finished words are the name's first (or its first after "the" and
     * the like), the last begins the next. The words before alone are no help when the first is common: iTunes's 50 songs for
     * "bad" hold none of Bad Bunny's. The first on the list wins ("bad bo" → Bad Boys Blue). Not completed: a whole name typed
     * (iTunes finds it), one letter ("bad b": a title as likely), and words before of "the" and the like only ("the we": "The
     * Winner…" as likely as The Weeknd) — the words before are asked for them. A short word joins its neighbour ("gigi d'ag").
     */
    function artistOfWords(typed) {
        const parts = typed.trim().split(/\s+/);
        const finished = words(parts.slice(0, -1).join(' '));
        const fragment = words(parts[parts.length - 1]).join('');
        if (fragment.length < ARTIST_NEXT_MIN_CHARS) return null;
        if (finished.every(function (w) { return ARTIST_SKIPPED.has(w); })) return null;   // none, or only "the" and the like
        const begins = function (name) {
            for (let at = 0; at + finished.length < name.length; at++) {
                const rest = name.slice(at + finished.length);
                const isWhole = rest.length === 1 && rest[0] === fragment;
                const joined = rest.length > 1 && (rest[0].length <= 2 || rest[1].length <= 2) ? rest[0] + rest[1] : '';
                const startsNext = rest[0].indexOf(fragment) === 0 || joined.indexOf(fragment) === 0;
                if (finished.every(function (w, i) { return name[at + i] === w; }) && startsNext && !isWhole) return true;
                if (!ARTIST_SKIPPED.has(name[at])) return false;   // only "the" and the like may come before
            }
            return false;
        };
        const entry = ARTIST_ENTRIES.find(function (a) { return a.names.some(begins); });
        return entry ? { name: entry.name, fragment: fragment } : null;
    }

    /**
     * The songs of the artist the word begins (those with every word of the name in their artist: "Shakira", "Disney & Shakira"),
     * iTunes's own answer after them — the artist's first ARTIST_FIRST songs, then iTunes's own with a word starting so, then the
     * rest of the artist's: what iTunes found for the word itself is never pushed out of the list. Its other songs are the hits it
     * pads an answer for a half word with ("zene" → "All I Want for Christmas Is You"), and they would push the artist's out.
     */
    function withTheArtist(artistsSongs, itsOwn, artist) {
        const named = words(artist.name);
        const theirs = onceEach(artistsSongs.filter(function (track) {
            const its = words(track.artistName);
            return named.every(function (w) { return its.indexOf(w) >= 0; });
        }));
        const startingSo = itsOwn.filter(function (track) {
            return wordsOfSong(track).some(function (w) { return w.indexOf(artist.fragment) === 0; });
        });
        return onceEach(theirs.slice(0, ARTIST_FIRST).concat(startingSo, theirs.slice(ARTIST_FIRST))).slice(0, MAX_RESULTS);
    }

    /** Whether each of the words typed begins one of these ("american idi" of "American Idiot"). */
    function haveAll(its, typed) {
        return typed.every(function (w) { return its.some(function (it) { return it.indexOf(w) === 0; }); });
    }

    /** The words of an artist's name a guest has to type: without "the" and the like, unless there is nothing else. */
    function wordsOfName(name) {
        const all = words(name);
        const telling = all.filter(function (w) { return !ARTIST_SKIPPED.has(w); });
        return telling.length > 0 ? telling : all;
    }

    /** The words typed besides the artist's name, when all of it is typed and they may be a title; null when not. */
    function titleBeside(name, typed) {
        if (name.length === 0 || !name.every(function (w) { return typed.indexOf(w) >= 0; })) return null;   // "!!!" has no words
        const title = typed.filter(function (w) { return name.indexOf(w) < 0; });
        return title.some(function (w) { return w.length >= CATALOGUE_MIN_CHARS; }) ? title : null;
    }

    /**
     * The artist whose whole name is typed, and the words beside it, a title: the longest such name of iTunes's answers so far
     * ({@code id}), else of ARTISTS ({@code listed}: the number is still to be asked for). Null when none.
     */
    function artistTyped(typed) {
        let best = null;
        const take = function (name, found) {
            if (best && best.artist.length >= name.length) return;
            const title = titleBeside(name, typed);
            if (title) best = Object.assign({ artist: name, title: title }, found);
        };
        resultCache.forEach(function (tracks) {
            tracks.forEach(function (track) { if (track.artistId) take(wordsOfName(track.artistName), { id: track.artistId }); });
        });
        if (!best) ARTIST_ENTRIES.forEach(function (entry) { take(wordsOfName(entry.name), { listed: entry.name }); });
        return best;
    }

    /**
     * Whose song is missing in the list, and the words of its title; null when none is, or nobody knows whose:
     * - an artist and a title typed, and no suggestion is that song ("green day american idiot" → "Holiday"): someone else's with the
     *   artist's name in its title is not it, nor one by "Rage Against Power Machines" for "rage against the machine";
     * - a title typed that an album has and none of its artist's suggestions ("american idiot" → a cover): the album's own song is an
     *   explicit one then ({@code explicitOnly}: any other the search would have given).
     */
    function missingIn(shown, typed) {
        const all = words(asITunesNames(typed));
        // without the guest first, whom iTunes may not name; with them when no artist and title are left ("drake feat rihanna too good")
        const named = artistTyped(words(asITunesNames(typed.replace(FEAT_TYPED, '')))) || artistTyped(all);
        const wanted = named ? named.artist.concat(named.title) : all;
        const versionTyped = all.some(function (w) { return VERSION_WORDS.has(w); });
        const found = shown.some(function (track) {
            const its = words(track.artistName);
            return haveAll(its.concat(words(track.trackName)), wanted)
                && (versionTyped || !titleParts(track.trackName).version)   // only a remix of it is not the song
                && (!named || named.artist.every(function (w) { return its.indexOf(w) >= 0; })
                    || titleBeside(wordsOfName(track.artistName), all));   // "kult polska": Kult's, though a band Polska was found too
        });
        if (named && !found) return named;
        if (all.length < 2) return null;   // one word is too often an album's by chance
        const album = shown.find(function (track) {
            return track.artistId && haveAll(words(track.collectionName), all) && !shown.some(function (other) {
                return other.artistId === track.artistId && haveAll(words(other.trackName), all);
            });
        });
        return album ? { id: album.artistId, title: all, explicitOnly: true } : null;
    }

    /** The words already finished: before the word being typed, or all of them after a space; none of a single word being typed. */
    function finishedWords(typed, begun) {
        if (begun) return words(begun.stem);
        return /\s$/.test(typed) ? words(typed) : [];
    }

    function cacheSet(key, value) {
        if (resultCache.size >= CACHE_MAX_SIZE) {
            // Evict the oldest (first-inserted) entry
            resultCache.delete(resultCache.keys().next().value);
        }
        resultCache.set(key, value);
    }

    function libraryCacheSet(key, value) {
        if (libraryCache.size >= LIBRARY_CACHE_MAX) {
            libraryCache.delete(libraryCache.keys().next().value);
        }
        libraryCache.set(key, value);
    }

    /** iTunes's answer from the Polish store; null when it refused or failed. Throws only when cancelled. */
    async function askITunes(address, params, signal) {
        const askedAt = Date.now();
        if (askedAt < itunesQuietUntil) return null;   // iTunes refused a moment ago
        const url = new URL(address);
        Object.keys(params).forEach(function (name) { url.searchParams.set(name, String(params[name])); });
        url.searchParams.set('country', STORE);
        try {
            const response = await fetch(url, { signal: signal });
            itunesFailedAt = 0;
            if (!response.ok) {
                if (response.status === 403 || response.status === 429) itunesQuietUntil = Date.now() + ITUNES_PAUSE_MS;
                return null;
            }
            const data = await response.json();
            return (data.results || []).filter(Boolean);   // an empty entry among them would stop all that reads the songs
        } catch (err) {
            if (err.name === 'AbortError') throw err;
            console.warn('[Autocomplete] iTunes API error:', err);
            // its refusal (429) comes without the CORS header: the browser tells only that the ask failed, as when the Wi-Fi drops for a
            // moment. So it counts as refused when what the guest types next fails too, not the asks of the same words (they come at once)
            if (itunesFailedAt && askedAt > itunesFailedAt + DEBOUNCE_MS) itunesQuietUntil = Date.now() + ITUNES_PAUSE_MS;
            else if (!itunesFailedAt) itunesFailedAt = Date.now();
            return null;
        }
    }

    /** So many of an artist's songs, asked for once — not cancelled when the guest types on: the next letters need them too. [] on an error. */
    function catalogueOf(artistId, limit) {
        const key = limit + '|' + artistId;
        if (!catalogues.has(key)) {
            if (catalogues.size >= CATALOGUES_KEPT) catalogues.delete(catalogues.keys().next().value);
            catalogues.set(key, askITunes(ITUNES_LOOKUP, { id: artistId, entity: 'song', limit: limit }).then(function (results) {
                if (!results) catalogues.delete(key);   // refused or failed: asked again
                return (results || []).filter(function (one) { return one.trackName; });   // the first is the artist
            }));
        }
        return catalogues.get(key);
    }

    /** A suggestion as our server reads a song: "Artist - Title". */
    function songOf(track) {
        return (track.artistName || '') + ' - ' + (track.trackName || '');
    }

    // -------------------------------------------------------------------------
    // Module-level debounce utility — standard pattern with own timer closure.
    // -------------------------------------------------------------------------
    function debounce(fn, ms) {
        let timer = null;
        return function (...args) {
            clearTimeout(timer);
            timer = setTimeout(() => fn.apply(this, args), ms);
        };
    }

    // -------------------------------------------------------------------------
    // Utility: XSS-safe HTML escaping
    // -------------------------------------------------------------------------
    function escapeHtml(str) {
        return String(str)
            .replace(/&/g, '&amp;')
            .replace(/</g, '&lt;')
            .replace(/>/g, '&gt;')
            .replace(/"/g, '&quot;');
    }

    // -------------------------------------------------------------------------
    // Factory: one independent autocomplete instance per input element
    // -------------------------------------------------------------------------
    function createInstance(input) {
        const dropdownId = (input.id || 'ac-' + Math.random().toString(36).slice(2)) + '-dropdown';

        let dropdown          = null;
        let activeIndex       = -1;
        let currentController = null;
        let touchingDropdown  = false; // true while a touch sequence is on the dropdown
        let itemsMade         = 0;     // each suggestion an id of its own
        let movedAt           = -MOVED_MS;   // when the list last moved down (addToDropdown)
        const listName        = input.dataset.suggestionsLabel || 'Song suggestions';   // for a screen reader, as the two below
        const status          = unseen('status');   // the song that came after the list (announce)
        const hint            = input.dataset.suggestionsHint ? hintLine(input.dataset.suggestionsHint) : null;
        const libraryUrl      = input.dataset.libraryUrl || null;    // the DJ's library to ask (V58), none: suggestions unmarked
        const libraryLabel    = input.dataset.libraryLabel || '';

        /** Words for a screen reader alone, beside the field. */
        function unseen(name) {
            const element = document.createElement('span');
            element.id = dropdownId + '-' + name;
            element.className = 'visually-hidden';
            input.parentElement.appendChild(element);
            return element;
        }

        /** The line under the suggestions. For the eyes: a list box has only options, so to a screen reader its words describe the field. */
        function hintLine(text) {
            const description = unseen('hint');
            description.textContent = text;
            input.setAttribute('aria-describedby', ((input.getAttribute('aria-describedby') || '') + ' ' + description.id).trim());
            const line = document.createElement('div');
            line.className = 'song-autocomplete-hint';
            line.setAttribute('aria-hidden', 'true');
            line.textContent = text;
            line.addEventListener('mousedown', function (e) { e.preventDefault(); });   // the field keeps the focus
            line.addEventListener('click', function () {
                closeDropdown();
                input.focus();
            });
            return line;
        }

        // --- Build dropdown element and append into input's wrapper ---
        function buildDropdown() {
            // the wrapper is positioned by the .song-autocomplete-wrapper class
            dropdown = document.createElement('div');
            dropdown.id        = dropdownId;
            dropdown.className = 'song-autocomplete-dropdown';
            dropdown.setAttribute('role', 'listbox');
            dropdown.setAttribute('aria-label', listName);
            input.parentElement.appendChild(dropdown);
        }

        // --- One ask of iTunes (with cache): its songs, [] on an error, null when cancelled ---
        async function ask(term, limit, signal) {
            const key = limit + '|' + term;
            // Serve from cache when available — avoids redundant API calls
            if (resultCache.has(key)) {
                return resultCache.get(key);
            }
            try {
                const results = await askITunes(ITUNES_SEARCH, { term: term, media: 'music', entity: 'song', limit: limit }, signal);
                if (results) cacheSet(key, results);
                return results || [];
            } catch (err) {
                return null;   // cancelled — ignore
            }
        }

        // --- The suggestions for what was typed: the songs of the word begun first, then iTunes's own, each once ---
        async function fetchSuggestions(typed) {
            // a query asked before is not wanted any more, whatever answers this one
            if (currentController) currentController.abort();
            currentController = new AbortController();
            const signal = currentController.signal;
            const query = typed.trim();
            // the artist the words begin, else the words before the one begun: never both, two asks at most at a time
            const artist = artistBegun(typed);
            const begun = wordBegun(typed);
            const finished = finishedWords(typed, begun);
            // both at once: the list waits for the slower of two parallel asks, not for one after the other
            const answers = await Promise.all([ask(query, WHOLE_LIMIT, signal),
                begun && !artist ? ask(asITunesNames(begun.stem), STEM_LIMIT, signal) : [],
                artist ? ask(artist.name, ARTIST_LIMIT, signal) : []]);
            if (answers[0] === null || answers[1] === null || answers[2] === null) return null;
            // iTunes's own answer with the finished words ("lady pa": not "Panic! At The Disco")
            if (artist) return withTheDjsFirst(withTheArtist(answers[2], withTheWords(answers[0], finished), artist), signal);
            // the songs whose title has a word starting so, then those whose artist has ("da" → "Dai Dai", then "David Guetta")
            const starts = function (text) {
                return words(text).some(function (w) { return w.indexOf(begun.fragment) === 0; });
            };
            const byTitle = begun ? answers[1].filter(function (track) { return starts(track.trackName); }) : [];
            const byArtist = begun ? answers[1].filter(function (track) { return !starts(track.trackName) && starts(track.artistName); }) : [];
            const found = withTheWords(byTitle.concat(byArtist, answers[0]), finished);
            return withTheDjsFirst(onceEach(found).slice(0, MAX_RESULTS), signal);
        }

        /**
         * The suggestions with the songs the DJ has first, marked (djHas), each part in its order (V58); as they are without a library
         * to ask, or when its answer is slow or fails. Null when the query was cancelled meanwhile.
         */
        async function withTheDjsFirst(tracks, signal) {
            if (!libraryUrl || tracks.length === 0) return tracks;
            const songs = tracks.map(songOf);
            const unknown = songs.filter(function (song) { return !libraryCache.has(libraryUrl + '|' + song); });
            if (unknown.length > 0) {
                const url = new URL(libraryUrl, location.href);
                unknown.forEach(function (song) { url.searchParams.append('song', song); });
                const wait = new AbortController();
                const stop = function () { wait.abort(); };
                const timer = setTimeout(stop, LIBRARY_WAIT_MS);
                signal.addEventListener('abort', stop);
                try {
                    const response = await fetch(url, { signal: wait.signal, headers: { Accept: 'application/json' } });
                    const have = response.ok ? await response.json() : null;
                    if (Array.isArray(have)) {
                        unknown.forEach(function (song, i) { libraryCacheSet(libraryUrl + '|' + song, have[i] === true); });
                    }
                } catch (err) {
                    // too slow, cancelled or failed: the suggestions unmarked — asked again with the next query
                } finally {
                    clearTimeout(timer);
                    signal.removeEventListener('abort', stop);
                }
            }
            if (signal.aborted) return null;
            const marked = tracks.map(function (track, i) {
                return Object.assign({}, track, { djHas: libraryCache.get(libraryUrl + '|' + songs[i]) === true });
            });
            return marked.filter(function (track) { return track.djHas; })
                .concat(marked.filter(function (track) { return !track.djHas; }));
        }

        /** The songs the guest typed and the list does not have (missingIn), from their artist's own; none when none is missing. */
        async function missingSongs(shown, typed, signal) {
            const missing = missingIn(shown, typed);
            if (!missing) return [];
            let artistId = missing.id;
            if (!artistId) {
                const name = words(missing.listed).join(' ');
                const theirs = (await ask(missing.listed, ARTIST_LIMIT, signal) || []).find(function (track) {
                    return track.artistId && words(track.artistName).join(' ') === name;
                });
                if (!theirs) return [];
                artistId = theirs.artistId;
            }
            const asked = function (track) {
                return haveAll(words(track.trackName), missing.title) && (!missing.explicitOnly || track.trackExplicitness === 'explicit')
                    && !shown.some(function (other) { return songOf(other) === songOf(track); });
            };
            // the sooner the song comes, the fewer guests have scrolled the list by then (addToDropdown)
            const first = await catalogueOf(artistId, CATALOGUE_FIRST);
            let songs = first.filter(asked);
            if (songs.length === 0 && first.length >= CATALOGUE_FIRST && !signal.aborted) {   // fewer: these are all, or the ask failed
                songs = (await catalogueOf(artistId, CATALOGUE_LIMIT)).filter(asked);
            }
            return await withTheDjsFirst(onceEach(songs).slice(0, CATALOGUE_SHOWN), signal) || [];
        }

        // --- Render results ---
        function renderDropdown(results, typed) {
            closeDropdown();
            const withHint = hint && !NAMED.test(typed);
            if (results.length === 0 && !withHint) return;
            results.forEach(function (track) { dropdown.appendChild(itemOf(track)); });
            if (withHint) dropdown.appendChild(hint);
            dropdown.classList.add('is-open');
            dropdown.scrollTop = 0;   // emptied and filled at once, it stays where the guest scrolled the list before it
            input.setAttribute('aria-expanded', String(results.length > 0));   // the line alone is no list to choose from
        }

        /**
         * The songs that came after the list: first, as what the guest typed — but at the end once they are choosing (a suggestion
         * chosen with the arrows, a finger or the mouse on the list, the list scrolled): nothing may move under them. A finger on its
         * way to the list is not seen: a tap right after the move picks nothing (MOVED_MS) rather than another song.
         */
        function addToDropdown(tracks) {
            const items = dropdown.querySelectorAll('.song-autocomplete-item');
            const choosing = activeIndex >= 0 || touchingDropdown || dropdown.scrollTop > 0 || dropdown.matches(':hover');
            const before = choosing && items.length > 0 ? items[items.length - 1].nextSibling : dropdown.firstChild;
            tracks.forEach(function (track) { dropdown.insertBefore(itemOf(track), before); });
            if (!choosing) {
                movedAt = performance.now();
                Array.from(items).slice(MAX_RESULTS - tracks.length).forEach(function (item) { item.remove(); });
            }
            input.setAttribute('aria-expanded', 'true');
        }

        /** Says to a screen reader which songs came after the list: they are not read out by themselves. Gone with the list. */
        function announce(tracks) {
            status.textContent = listName + ': ' + tracks.map(labelOf).join(', ');
        }

        /** A suggestion as the field gets it: "Artist – Title". */
        function labelOf(track) {
            return [track.artistName, track.trackName].filter(Boolean).join(' \u2013 ');
        }

        /** One suggestion of the list. */
        function itemOf(track) {
            const artist = track.artistName || '';
            const title  = track.trackName  || '';
            const label  = labelOf(track);

            const item = document.createElement('div');
            item.className = 'song-autocomplete-item';
            item.id = dropdownId + '-' + itemsMade++;
            item.setAttribute('role',       'option');
            item.setAttribute('aria-selected', 'false');
            item.setAttribute('data-label', label);

            // "✓ DJ ma" (V58) at the start of the artist's part: on a phone the artist has a line of its own, on a wide screen a long
            // title is cut at its end — never the mark
            const djHas = track.djHas ? `<span class="ac-library">${escapeHtml(libraryLabel)}</span> ` : '';
            if (track.djHas) item.classList.add('is-djs');
            item.innerHTML =
                `<span class="ac-artist">${djHas}${escapeHtml(artist)}</span>` +
                `<span class="ac-sep"> \u2013 </span>` +
                `<span class="ac-title">${escapeHtml(title)}</span>`;

            const pick = function () { if (performance.now() - movedAt >= MOVED_MS) selectItem(label); };

            // Desktop: mousedown fires before blur — preventDefault keeps focus
            item.addEventListener('mousedown', (e) => {
                e.preventDefault();
                pick();
            });

            // Mobile: click fires after blur, but the touchingDropdown flag
            // (set on the dropdown container) prevents closeDropdown during
            // the touch sequence, so click still finds the dropdown open.
            item.addEventListener('click', pick);
            return item;
        }

        // --- Select item ---
        function selectItem(label) {
            input.value = label;
            // the guests' forms tell the server which words were a pick (GuestRequestService), other forms have no such field
            const picked = input.form && input.form.elements.picked;
            if (picked) picked.value = label;
            closeDropdown();
            input.focus();
        }

        // --- Close dropdown ---
        function closeDropdown() {
            if (dropdown) {
                dropdown.classList.remove('is-open');
                dropdown.innerHTML = '';
            }
            activeIndex = -1;
            status.textContent = '';
            input.setAttribute('aria-expanded', 'false');
            input.removeAttribute('aria-activedescendant');
        }

        // --- Keyboard navigation ---
        function handleKeydown(e) {
            if (!dropdown || !dropdown.classList.contains('is-open')) return;
            if (e.key === 'Escape') closeDropdown();
            const items = dropdown.querySelectorAll('.song-autocomplete-item');
            if (!items.length) return;

            switch (e.key) {
                case 'ArrowDown':
                    e.preventDefault();
                    activeIndex = (activeIndex + 1) % items.length;
                    updateActiveItem(items);
                    break;
                case 'ArrowUp':
                    e.preventDefault();
                    activeIndex = (activeIndex - 1 + items.length) % items.length;
                    updateActiveItem(items);
                    break;
                case 'Enter':
                    if (activeIndex >= 0 && items[activeIndex]) {
                        e.preventDefault();
                        selectItem(items[activeIndex].getAttribute('data-label'));
                    }
                    break;
            }
        }

        function updateActiveItem(items) {
            items.forEach((item, idx) => {
                item.classList.toggle('is-active', idx === activeIndex);
                item.setAttribute('aria-selected', String(idx === activeIndex));
            });
            if (activeIndex >= 0) {
                input.setAttribute('aria-activedescendant', items[activeIndex].id);
                items[activeIndex].scrollIntoView({ block: 'nearest' });
            }
        }

        // --- Debounced input handler ---
        const onInput = debounce(async function () {
            const query = input.value.trim();
            if (query.length < MIN_CHARS) {
                if (currentController) currentController.abort();   // its answer is for a field that says something else now
                closeDropdown();
                return;
            }
            const typed = input.value;
            const results = await fetchSuggestions(typed);
            if (results === null) return; // aborted request — keep current dropdown
            // an answer to an old question: the guest typed on meanwhile, or moved on — the blur closed the list, and a list opened
            // under a field without the focus would hang there until a tap elsewhere
            const stillAsked = function () { return input.value.trim() === query && document.activeElement === input; };
            if (!stillAsked()) return;
            renderDropdown(results, typed);
            const opened = dropdown.classList.contains('is-open');
            const missing = await missingSongs(results, typed, currentController.signal);
            if (missing.length === 0 || !stillAsked()) return;
            if (opened && !dropdown.classList.contains('is-open')) return;   // the guest closed it meanwhile
            if (opened) addToDropdown(missing);
            else renderDropdown(missing, typed);
            announce(missing);
        }, DEBOUNCE_MS);

        // --- Close on outside click/touch ---
        // a named function, so that it can be removed when the input leaves the page
        function onDocumentClick(e) {
            if (dropdown && !dropdown.contains(e.target) && e.target !== input) {
                closeDropdown();
            }
        }

        // Cleanup: remove global listener when input is detached (MutationObserver)
        const observer = new MutationObserver(() => {
            if (!document.contains(input)) {
                document.removeEventListener('click', onDocumentClick);
                observer.disconnect();
            }
        });
        observer.observe(document.body, { childList: true, subtree: true });

        // --- Wire up ---
        buildDropdown();
        status.setAttribute('role', 'status');

        // Mobile: track whether a touch is happening inside the dropdown.
        // This prevents the blur handler from closing the dropdown before
        // the click event on the item fires.  Does NOT call preventDefault(),
        // so native scrolling inside the dropdown works normally.
        dropdown.addEventListener('touchstart', () => { touchingDropdown = true; }, { passive: true });
        dropdown.addEventListener('touchend',   () => { touchingDropdown = false; }, { passive: true });
        dropdown.addEventListener('touchcancel',() => { touchingDropdown = false; }, { passive: true });

        input.setAttribute('autocomplete',      'off');
        input.setAttribute('role',              'combobox');
        input.setAttribute('aria-autocomplete', 'list');
        input.setAttribute('aria-haspopup',     'listbox');
        input.setAttribute('aria-controls',     dropdownId);
        input.setAttribute('aria-expanded',     'false');

        input.addEventListener('input',   onInput);
        input.addEventListener('keydown', handleKeydown);
        input.addEventListener('blur',    () => {
            // Delay close so that click/mousedown on an item can fire first.
            // If a touch sequence is active on the dropdown, wait longer for
            // the click event to complete (touchend → click).
            setTimeout(closeDropdown, touchingDropdown ? 300 : 150);
        });
        document.addEventListener('click', onDocumentClick);
    }

    // -------------------------------------------------------------------------
    // Auto-discover all inputs with data-autocomplete="songs"
    // -------------------------------------------------------------------------
    function init() {
        document.querySelectorAll('input[data-autocomplete="songs"]').forEach(createInstance);
    }

    if (document.readyState === 'loading') {
        document.addEventListener('DOMContentLoaded', init);
    } else {
        init(); // script loaded after DOM is ready (defer / bottom of body)
    }

})();
