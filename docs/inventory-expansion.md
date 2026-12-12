# Inventory and chest expansion

- New characters start with **60 bag slots and 60 chest slots**.
- Using **Búa đục túi Cấp 1**, item category 4 / ID **416**, consumes one hammer and unlocks one bag slot, up to **235**.
- The chest's existing **Mở rộng** command asks for confirmation. Each extra chest slot costs **50 Ruby**, up to **230**. Ruby here is the existing `get_ngoc()` balance, not `ruby0`.
- Limits and payment are checked on the server. Cancellation, missing resources, expired/replayed confirmations, reaching the cap, or failure to save do not consume resources.

## Persistence and existing characters

The existing `players.point_inven` JSON array retains its first 12 entries. Index 12 now stores unlocked bag capacity; index 13 stores unlocked chest capacity. Character creation explicitly writes 60/60. Old records without those entries retain their previous 127/100 capacities; their equipment and other inventory data stay intact. Normal autosave writes these values, so they survive relogging and restart. No SQL schema migration or replacement of the original SQL snapshot is needed.

An expansion saves `point_inven` and `bag47` in one atomic database UPDATE, including the new capacity and Ruby/hammer cost, before reporting success. In-memory mutations roll back when this write fails. Autosave and expansion share the player monitor to avoid saving an intermediate payment state.

Equipment storage uses fixed backing arrays of 235/230 entries, but only unlocked slots can be filled. Equipment indices use `short` in memory/JSON; the existing wire format already uses a short index. Existing stacks may merge without occupying another slot even when storage is full.

## Compatibility with the current Windows client

No Unity client source changes are required. Capacity packets already use short values. The existing client reads bulk item counts as signed bytes, so each refresh sends at most 127 items in its initial replacement packet and then uses its existing action-1 single-item packets for the remaining items. This also applies to login's queued packets. Sending a bulk count of 235 directly would be incorrect.

After a successful chest expansion, the server sends the new capacity, refreshes both currency displays, and reopens the existing chest UI so its scroll range is rebuilt. The bag already supports resizing on its capacity packet.

## Validation and deployment

CI: `mvn -B -ntp verify` then `node tools/inventory/test.mjs`.

With an existing dependency JAR and JDK but no Maven: `node tools/inventory/test.mjs --compile --package`. This compiles every production source file and writes a candidate to `build/inventory-expansion/htth-inventory.jar`, leaving the running JAR alone.

The harness uses actual production classes and substitutes only JDBC/transport boundaries. It checks both maximum capacities, exact resource costs, failed saves, confirmation replay/cancellation/expiry, capacity serialization, slot admission, equipment indices above 127, deposit/withdrawal, and packet decoding at 0/60/127/128/230/235 items. It never connects to a real database or starts a game server. Live visual checks and a real database relog remain separate deployment checks.

Back up the database and previous JAR before deployment; have players log out before restarting the Java server. New expansions become available when that server runs the candidate JAR. No EXE rebuild is needed for the compatible packet path above. Do not roll back to an older server after using slots above 127 without first converting/exporting those high-index items: the older code cannot read their indices and overwrites capacity metadata on autosave.
