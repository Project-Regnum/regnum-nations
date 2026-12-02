# Sovereignty & Conquest 0.14

Open Nations from the survival inventory or with `/regnum menu`. The overview links to city and state records, territory management, diplomacy, wars, Economy and the atlas. The M key opens the atlas directly. Find the City and State Obelisk recipes in the crafting book after obtaining amethyst. The military layer stripes scheduled and occupied cities while preserving the underlying sovereignty colors. A marker's status is sent only to members of its war, within the existing map snapshot. The map can open a selected city, its sovereign polity’s diplomacy record or a military objective. Closing a contextual record returns to the same selection and zoom. Ordinary claims continue to use the existing town permissions and chunk checks.

## Government

The overview opens the government or municipal administration for your current polity. A monarchy shows its ruler and constitutional actions. A republic shows the election phase and next phase day. A council shows the voting quorum and links to its current motion and seats. Council formation, succession, motions and office appointments show only named, eligible residents. Office creation uses a name and the permissions allowed for that scope. Button actions use the existing server command checks and confirmation tokens.

## War and siege

In Diplomacy search or filter for a state or independent city, choose Declare War, then select a city and a goal. Conquest opens a city objective. Recovery uses an active political demand against that city. Liberation can end with the city's independence. Subjugation names an independent city as the target and permits its mayor to negotiate. After declaration, open Objectives and schedule the siege. Existing war commands remain available. The defender can mark the defense of one of its cities in Wars → Eligible Cities.

The server announces the scheduled start in UTC. During the battle, authenticated living survival or adventure players count if they are within eight blocks of the obelisk and are current members of the attacking or defending kingdom. One defender contests any number of attackers. Attackers in uncontested control add one second of progress per 20 ticks. Uncontested defenders remove progress at the same rate. After the first attack, defenders who clear the progress and hold the objective for the configured time win. The attacker can withdraw and the deadline records a timeout. Progress pauses when the objective chunk is unloaded. Battle deadlines continue during downtime and a restart interrupts continuous defense. The vanilla server PvP setting and existing Nations permissions continue to govern combat and territory.

## Siege configuration

Use `config/regnum-nations-warfare.properties`. Times below are defaults for a small server. Place the window where both sides can usually play. The rules use UTC on the server, including for windows that cross midnight.

| Setting | Default | Effect |
| --- | --- | --- |
| `windowStartUtc` | 17:00 | Opens the daily siege window. |
| `windowSeconds` | 21600 | Six hours of eligible scheduled play. |
| `minimumNoticeSeconds` | 43200 | At least 12 hours to organize defense. |
| `preparationSeconds` | 43200 | Additional server-wide notice floor. The longer of the two floors applies. |
| `siegeDurationSeconds` | 2700 | 45 minutes of active battle time. Each battle must fit fully inside its window. |
| `captureSeconds` | 480 | Eight minutes of uncontested attack. |
| `defenseHoldSeconds` | 60 | One minute of defense after reclaiming the objective. |
| `repeatCooldownSeconds` | 172800 | Two days after the scheduled end or actual completion, whichever is later. |
| `truceSeconds` | 172800 | Two days before the same states can declare war again. |

Twelve hours of notice and eight minutes of control give a small defending group time to respond without making online presence a prerequisite for a siege. The 45-minute battle gives both sides time to reorganize after a fight. The repeat cooldown applies across opponents. An existing configuration's explicitly set durations still apply, subject to the notice floor and battle length. Capture progress and the defense goal are frozen at objective creation. Start and end times are frozen at declaration.

## Occupation and treaties

A successful siege records an occupation. The city stays under its lawful state's sovereignty until a treaty is approved. Its municipal owner, roles, citizens, claim ownership, anchor, local political color, accounts and market identity retain the city's UUID. The atlas uses the new state's color after cession. After independence it uses the municipality's local color again. Former state officials keep their offices only if still eligible under that state's government. Territorial demands that no longer have a valid owner are removed by the existing territorial rules. Invalid municipal transfer or succession requests remain subject to the existing guards.

From Wars → Occupation, an authorized representative can offer cession or independence for one city. From Wars → Peace, either side may offer white peace or propose transferring all eligible occupied cities in the same treaty. The preview binds the exact list to the offer. If any city becomes ineligible before ratification, no city moves. From Wars → Claims, the claimant can offer to renounce one current territorial demand against its war opponent. Review the parties, city, destination, expiry and truce before ratifying. One offer is active per pair. Acceptance checks both officials' current permissions and the proposal revision. A defender can capitulate by ceding its occupied city to the occupying state. A treaty returns every other occupation. A capital can be occupied. Peace returns it to its existing state. An incumbent whose citizenship would leave the state must transfer leadership before their city can be ceded.

Nations commits the political changes, proposal consumption, war status and truce to one registry. On world save it writes and flushes a temporary file in the same directory, then replaces the registry with an atomic rename. Failed writes retain the last good file and keep the registry dirty for retry. Changes made since the last successful world save can be lost in a hard stop. Economic balances remain in their original scoped accounts. Bankruptcy, markets and private property are governed by Economy and the existing territory rules.

## Migration

Install matching client and server Nations JARs and an Economy JAR whose prelaunch lock approves that exact Nations artifact. Stop and back up the world and configuration before the first start. Test on a copy. Restore the backup with matching older JARs for rollback.

Registry schema 12 extends interstate contracts to independent city polities. Older builds fail closed when they encounter the newer schema. Warfare extension format 2 adds occupations, cooldowns, pending terms and truces. Format 1 victories stay in history. Format 1 active and preparing sieges are archived as cancelled because their deadlines predate the daily UTC window. Previously planned objectives can still be scheduled. Unknown or malformed Warfare formats are retained and warfare mutations fail closed. The political atlas has a new bounded military overlay payload and a versioned warfare response channel.

## Audit of the 0.13 baseline

| System | Baseline and remaining work |
| --- | --- |
| City and state founding | Eligible obelisk interactions already carry server-owned identity. The new overview links to city and state screens. Founding still starts at the obelisk. |
| Citizenship and appointments | Existing city rosters, invitations and separate city and state permissions are reused. Contextual layouts outside the overview have their existing behavior. |
| Monarchy, republic, council and elections | Existing server charters are reused. Government composition follows the active form and adds named choices for successors, motion targets and appointments. Two clients tested a council vote, the transition to a republic and an election. |
| Diplomacy, alliances and claims | Existing bilateral treaty and claim rules govern war eligibility. Recovery checks a real claim. The directory includes search and filters for states and independent cities. |
| Warfare and siege | Historical pending results were a dead end. Format 2 records live occupation, cession and independence. Treaties can waive a claim, cede a single city or cede all eligible occupations on both sides together. |
| Territory and protection | Claims retain city UUIDs. War grants objective presence and leaves block, container and Economy access checks in place. Mojang PvP and the Economy death-penalty setting still apply. |
| Heraldry and atlas | Existing rendering and exploration cache are reused. The military layer adds status without sending terrain. The atlas returns to the same selection after viewing a diplomacy record. Folios use a compact section chooser when full tab labels would no longer fit. |
| Economy | API v1 entity references and permissions are reused. A live war ended with the city's market, pending order and municipal balance preserved. A second purchase used the same order and paid a new municipal market fee. |
| Server authorization and recovery | Existing gates recheck server authority. Installed Regnum Auth also gates Nations requests and siege presence. Disbanding either state during war is blocked. |
| Persistence | Legacy UUIDs and unknown formats are retained. GameTests cover the treaty and migration boundaries. Two clients completed a peace offer across a dedicated server restart. Hard-stop durability is subject to the last successful world save. |

The diplomacy directory shows a selected polity’s government, known leader, treaty partners, active opponents and bilateral claim counts. One detail request carries up to eight names per relation. Third-party pending proposals and claim locations are excluded.

## Navigation audit

Counts below are screen transitions from the listed starting surface. They were obtained by tracing the navigation handlers for both versions. Searches, row selection inside a screen and final confirmation are separate interactions.

| Task and starting surface | 0.13 | 0.14 |
| --- | --- | --- |
| Open politics from survival inventory | Close inventory and use the command or an obelisk. | One button opens the overview. |
| Reach war status from Nations | Two transitions through Diplomacy. | One transition from the overview. |
| Review a specific opponent from Nations | One transition to Diplomacy, then browse pages. | One transition to Diplomacy, then search or filter before selecting a row. |
| Open the polity for a claimed chunk | Return to Nations, open Diplomacy and locate the polity. | Select the chunk and use the map’s Diplomacy action. |
| Open an objective from its atlas marker | Return to Nations and find the objective from Warfare. | One transition from the military layer. |
| Open a treasury from its city or state folio | One transition to the existing Economy integration. | One transition to the same Economy integration. |
| Conclude an occupation from its record | A historical record had no settlement action. | Open an offer or capitulation confirmation directly from the occupation. |

## Dedicated server verification

An isolated Fabric 1.21.1 server loaded Nations, Economy, World, Professions, Agriculture, Additions, Libations and Auth. The playtest used four player accounts with up to two connected clients at a time. It covered state and city founding, Auth, an alliance, contested control, defender and attacker victories, occupation, ratification after restart and capitulation. The server console supplied the fixtures and advanced the election clock.

The city that capitulated kept its municipality, private chest, market and five copper in municipal funds. A subsequent market trade succeeded and the municipal balance reached ten copper. The conquering state’s ruler could still trade and was denied access to the private chest. The live tests covered two locales and GUI Scales 2–4. The automated layout run covered both locales with prepared server snapshots. A command-free survival playthrough from a clean world and a larger population test remain open.
