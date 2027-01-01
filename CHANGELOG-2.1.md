# Maid Overdrive 2.1.0: Love & Life pass

Not yet compiled against Forge or tested in game. Run `./gradlew build` first.

## Tea time
- One speaker at a time. Each line stays up long enough to read, with pauses between lines and conversations.
- 44 scripted conversations replace the random line + instant reply.
- Sneak within 9 blocks to eavesdrop: they won't notice, you hear secrets, and cravings come up more often.
- Stand up out of hiding and you get caught. Walk up openly and they greet you once.
- Only one tea party per area.

## Cleaner
- Litter at home: 1st time she shrieks, storms over and scolds. 2nd: one solid smack. 3rd: broom rampage.
- Yells in the maid's own TLM sound pack. Hits tilt the camera and shove you (not off ledges). No damage.
- Pick your litter back up and she forgives you.
- New Maid's Broom (stick, string, 3 wheat) and Scrubbing Rag (wool + string). She conjures one if she has none.
- Her original held item is saved and returned.

## Config
- `speechReadingPace` (default 1.0): raise for slower conversations.
- `impactShakeStrength` (default 1.0): 0 disables. Also follows vanilla's Damage Tilt slider.

## Fixes
- Gift/cooking delivery repeated every tick once she reached you (endless gifts and bubbles).
- The Obsessed reactions re-spoke every 3 seconds.
- Broom chase often expired before the Cleaner's current chore let it start.
- Laundry almost never found a cauldron.
- A trashcan that couldn't be emptied was revisited forever.
- Death gossip read like "Master actually fall!".
- `hiddenCravingFrequency` was never used.
- A maid could stay flagged as "at tea" forever if the host unloaded.
- Merchant could take named, filled or damaged items (any item with NBT is now refused).
- Steward no longer rebuilds dirt, sand, gravel or leaves in creeper craters.

Server and client both need 2.1.0 (network protocol changed).
