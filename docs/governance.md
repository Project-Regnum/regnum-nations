# Governing a realm in Nations 0.13

Open **Government** from kingdom administration or run `/regnum government`. Independent cities open their municipal folio directly. City members can also open **City administration** from citizen management. Pages show the selected city or state by name. Commands accept its exact UUID. For historical combined capitals the city and state may share an ID. The municipal page and city office commands always use the city scope.

## How decisions work

| Government | Leadership and constitutional changes |
| --- | --- |
| Monarchy | The sovereign appoints officials and confirms a voluntary transfer in kingdom administration. The sovereign can establish a republic with a term interval, or form a two-seat council by naming a second member. Both actions have a confirmation screen. |
| Republic | Members nominate themselves and cast one ballot per election. The incumbent can call an early election by resigning and serves until a successor wins. A change to monarchy or council requires a separate constitutional motion proposed by the head during the scheduled stage and a majority of the membership snapshot. The motion expires by the start of nominations. |
| Council | The chair handles ordinary state administration. Councillors vote to admit or remove councillors, elect a chair or change the form of government. A majority of all seats must approve. A two-seat council requires both votes. The chair cannot transfer the office through the monarchy screen. |

A game day is 24,000 overworld game ticks. Server downtime pauses all deadlines. The republic's configurable interval is 1–365 days before nominations, followed by one day each for nominations and voting. Each new term receives a fresh ballot UUID. Changing the interval takes effect on the next schedule. Members at the opening of nominations can vote even if they were offline at that time. Leaving the state disqualifies a voter from further participation in that election. Votes already cast still count for eligible candidates. Disconnecting does not change membership or invalidate a candidacy.

The server seals the ballot before counting. The valid candidate with the most votes wins. Equal positive totals are ordered by Java UUID natural order. If nobody receives a valid vote the incumbent continues. The results page retains candidate totals through the next election. The state keeps its last 32 political events.

A council has up to 32 seats and one pending motion. Every motion names an exact action and member. Approvals and rejections bind to the motion UUID. A majority can adopt a motion immediately. It fails once the remaining votes cannot achieve a majority. Ordinary motions expire after one game day. A seat departure invalidates the old council ballot. Offline councillors retain their seats and may return before the deadline.

## Offices, city authority and treasury access

A member can hold one named custom office per scope in addition to their existing role. Use lowercase identifiers of up to 24 characters and define up to 32 offices per scope. The state head defines state offices. The city owner defines municipal offices, including in the capital. Updating a definition changes the permissions of its holders immediately. Assign `none` to revoke an appointment.

| Scope | Delegable identifiers |
| --- | --- |
| State | `INVITE_CITY`, `MANAGE_HERALDRY`, `VIEW_TERRITORY`, `MANAGE_TERRITORIAL_CLAIMS` |
| City | `INVITE`, `EXPAND_TERRITORY`, `ABANDON_TERRITORY` |

Custom offices use the same server permission checks as existing gameplay. Terrain, invitation and Economy requirements still apply. Constitution changes, leadership, creating privileged roles and treasury permissions use their own authority checks. A state election changes the ruler of the existing kingdom. Its capital, city owner, founding record and treasury identities persist. Transferring the mayoralty **does transfer city ownership and the owner's treasury rights**. The existing owner confirms the exact local citizen. A local office can instead administer selected municipal tasks while ownership stays with the mayor.

## Command reference

Start with `/regnum government <scope UUID>`. The folio supplies ballot and motion IDs. Target arguments for municipal appointments and council seats offer member UUID suggestions with player names when cached.

| Suffix | Effect |
| --- | --- |
| `overview`, `constitution`, `citizens`, `offices`, `municipal`, `ballot`, `results`, `history` | Open a section. Each accepts an optional zero-based page. |
| `republic <days>`, `council <member UUID>` | Prepare a confirmed change from monarchy. |
| `term <days>`, `resign <ballot UUID>` | Set the next interval or prepare an early election. |
| `nominate <ballot UUID>`, `vote <ballot UUID> <candidate UUID>` | Register your candidacy or cast your vote. |
| `propose <action> <target UUID>` | Propose `seat`, `unseat`, `elect_chair`, `restore_monarchy`, `found_republic` or `found_council` where the constitution permits. For monarchy or republic restoration, target the incumbent. For a new council, target the second seat. |
| `approve <motion UUID>`, `reject <motion UUID>` | Vote on a pending motion. |
| `state_office define <name> <permission> [permission …]` | Define the complete grant set. Use `city_office` for a municipal role. |
| `state_office appoint <name or none> <player UUID>` | Assign or revoke an office. Use `city_office` for a municipal appointment. |
| `mayor <local citizen UUID>` | Prepare a city ownership transfer. |
| `confirm <token>` | Execute the prepared decision within 600 ticks using the same player session and scope. |

Operators at level 3 can use `/regnum government diagnose <state UUID>` from the console for phase, deadline, electorate, vote count and motion ID. An in-game operator can use `recover <expected ruler UUID> <successor UUID>` under the state scope to replace an inactive ruler and restart a republic's schedule. The successor must be a member unless the incumbent is the state's sole member. This exception creates political leadership without granting municipal ownership. For an unresponsive council, `reconvene <member UUID>` confirms replacement of the roster with the current chair and that member. Both recovery actions require confirmation and enter the political history.

## Persistence and release integration

Kingdom registry schema 11 embeds version 1 of the governance data in the existing overworld SavedData. Ballots, votes, pending motions, offices and the ruler update serialize in that same registry. Old unspecified governments become monarchies. Existing ownership and membership records supply all legacy roles. Unknown schema versions and unreadable governance records preserve the original NBT and disable mutations. Restore a pre-upgrade backup to downgrade.

Economy Alpha pins Nations 0.12.0 at source revision `425bc3a9772beb405146753ef1ff1f8635132cdd` and normalized content SHA-256 `ad8be2dfc66f7844a68f391e0eee4948f612717b8e5d714044032a7d83f17ce9`. Its Gradle build and pre-launch verifier both validate the dependency. Its Fabric metadata also requires the exact Nations version. The v1 API, scope-qualified treasury identities, role names and lifecycle event interfaces remain compatible.

For the separate Economy release, review the exact Nations source revision and clean Java 21 production build. Compute the normalized fingerprint by sorting non-directory ZIP entries by name, rejecting duplicate names, and hashing each UTF-8 name and content prefixed by their big-endian 4-byte and 8-byte lengths respectively. Independently reproduce the artifact from the proposed source pin. Review the candidate lock update to Economy's version, commit and content hashes, build Economy with its own verifier enabled, and run its suite and the combined dedicated server before approving the modpack.
