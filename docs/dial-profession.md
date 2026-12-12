# Chế tạo DIAL profession

At Wipper, select **Chế tạo DIAL → Học nghề Chế tạo DIAL → Học nghề**. Learning is appended to the existing crafting submenu, retaining all five existing actions and their indices. The original learning fee is retained: **500 Ruby**, or free after `time_ttvt >= 50` (50 rewarded Guardian Trial runs).

Only characters that explicitly learn receive the profession. The server grants template index **661**, skill ID **5000**, group **6**, level **1**; the existing Unity client places it under **Chiêu nghề nghiệp** without an EXE rebuild. The catalog already contains levels 1–6 (indices 661–666), and existing profession XP/upgrades continue to work.

The confirmation expires after 60 seconds. Cancellation, duplicate/replayed confirmations, not being in a map with Wipper, missing skill data, or insufficient funds do not charge Ruby. Learning persists the Ruby balance and complete skill list in one UPDATE before sending success; a failed save restores both in memory. Existing skills and inventory capacity metadata are retained.

This activates the missing learning flow. Crafting recipes, costs, reward/drop rates, and the existing chance calculation are unchanged. It does not automatically assign the profession to existing characters, change class combat skills, or modify the original SQL dump.

Tests run through `node tools/inventory/test.mjs` after the server build, or `node tools/inventory/test.mjs --compile --package` with the existing dependency JAR. The DIAL harness invokes the actual menu and confirmation handlers with isolated transport/JDBC fixtures; it checks paid/free learning, persistence, failure rollback, replay protection, the existing client skill packet, and progression through all six levels. It never spends real player resources.
