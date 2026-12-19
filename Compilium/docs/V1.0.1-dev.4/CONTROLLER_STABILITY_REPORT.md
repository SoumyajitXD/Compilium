# Stability and recovery

Live trials require a comparable baseline above 110% of budget. A two-second settling interval precedes full evaluation windows. Existing profile window counts, cooldowns, motion gates and recovery hysteresis remain. Magnitude must clear the existing mean or P99 test and the observed spread guard. Dispersion above 20% rejects the batch.

Rejection starts 32 seconds of global dwell and 90 seconds of conflict-group backoff. Three attempts exhaust an unchanged pressure episode. A changed bucket, more than 25% change from the reference baseline or return within the target band can rearm exploration. Deadlines still gate retries. A retained quality change blocks further stacking. Two independent zero-cost actions can coexist. Revocation and lifecycle rollback remain immediate. Failed reversals preserve ownership for retry.

Oscillation fallback can clear after 60 seconds only when no override remains, telemetry and prediction are finite, motion is usable and no GC or shift contaminates the window. Recovery discards that window. Model faults and failed reversals have no timer bypass. Rapidly changing contexts can produce further trials after dwell. The bound is per stable episode.

In 300 simulated seconds of ineffective aggressive trials Dev.3 spent 266 seconds in fallback. Dev.4 spent 234 observing, 18 applied and 48 cooling down. It tried one more action across the run and stopped. A 16 to 11 ms treatment stayed retained in both. See REGRESSION_TEST_REPORT.md.
