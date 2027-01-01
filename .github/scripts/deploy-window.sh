#!/bin/bash
# Fails while parties are likely on, so Railway — which waits for every workflow of the commit — does not deploy `main` then
# (docs/context/10-2-migrations.md, "No deploy during a party"): from 18:00 until 6:00 the next morning, Polish time, on Friday,
# Saturday and Sunday and on the evening before a public holiday (New Year's Eve, 30 April, the eve of Corpus Christi …). A commit
# whose message has [deploy-now] passes at any hour (an urgent fix).
#
# DATE (YYYY-MM-DD) and HOUR (0 … 23) are for trying it out; without them, now in Warsaw.
set -eu

today=${DATE:-$(TZ=Europe/Warsaw date +%F)}
hour=${HOUR:-$(TZ=Europe/Warsaw date +%-H)}

if [[ "${COMMIT_MESSAGE:-}" == *"[deploy-now]"* ]]; then
    echo "[deploy-now] in the commit message: deployed at any hour."
    exit 0
fi

# the day after $1 by $2 days; in UTC, where no day has 23 hours
plus() { date -u -d "$1 $2 day" +%F; }

# Easter Sunday of the year $1 (the anonymous Gregorian algorithm): Corpus Christi is 60 days after it
easter() {
    local y=$1 a b c d e g h i k l m n
    a=$((y % 19)) b=$((y / 100)) c=$((y % 100))
    d=$((b / 4)) e=$((b % 4)) g=$(((8 * b + 13) / 25))
    h=$(((19 * a + b - d - g + 15) % 30)) i=$((c / 4)) k=$((c % 4))
    l=$(((32 + 2 * e + 2 * i - h - k) % 7)) m=$(((a + 11 * h + 22 * l) / 451))
    n=$((h + l - 7 * m + 114))
    printf '%04d-%02d-%02d' "$y" $((n / 31)) $((n % 31 + 1))
}

# a public holiday in Poland (Easter Monday's eve is a Sunday)
holiday() {
    case "${1:5}" in
        01-01 | 01-06 | 05-01 | 05-03 | 08-15 | 11-01 | 11-11 | 12-24 | 12-25 | 12-26) return 0 ;;
    esac
    [[ "$1" == "$(plus "$(easter "${1:0:4}")" 60)" ]]
}

# the day whose evening it is: today's from 18:00, yesterday's until 6:00
if (( hour >= 18 )); then evening=$today
elif (( hour < 6 )); then evening=$(plus "$today" -1)
else
    echo "Outside the party hours: main may be deployed."
    exit 0
fi

if (( $(date -u -d "$evening" +%u) >= 5 )) || holiday "$(plus "$evening" 1)"; then
    echo "::error::Party hours (18:00–6:00 on Fri–Sun and before a public holiday, Polish time): main is not deployed now. Re-run this workflow after 6:00, or push a commit with [deploy-now] in its message for an urgent fix."
    exit 1
fi
echo "An evening without parties: main may be deployed."
