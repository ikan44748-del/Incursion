# IncursionClash

## Build (needs JDK 21, Maven, internet)
    mvn clean package
Copy `target/IncursionClash-1.0.0.jar` into `plugins/` on a Paper server. Set `pvp=true`.
Use a test server or a copy of your world first.

## First test (solo)
1. Stand on flat ground around Y=100 with 220 blocks free to the east and 60 north and south.
2. `/incursion buildmap`
3. `/incursion admin`: set the lobby (slot 40), turn on test mode (slot 19), start (slot 10).

## Joining
Players type `/incursion join` (or `leave`). In test mode any number from 1 to 20 can play.
Joining during a match puts you on the smaller team. The losing city is destroyed at the end
and rebuilt automatically when the next match starts.

## Controls
Right-click: primary skill. F: second skill. Q or Shift+right-click: ultimate. Shift: skip intro.

## Rules as implemented
- Core: 1500 HP. Left-click the beacon or its glass (10 damage). Takes 25% damage until 5:00
  or until your team holds the rift bridge for 10 seconds.
- Portals: any gate sends you to the other side. Killing a Rift Guardian locks that lane for the enemy for 20s.
- Decay starts at 4:00 and eats 1 block inward every 5s, to a maximum of 24.
- Timeout: higher core HP wins.

## Limits
- Undo restores blocks only. Chest contents, signs and entities in the build area are lost.
- The backup and map planning each run in one tick, so expect a short freeze when building.
- Portals are particle gates, not real END_GATEWAY blocks (those would trigger vanilla teleporting).
