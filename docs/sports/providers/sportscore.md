# SportScore for Sokatito 1.3

Reviewed on 26 December 2026 using the [API terms](https://sportscore.com/developers/terms/)
and the published [football](https://sportscore.com/developers/football-api/),
[basketball](https://sportscore.com/developers/basketball-api/),
[cricket](https://sportscore.com/developers/cricket-api/) and
[tennis](https://sportscore.com/developers/tennis-api/) documentation.

The service permits public open-source apps with a visible attribution link.
The Sports screen keeps its SportScore link above the scrolling grid. Match details,
channel selection and league preferences include the link when displaying provider data.
The release registry requires attribution support. No team artwork is requested.
The previous ESPN experiment was removed because its public terms do not grant
automated use for this distribution.

Automatic mode requests live games for four sports and daily fixtures for the
Premier League, NBA and La Liga. Today uses local time. Upcoming covers the
next seven local dates, including any additional UTC date needed at the edges.
Set the event source to the guide or switch scores off to disable automatic requests.
Requests contain public sport, league and date parameters only. Playlist and
programme matching happens locally. Viewers supply their own TV channels.

The client limits concurrency to four. Live data is cached in memory for 75 seconds
and future fixture days for one hour. Failures back off for at least two minutes.
The public API has per-IP limits and no service guarantee. Coverage may be incomplete.
An in-progress score and a broadcaster's schedule are separate signals.
Only fresh live statuses get the red badge. Current guide listings can still tune
directly with OK. Hold OK for channel choices or use the channel finder if needed.
