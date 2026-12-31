// THE SONGS ITUNES'S SEARCH LEAVES OUT (song-autocomplete.js): it gives no song marked explicit — "american idiot" finds a cover, not
// Green Day's —, the artist's own songs (/lookup) have it. The list opens as fast as before and the song asked for comes to it later;
// the artist is asked only when the title is missing, once. Under the list a line says that a song may be typed too.
// iTunes is answered by the scenario (its host is blocked by the CSP before the network).
(function () {
    /** iTunes: the search answers at once by its term, an artist's songs wait for the scenario. `songs`: [artist, title, album, explicit]. */
    const iTunes = function (byTerm, ids) {
        const asked = { terms: [], artists: [] };
        const original = window.fetch;
        const answer = function (songs, status) {
            return new Response(JSON.stringify({ results: songs.map(function (song) {
                return song && { wrapperType: 'track', artistName: song[0], trackName: song[1], collectionName: song[2] || song[1],
                    trackExplicitness: song[3] ? 'explicit' : 'notExplicit', artistId: ids[song[0]] };
            }) }), { status: status || 200, headers: { 'Content-Type': 'application/json' } });
        };
        window.fetch = function (resource) {
            const url = new URL(String(resource && resource.url ? resource.url : resource), location.href);
            if (url.hostname !== 'itunes.apple.com') return original.apply(this, arguments);
            if (url.pathname === '/search') {
                asked.terms.push(url.searchParams.get('term'));
                return Promise.resolve(answer(byTerm[url.searchParams.get('term')] || []));
            }
            return new Promise(function (resolve) {
                asked.artists.push({ id: url.searchParams.get('id'), url: url, answer: function (songs, status) { resolve(answer(songs, status)); } });
            });
        };
        return asked;
    };
    const IDS = { 'Green Day': 954266, '5 Seconds of Summer': 538811449, 'Wilki': 7, 'Taco Hemingway': 9, 'Taco Hemingway & Quebonafide': 10,
        'Astiyan': 11, 'Rage Against the Machine': 12, 'Rage Against Power Machines': 13, 'Kult': 14, 'Polska': 15, 'Travis Scott': 16,
        'Drake': 17, 'Rihanna': 18, 'Queen': 19 };
    const QUEENS = ['Bohemian Rhapsody', 'We Will Rock You', 'Radio Ga Ga', 'Innuendo', 'Somebody to Love', 'Bicycle Race', 'Under Pressure',
        'Flash'].map(function (title) { return ['Queen', title]; });   // as many as the list shows
    const HOLIDAY = ['Green Day', 'Holiday', 'American Idiot'];
    const COVER = ['5 Seconds of Summer', 'American Idiot', 'Amnesia - EP'];
    const ORIGINAL = ['Green Day', 'American Idiot', 'American Idiot', true];
    const field = function () { return document.getElementById('songInput'); };
    const type = function (text) {
        field().focus();
        field().value = text;
        field().dispatchEvent(new Event('input', { bubbles: true }));
    };
    const press = function (key) { field().dispatchEvent(new KeyboardEvent('keydown', { key: key, bubbles: true, cancelable: true })); };
    const list = function () { return document.querySelector('.song-autocomplete-dropdown'); };
    const open = function () { return list().classList.contains('is-open'); };
    const shown = function () {
        return Array.prototype.map.call(document.querySelectorAll('.song-autocomplete-item'), function (item) { return item.dataset.label; });
    };

    S2P.scenario({
        name: 'song-suggestions-catalogue',
        title: 'the artist and an explicit title typed: the list opens with what iTunes found, and the song itself comes first when the artist\'s songs do; they are asked once, the next letters ask nothing',
        page: 'guest',
        run: async function (t) {
            const asked = iTunes({ 'green day american idiot': [HOLIDAY], 'green day american idio': [HOLIDAY] }, IDS);
            type('green day american idio');
            await t.waitFor(open, 'the list, not waiting for the artist\'s songs', 3000);
            t.step('iTunes\'s own answer at once', shown(), ['Green Day – Holiday']);
            await t.waitFor(function () { return asked.artists.length === 1; }, 'the artist\'s songs asked for', 3000);
            t.step('by the artist\'s number, from the Polish store', ['id', 'entity', 'country'].map(function (name) {
                return asked.artists[0].url.searchParams.get(name);
            }), ['954266', 'song', 'PL']);

            type('green day american idiot');   // the guest types on while they are on the way
            await t.sleep(500);
            asked.artists[0].answer([['Green Day', 'Basket Case'], ORIGINAL, ['Green Day', 'American Idiot (Live)', 'Bullet', true]]);
            await t.waitFor(function () { return shown().length === 2; }, 'the song itself', 3000);
            t.step('the song asked for first, once, without the artist\'s others', shown(), ['Green Day – American Idiot', 'Green Day – Holiday']);
            document.querySelector('.song-autocomplete-item').click();
            t.step('a tap meant for the one that was there a moment ago picks nothing', [field().value, open()], ['green day american idiot', true]);
            type('green day american idio');
            await t.sleep(1000);
            t.step('from memory: asked once', [asked.artists.length, shown()[0]], [1, 'Green Day – American Idiot']);
            document.querySelector('.song-autocomplete-item').click();
            t.step('picked as any other', [field().value, open()], ['Green Day – American Idiot', false]);
        }
    });

    S2P.scenario({
        name: 'song-suggestions-catalogue-first-songs',
        title: 'an artist\'s first 50 songs are asked for, all of them only when the song is not there and there are more: not when these are all, when the ask failed, or when the guest has gone on',
        page: 'guest',
        run: async function (t) {
            const others = function (artist, count) {
                return Array.from({ length: count }, function (_, i) { return [artist, 'Song ' + (i + 1)]; });
            };
            const asked = iTunes({ 'green day american idiot': [HOLIDAY], 'queen killer': QUEENS.slice(0, 2), 'wilki eli': [['Wilki', 'Baśka']],
                'kult arahja': [['Kult', 'Polska']] }, IDS);
            const asks = function () {
                return asked.artists.map(function (ask) { return ask.id + ': ' + ask.url.searchParams.get('limit'); });
            };
            type('green day american idiot');
            await t.waitFor(function () { return asked.artists.length === 1; }, 'the artist\'s songs asked for', 3000);
            t.step('the first ones, which iTunes gives sooner', asks(), ['954266: 50']);
            asked.artists[0].answer(others('Green Day', 50));
            await t.waitFor(function () { return asked.artists.length === 2; }, 'not there: all of them asked for', 3000);
            t.step('as many as iTunes gives', asks()[1], '954266: 200');
            asked.artists[1].answer(others('Green Day', 60).concat([ORIGINAL]));
            await t.waitFor(function () { return shown().length === 2; }, 'the song', 3000);
            t.step('the song first', shown(), ['Green Day – American Idiot', 'Green Day – Holiday']);

            type('queen killer');
            await t.waitFor(function () { return asked.artists.length === 3; }, 'the next artist asked', 3000);
            asked.artists[2].answer(others('Queen', 49));
            await t.sleep(300);
            type('wilki eli');
            await t.waitFor(function () { return asked.artists.length === 4; }, 'the next artist asked', 3000);
            asked.artists[3].answer([], 500);
            await t.sleep(300);
            type('kult arahja');
            await t.waitFor(function () { return asked.artists.length === 5; }, 'the next artist asked', 3000);
            type('');
            await t.sleep(400);
            asked.artists[4].answer(others('Kult', 50));
            await t.sleep(400);
            t.step('no more asked for: 49 are all there are; an error; the field emptied meanwhile', asks().slice(2), ['19: 50', '7: 50', '14: 50']);
        }
    });

    S2P.scenario({
        name: 'song-suggestions-catalogue-album',
        title: 'the title alone, found as a cover and as an album: the album\'s artist is asked for the title song, and only an explicit one comes — what is not explicit the search had',
        page: 'guest',
        run: async function (t) {
            const asked = iTunes({ 'american idiot': [HOLIDAY, COVER] }, IDS);
            type('american idiot');
            await t.waitFor(function () { return asked.artists.length === 1; }, 'the album\'s artist asked', 3000);
            t.step('Green Day, not the cover\'s', asked.artists[0].id, '954266');
            asked.artists[0].answer([['Green Day', 'American Idiot Medley'], ORIGINAL]);
            await t.waitFor(function () { return shown().length === 3; }, 'the original', 3000);
            t.step('the original over the cover', shown(), ['Green Day – American Idiot', 'Green Day – Holiday', '5 Seconds of Summer – American Idiot']);
        }
    });

    S2P.scenario({
        name: 'song-suggestions-catalogue-remix',
        title: 'iTunes found only a remix: the song itself is asked for as well, and comes over it. A version typed is what was found; one the artist has no other of is not shown twice',
        page: 'guest',
        run: async function (t) {
            const remix = ['Wilki', 'Baśka (Club Remix)'];
            const asked = iTunes({ 'wilki baska': [remix, ['Wilki', 'Urke']], 'wilki baska remix': [remix],
                'wilki eli': [['Wilki', 'Eli (Live)']] }, IDS);
            type('wilki baska remix');
            await t.waitFor(open, 'the remix', 3000);
            await t.sleep(300);
            t.step('the remix typed: nothing is missing', asked.artists.length, 0);
            type('wilki baska');
            await t.waitFor(function () { return asked.artists.length === 1; }, 'the artist asked', 3000);
            asked.artists[0].answer([remix, ['Wilki', 'Baśka', 'Greatest Hits', true], ['Wilki', 'Eli (Live)']]);
            await t.waitFor(function () { return shown().length === 3; }, 'the song itself', 3000);
            t.step('the song over the remix', shown(), ['Wilki – Baśka', 'Wilki – Baśka (Club Remix)', 'Wilki – Urke']);
            type('wilki eli');
            await t.waitFor(function () { return shown()[0] === 'Wilki – Eli (Live)'; }, 'the live one', 3000);
            await t.sleep(300);
            t.step('the artist has it live only: once', shown(), ['Wilki – Eli (Live)']);
        }
    });

    S2P.scenario({
        name: 'song-suggestions-catalogue-cover',
        title: 'someone else\'s song with the artist\'s name in its title, or by a band named nearly so, is not the song asked for: the artist typed is asked all the same',
        page: 'guest',
        run: async function (t) {
            const asked = iTunes({ 'Green Day - American Idiot': [['Astiyan', 'Green day American idiot'], HOLIDAY],
                'rage against the machine killing in the name': [['Rage Against Power Machines', 'Killing in the Name'],
                    ['Rage Against the Machine', 'Killing in the Name (Live)']],
                'kult polska': [['Polska', 'Lato'], ['Kult', 'Polska']] }, IDS);
            type('kult polska');
            await t.waitFor(open, 'the list', 3000);
            await t.sleep(300);
            t.step('the song there, though there is a band named as its title: nothing is missing', asked.artists.length, 0);
            type('Green Day - American Idiot');
            await t.waitFor(function () { return asked.artists.length === 1; }, 'the artist asked', 3000);
            asked.artists[0].answer([ORIGINAL]);
            await t.waitFor(function () { return shown().length === 3; }, 'the original', 3000);
            t.step('the original first', shown(), ['Green Day – American Idiot', 'Astiyan – Green day American idiot', 'Green Day – Holiday']);
            type('rage against the machine killing in the name');
            await t.waitFor(function () { return asked.artists.length === 2; }, 'the artist asked, not the band named nearly so', 3000);
            t.step('its number', asked.artists[1].id, '12');
        }
    });

    S2P.scenario({
        name: 'song-suggestions-catalogue-feat',
        title: 'a guest of the song typed ("feat. Drake"), after the title or before it: the song is found by its artist and title, whether iTunes names the guest or not',
        page: 'guest',
        run: async function (t) {
            const asked = iTunes({ 'travis scott sicko mode feat drake': [['Travis Scott', 'goosebumps']],
                'Drake feat. Rihanna - Too Good': [['Rihanna', 'Umbrella'], ['Drake', 'One Dance']],
                'wilki baśka feat ktoś': [['Wilki', 'Baśka']] }, IDS);
            type('wilki baśka feat ktoś');
            await t.waitFor(open, 'the list', 3000);
            await t.sleep(300);
            t.step('the song there without its guest: nothing is missing', asked.artists.length, 0);
            type('travis scott sicko mode feat drake');
            await t.waitFor(function () { return asked.artists.length === 1; }, 'the artist asked', 3000);
            asked.artists[0].answer([['Travis Scott', 'SICKO MODE', 'ASTROWORLD', true]]);
            await t.waitFor(function () { return shown().length === 2; }, 'the song', 3000);
            t.step('found without its guest', shown()[0], 'Travis Scott – SICKO MODE');
            type('Drake feat. Rihanna - Too Good');
            await t.waitFor(function () { return asked.artists.length === 2; }, 'the artist asked', 3000);
            t.step('the artist, not the guest', asked.artists[1].id, '17');
            asked.artists[1].answer([['Drake', 'Too Good (feat. Rihanna)', 'Views', true]]);
            await t.waitFor(function () { return shown().length === 3; }, 'the song', 3000);
            t.step('the guest typed before the title', shown()[0], 'Drake – Too Good (feat. Rihanna)');
        }
    });

    S2P.scenario({
        name: 'song-suggestions-catalogue-full-list',
        title: 'a full list and many songs of the artist with the word typed: three of them come, the list stays as long as it was',
        page: 'guest',
        run: async function (t) {
            const asked = iTunes({ 'queen killer': QUEENS }, IDS);
            type('queen killer');
            await t.waitFor(function () { return asked.artists.length === 1; }, 'the artist asked', 3000);
            t.step('a full list', shown().length, 8);
            asked.artists[0].answer(['Killer Queen', 'Killer One', 'Killer Two', 'Killer Three', 'Killer Four'].map(function (title) {
                return ['Queen', title, 'Sheer Heart Attack', true];
            }));
            await t.waitFor(function () { return shown()[0] === 'Queen – Killer Queen'; }, 'the songs', 3000);
            t.step('three, then iTunes\'s own', shown().slice(0, 4),
                ['Queen – Killer Queen', 'Queen – Killer One', 'Queen – Killer Two', 'Queen – Bohemian Rhapsody']);
            t.step('no longer than before', shown().length, 8);
        }
    });

    S2P.scenario({
        name: 'song-suggestions-catalogue-looking',
        title: 'the guest scrolled the list, or has the mouse over it: the song that comes later goes to the end; the next list starts from its top',
        page: 'guest',
        viewport: '390,844',
        run: async function (t) {
            const asked = iTunes({ 'queen killer': QUEENS, 'queen kille': QUEENS }, IDS);
            type('queen killer');
            await t.waitFor(function () { return asked.artists.length === 1; }, 'the artist asked', 3000);
            list().scrollTop = 60;
            asked.artists[0].answer([['Queen', 'Killer Queen', 'Sheer Heart Attack', true]]);
            await t.waitFor(function () { return shown().length === 9; }, 'the song', 3000);
            t.step('scrolled: at the end, the list where it was', [shown()[0], shown()[8], list().scrollTop],
                ['Queen – Bohemian Rhapsody', 'Queen – Killer Queen', 60]);
            type('queen kille');
            await t.waitFor(function () { return shown().length === 8; }, 'the next list, the song from memory', 3000);
            t.step('typed on: a new list, from its top, the song first', [shown()[0], list().scrollTop], ['Queen – Killer Queen', 0]);
            const matches = list().matches;
            list().matches = function (selector) { return selector === ':hover' || matches.call(this, selector); };   // no mouse here
            type('queen killer');
            await t.waitFor(function () { return shown().length === 9; }, 'the song, from memory', 3000);
            t.step('the mouse over it: at the end', shown()[8], 'Queen – Killer Queen');
        }
    });

    S2P.scenario({
        name: 'song-suggestions-catalogue-asked-again',
        title: 'the artist\'s songs did not come (an error of iTunes): asked for again with the next letter',
        page: 'guest',
        run: async function (t) {
            const wilki = [['Wilki', 'Baśka']];
            const asked = iTunes({ 'wilki eli': wilki, 'wilki elia': wilki }, IDS);
            type('wilki eli');
            await t.waitFor(function () { return asked.artists.length === 1; }, 'the artist asked', 3000);
            asked.artists[0].answer([], 500);
            await t.sleep(200);
            type('wilki elia');
            await t.waitFor(function () { return asked.artists.length === 2; }, 'the artist asked again', 3000);
            asked.artists[1].answer([['Wilki', 'Eliasz', 'Eliasz', true]]);
            await t.waitFor(function () { return shown().length === 2; }, 'the song', 3000);
            t.step('the song', shown()[0], 'Wilki – Eliasz');
        }
    });

    S2P.scenario({
        name: 'song-suggestions-odd-answers',
        title: 'iTunes answers with an empty entry, and a title with HTML in it: the title is text, and the missing song comes all the same',
        page: 'guest',
        run: async function (t) {
            const html = '<img src="x" alt="oops"> & "Baśka"';
            const asked = iTunes({ 'wilki eli': [null, ['Wilki', html]] }, IDS);
            type('wilki eli');
            await t.waitFor(open, 'the list', 3000);
            t.step('the title as text', [list().querySelectorAll('img').length, list().querySelector('.ac-title').textContent, shown()[0]],
                [0, html, 'Wilki – ' + html]);
            await t.waitFor(function () { return asked.artists.length === 1; }, 'the artist asked', 3000);
            asked.artists[0].answer([null, ['Wilki', 'Eli', 'Eli', true]]);
            await t.waitFor(function () { return shown().length === 2; }, 'the song', 3000);
            t.step('the song', shown()[0], 'Wilki – Eli');
        }
    });

    S2P.scenario({
        name: 'song-suggestions-read-out',
        title: 'for a screen reader: that a song may be typed is the field\'s description, the list has a name in the page\'s language, and a song that comes later is said',
        page: 'guest',
        run: async function (t) {
            const asked = iTunes({ 'green day american idiot': [HOLIDAY] }, IDS);
            const described = field().getAttribute('aria-describedby').split(' ').map(function (id) { return document.getElementById(id).textContent; });
            t.step('the field\'s own help, then the line', [described[0], described[1]],
                [document.getElementById('songInputHelp').textContent, 'Nie ma jej? Wpisz: Wykonawca – Tytuł']);
            t.step('the list\'s name', list().getAttribute('aria-label'), 'Podpowiedzi piosenek');
            const said = function () { return document.querySelector('.song-autocomplete-wrapper [role="status"]').textContent; };
            type('green day american idiot');
            await t.waitFor(function () { return asked.artists.length === 1; }, 'the artist asked', 3000);
            t.step('the list itself is not said', said(), '');
            asked.artists[0].answer([ORIGINAL]);
            await t.waitFor(function () { return shown().length === 2; }, 'the original', 3000);
            t.step('the song that came', said(), 'Podpowiedzi piosenek: Green Day – American Idiot');
            press('Escape');
            t.step('closed: nothing left to say', said(), '');
            t.check('nothing sideways', document.documentElement.scrollWidth <= document.documentElement.clientWidth);
        }
    });

    S2P.scenario({
        name: 'song-suggestions-catalogue-by-name',
        title: 'iTunes finds nothing for the artist and the title: the artist\'s number is asked for by the name on our list, and the list opens with the song',
        page: 'guest',
        run: async function (t) {
            const asked = iTunes({ 'Taco Hemingway': [['Taco Hemingway & Quebonafide', 'Tamagotchi'], ['Taco Hemingway', 'Wszystko jedno']] }, IDS);
            type('taco hemingway deszcz ');
            await t.waitFor(function () { return asked.artists.length === 1; }, 'the artist found by the name, then asked', 3000);
            t.step('no song to show meanwhile, the line that it may be typed; the artist of that very name, not a duet', [shown(), open(), asked.artists[0].id], [[], true, '9']);
            asked.artists[0].answer([['Taco Hemingway', 'Deszcz na betonie', 'Marmur', true]]);
            await t.waitFor(function () { return shown().length > 0; }, 'the song', 3000);
            t.step('the song, over the line', [shown(), list().lastChild.className], [['Taco Hemingway – Deszcz na betonie'], 'song-autocomplete-hint']);
            t.step('a list for a screen reader now', field().getAttribute('aria-expanded'), 'true');
        }
    });

    S2P.scenario({
        name: 'song-suggestions-catalogue-not-needed',
        title: 'the artist\'s songs are asked for only when a title is missing: not for a song found, an artist alone or two letters of a title; and not while iTunes refuses',
        page: 'guest',
        run: async function (t) {
            const wilki = [['Wilki', 'Baśka'], ['Wilki', 'Urke']];
            const asked = iTunes({ 'wilki baska': wilki, 'wilki': wilki, 'wilki el': wilki, 'wilki eli': wilki, 'wilki elia': wilki }, IDS);
            for (const text of ['wilki baska', 'wilki', 'wilki el']) {
                type(text);
                await t.sleep(500);
                t.step('"' + text + '"', asked.artists.length, 0);
            }
            type('wilki eli');
            await t.waitFor(function () { return asked.artists.length === 1; }, 'three letters of a title nobody found', 3000);
            asked.artists[0].answer([], 429);
            await t.sleep(200);
            const terms = asked.terms.length;
            type('wilki elia');
            await t.sleep(600);
            t.step('refused: nothing asked for a while, the search neither', [asked.artists.length, asked.terms.length], [1, terms]);
        }
    });

    S2P.scenario({
        name: 'song-suggestions-catalogue-choosing',
        title: 'the guest is choosing already — a suggestion chosen with ↓, or a finger on the list: the song that comes later goes to the end, nothing moves under them',
        page: 'guest',
        run: async function (t) {
            const asked = iTunes({ 'green day american idiot': [HOLIDAY], 'american idiot': [HOLIDAY, COVER] }, IDS);
            type('american idiot');
            await t.waitFor(function () { return asked.artists.length === 1; }, 'the artist asked', 3000);
            press('ArrowDown');
            press('ArrowDown');
            asked.artists[0].answer([ORIGINAL]);
            await t.waitFor(function () { return shown().length === 3; }, 'the original', 3000);
            t.step('at the end, the cover still chosen', [shown()[2], document.querySelector('.song-autocomplete-item.is-active').dataset.label],
                ['Green Day – American Idiot', '5 Seconds of Summer – American Idiot']);
            const ids = Array.prototype.map.call(document.querySelectorAll('.song-autocomplete-item'), function (item) { return item.id; });
            t.step('each with an id of its own', new Set(ids).size, 3);
            press('ArrowDown');
            press('Enter');
            t.step('↓ and Enter reach it', field().value, 'Green Day – American Idiot');

            list().dispatchEvent(new Event('touchstart'));
            type('green day american idiot');
            await t.waitFor(function () { return shown().length === 2; }, 'the original, from memory', 3000);
            t.step('a finger on the list: at the end', shown()[1], 'Green Day – American Idiot');
            list().dispatchEvent(new Event('touchend'));
        }
    });

    S2P.scenario({
        name: 'song-suggestions-catalogue-late',
        title: 'the guest closed the list or picked a song before the artist\'s songs came: the list does not open again',
        page: 'guest',
        run: async function (t) {
            const asked = iTunes({ 'american idiot': [HOLIDAY, COVER], 'wilki elia': [['Wilki', 'Baśka']] }, IDS);
            type('american idiot');
            await t.waitFor(function () { return asked.artists.length === 1; }, 'the artist asked', 3000);
            press('Escape');
            asked.artists[0].answer([ORIGINAL]);
            await t.sleep(300);
            t.step('closed with Esc: stays closed', open(), false);

            type('wilki elia');
            await t.waitFor(function () { return asked.artists.length === 2; }, 'the next artist asked', 3000);
            document.querySelector('.song-autocomplete-item').click();
            asked.artists[1].answer([['Wilki', 'Eli lama sabachtani']]);
            await t.sleep(300);
            t.step('a song picked: the field keeps it, no list', [field().value, open()], ['Wilki – Baśka', false]);
        }
    });

    S2P.scenario({
        name: 'song-suggestions-hint-nothing-found',
        title: 'iTunes finds nothing: the line that a song may be typed stands alone — no list for a screen reader, Esc closes it, the keys do nothing; not for a guest who typed "Artist – Title" already',
        page: 'guest',
        run: async function (t) {
            const asked = iTunes({}, IDS);
            const hint = function () { return !!list().querySelector('.song-autocomplete-hint'); };
            type('zzz qqq');
            await t.waitFor(open, 'the line', 3000);
            t.step('the line alone, no list of suggestions', [shown(), hint(), field().getAttribute('aria-expanded')], [[], true, 'false']);
            press('ArrowDown');
            t.step('↓ chooses nothing', [document.querySelectorAll('.is-active').length, open()], [0, true]);
            press('Escape');
            t.step('Esc closes it', open(), false);
            for (const named of ['Zzz - qqq', 'Zzz – qqq']) {
                const before = asked.terms.length;
                type(named);
                await t.waitFor(function () { return asked.terms.length > before; }, 'iTunes asked', 3000);
                await t.sleep(200);
                t.step('"' + named + '": they know', open(), false);
            }
        }
    });

    // the line under the suggestions: on a phone the list scrolls, the line does not go with it
    const hintInSight = async function (t) {
        iTunes({ 'queen': ['Bohemian Rhapsody', 'We Will Rock You', 'Radio Ga Ga', 'Innuendo', 'Somebody to Love', 'Killer Queen',
            'Bicycle Race'].map(function (title) { return ['Queen', title]; }) }, IDS);
        type('queen');
        await t.waitFor(open, 'the list', 3000);
        const hint = document.querySelector('.song-autocomplete-hint');
        t.check('there is the line, with words', !!hint && hint.textContent.trim().length > 10);
        const lines = Math.round((hint.clientHeight - parseFloat(getComputedStyle(hint).paddingTop) * 2) / parseFloat(getComputedStyle(hint).lineHeight));
        if (innerWidth >= 360) t.step('one line: ' + hint.textContent, lines, 1);
        for (const text of [hint.textContent, 'Not here? Type: Artist – Title', 'Nie ma Twojej piosenki na tej liście? Wpisz: Wykonawca – Tytuł']) {
            hint.textContent = text;
            const range = document.createRange();
            const lineOf = function (at) {
                range.setStart(hint.firstChild, at);
                range.setEnd(hint.firstChild, at + 1);
                return Math.round(range.getBoundingClientRect().top);
            };
            t.step('the example on one line, also where the text takes two: ' + text, lineOf(text.length - 1), lineOf(text.indexOf('–') - 2));
        }
        const inside = function () {
            const box = list().getBoundingClientRect(), its = hint.getBoundingClientRect();
            return its.bottom <= box.bottom + 1 && its.top >= box.top && its.height > 0;
        };
        t.check('the list scrolls', list().scrollHeight > list().clientHeight);
        t.check('in sight before scrolling', inside());
        list().scrollTop = list().scrollHeight;
        t.check('…and after', inside());
        const items = document.querySelectorAll('.song-autocomplete-item');
        t.check('the last song is not under it', items[items.length - 1].getBoundingClientRect().bottom <= hint.getBoundingClientRect().top + 1);
        t.step('no suggestion: not an option, not read out', [hint.getAttribute('role'), hint.getAttribute('aria-hidden')], [null, 'true']);
        t.check('nothing sideways', document.documentElement.scrollWidth <= document.documentElement.clientWidth);
        for (let i = 0; i < items.length; i++) press('ArrowDown');
        t.check('↓ to the last song: not under the line', items[items.length - 1].getBoundingClientRect().bottom <= hint.getBoundingClientRect().top + 1);
        press('ArrowDown');
        t.step('…and from it to the first', document.querySelector('.is-active').dataset.label, 'Queen – Bohemian Rhapsody');
        hint.click();
        t.step('a tap: the list closed, the cursor in the field, its text kept', [open(), document.activeElement === field(), field().value],
            [false, true, 'queen']);
    };

    S2P.scenario({
        name: 'song-suggestions-hint-390',
        title: 'under the suggestions, on a phone (390 × 844): a song that is not there may be typed — always in sight, no suggestion of the list; a tap on it closes the list, the cursor stays in the field',
        page: 'guest',
        viewport: '390,844',
        run: hintInSight
    });

    S2P.scenario({
        name: 'song-suggestions-hint-320',
        title: 'under the suggestions, on a small phone (320 × 640): the same',
        page: 'guest',
        viewport: '320,640',
        run: hintInSight
    });

    S2P.scenario({
        name: 'song-suggestions-hint-alone',
        title: 'nothing found, on a phone: the line alone does not cover the button that sends the wish',
        page: 'wish',
        viewport: '390,844',
        run: async function (t) {
            iTunes({}, IDS);
            type('zxqv nieznana');
            await t.waitFor(open, 'the line', 3000);
            t.step('no song, the line', [shown().length, !!document.querySelector('.song-autocomplete-hint')], [0, true]);
            const button = field().form.querySelector('button[type="submit"]').getBoundingClientRect();
            t.check('above the button', list().getBoundingClientRect().bottom <= button.top);
        }
    });
})();
