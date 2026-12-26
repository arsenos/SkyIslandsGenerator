# Pull #31, version 0.23.0: working notes

Sam's list from Dec 25, 2026 (Sam tested 0.22.0 in the game). "Pick" = a design choice made with Claude Duet; change it if Hytale can't do it, and say so.
When everything is done: PMBBSR (Sam typed it on Dec 25; if players are on the server, ask first).

## Chat, keys, border
1. Each chat message once. Cause: EssentialsPlus `ignoreChatCancellations` is true. Try false on the test copy, check chat still reaches Discord.
2. The I key must also close /i. Check if the key reaches the server while a menu is open. If not, closest thing that works.
3. Everyday border sparkles (Show my border is good, leave it): seen from 15 blocks away, inside AND outside, all along the border up, down, left, right, not only where I aim. A bit more subtle.
4. Character Card on F: not when something in the hand or equipped uses F. Pick: same for F to ride.
## Cards
5. Island and Character Card: picture about twice as big on the left, description beside it on the right, mood at the very bottom on a small raised badge in the mood's color with straight bold bright text. Pick: on Character Cards role and homeland go at the bottom. Long text = taller card, nothing cut.
6. Avatar doesn't load: "Mettre à jour mon image" says the service doesn't know my look. Find why, check if the backup (hyvatar.io) is tried, else another way.
## All menus (Clockwork stays)
7. Every text a bit bigger, almost everywhere. Pick: smallest grow most, buttons and rows grow too so French isn't cut, too tall = scroll.
8. Buttons readable. Pick: teal, purple, red = darker face, bright cream text, dark outline. Gold = very dark navy text. Gray explanations brighter. Color = what it does: opens another page of the menu, Back included = teal; teleport = purple; does something right away = copper; create or save = gold; delete = red.
9. Broken French: "Derniers visiteurs de l'île d'Arseno", "Île d'Arseno", "21 déc.", "3349 blocks we..." is English. Check every other French text.
10. Fiche de l'île: name big and first, large island picture left with the mood, facts right with icons (owner, size, date, votes, visitors), code in its own box with a gold Copy button if possible. Qui est venu: one card per visitor with avatar, name, "il y a 4 jours", nice text when empty. Frames shrink to fit.
11. "Nom et arrivée": arrival part out, renamed "Changer le nom" / "Change name". The 2 arrival buttons in the island menu stay.
12. New gear in /i: "My Character" / "Mon personnage". Character Cards move there. Island Cards stay.
13. The island's name in /i, only when I stand on MY OWN island. Pick: at the top, hidden where I'm only trusted.
14. Help order: Premiers pas right under the title; Chat anglais, then Chat français, one per line, wider; pairs Revoir l'arrivée + Langue, Guide du marché + Règles du serveur, Toutes les commandes + Notre Discord; Signaler, Retour à l'île de départ, Fermer as now. Pick: chat button green when on, gray when off.
15. Kiosques du marché and every other plain list page: better looking. Pick: cards with pictures, icons, buttons, no typed commands. Kiosques = grid of small stalls: owner avatar and name on a striped roof, goods with prices, gray "Rien à vendre" when empty, Voir and Y aller, small "1 kiosque sur 2 loué" sign instead of the bar, Louer un kiosque when one is free.
16. No coordinates in player menus: blocks + direction with a small arrow, "3349 blocs, ouest". Pick: "Tout près" under 10 blocks.
17. Map from /i: title "Island map" / "Carte des îles" ("Choose your island's spot" only in the creator). Visit button on a clicked island. Pick: purple, follows visitor rules, closed = gray "Closed to visitors".
## Commands
18. Partner becomes Ally, Partenaire becomes Allié, everywhere. Pick: /i ally, old /i partner still works, saved partners stay.
19. French version of EVERY command of ours, admin and test ones and the words after them. Basic letters only (/i allie). é è à ç typed = the basic letter. English keeps working. All commands page, details, Run, Write and any text naming a command follow the player's language. Pick: a build test fails if a command has no French. See if French names can safely be added for EssentialsPlus too.
## Gameplay, admin
20. Licence: admins keep "no limit". Test that a normal player loses exactly one, only once the island is made. Warning before creating: this uses 1 licence. Pick: Create / Cancel, how many are left, no warning for admins.
21. Lobby, market and landing spot set in the game, nothing hardcoded. Pick: stand there, then admin menu button or /iadmin set lobby, market, landing. Saves island, exact spot and facing, asks "are you sure", survives a restart, admins only. Return to lobby, Go to market, arrival, map and distances follow. Landing = first visit and arrival scene only. Not set = today's spots. Old island stays and stays protected, rented stalls stay there, warn before the switch.
22. Sky Bounties: Back and Hand in items do nothing (16/16 gold). Find the cause, then test every button of every menu. Hand in button next to each item. Pick: gold when enough, gray when not; "Hand in items" gives everything ready.
23. (Added by Sam during the work) Staff commands show only to staff on the All commands page: players see none, moderators only the Moderators group, admins both. Test it with all three ranks.
## How
One branch, one pull, one agent. Check all 22 in Hytale's files, then code, then build and test on the test copy. Commit after each group. EN + FR. Full plain-words PR description. A /testlist line per item. Update "Every feature" in Notion and the Discord feature text. Leave the real server alone until PMBBSR. At the end: what's done, what isn't, what couldn't be checked.

## Findings
- 22: cause: `Bounties.show` opens its page two world steps later, `OpenPages.run` closes the menu after one, so it's close-then-open and the new page's buttons are dead.

## Done so far
- 22 pages from the menu had dead buttons because the menu closed one step before the new page opened. Fixed in `OpenPages.run`, `Sheet.open`, `Bounties.show`. A Hand in button per bounty.
- 2 the I key closes the menu (a hidden text box, only for the letter I). 4 F is left to an item that uses it. 23 staff commands by rank.
- 7, 8 bigger texts, button colors by what they do. No dark outline around the words: the game draws it as dark boxes, so the button faces are darker instead.
- 9 sentences were translated twice. 11, 12, 13, 14 the menu. Sam, Dec 25: each page is named after its gear, buttons grouped by color.
- 16 distances with an arrow, 17 the map's title and Visit, 18 Ally, 20 the licence warning (one licence = one island owned, so exactly one is used, once the island is claimed).
- Sam, Dec 25: Sam tests in the game, no pretend player. Not clicked by anyone yet: every button of every menu. The licence limit needs a player who isn't admin.
