# Dev.3 observations

All 504 lines of latest.log were processed from startup at 11:58:31 to shutdown at 12:03:41, including repeated messages and exception chains. There were 87 WARN and four ERROR headers. Account, player, endpoint and world identifiers are excluded. Each 1920×1080 screenshot was inspected as a scene and as a HUD detail. Rows follow filename order. The interval columns separate latest and parenthesized mean in ms.

|Time|Scene|FPS|AVG|MIN|1%|0.1%|Latest|Mean|P95|P99|GL|CAIE|
|---|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---|
|12:00:21|Grass ridge|152|140|20|40|20|5.7|7.1|12.0|16.1|6.0|Observing|
|12:00:31|Water and plains|201|172|20|49|20|4.9|5.8|10.2|13.7|4.4|Observing|
|12:00:42|Village street|153|169|35|61|35|5.7|5.9|10.8|13.2|5.7|Observing|
|12:00:55|Fence and flowers|194|165|32|47|32|4.8|6.1|11.0|15.0|4.5|Observing|
|12:01:05|Hay bales|157|160|31|49|31|5.4|6.3|10.9|14.3|5.5|Observing|
|12:01:34|House and path|59|66|19|27|—|16.4|15.1|19.5|27.8|15.5|Warm-up 3 s|
|12:01:45|Village lane|56|64|22|32|—|16.9|15.7|22.1|26.4|16.5|Cooldown|
|12:01:58|Field and hay|64|64|29|33|—|10.5|15.7|21.2|28.5|14.5|Cooldown|
|12:02:08|Hills and animals|61|59|16|23|—|12.2|16.8|21.5|31.6|15.8|Safe fallback|
|12:02:21|Village outskirts|70|64|26|30|—|8.9|15.7|22.2|24.9|13.4|Safe fallback|

First five without shaders, last five after Ultra. Means off/on are 171.4/62.0 FPS, 161.2/63.4 AVG, 49.2/29.0 for 1% low, 5.30/12.98 latest ms, 6.24/15.80 mean ms, 10.98/21.30 P95, 14.46/27.84 P99 and 5.22/15.14 GL ms. Peaks were 201/70. Different geometry, sky coverage, movement and overlapping histories preclude a causal FPS comparison. No obvious full-frame failure is visible. Subtle fog and shadow defects remain possible.

All ten show zero of eight core switches. Nine say MIXED (STABLE), two domains. The first Ultra capture says UNKNOWN with no observations. The two oscillation explanations stop mid-word. No capture establishes action ID, target, individual rejection trigger or GPU utilization. Render and simulation distances were both 16 during capture and changed to 8 at 12:03:05. See COMPATIBILITY_REPORT.md for log ownership.
