# Crash strategy historical backtest

This is an isolated research utility and does not modify the Android app.

## Model assumptions
- Historical sample: 200 results, game IDs 9940895 through 9941094.
- Starting bankroll: 0.5 SOL; base stake: 0.009 SOL.
- Cashout target is fixed at 1.50x for every bet.
- After a loss, the next stake is multiplied by 3x, 4x, or 5x.
- After a win, stake resets to 0.009 SOL.
- If a bet cannot be covered by the current bankroll, the run stops before placing it.
- If the observed crash on a bet round is below the threshold, skip the next 1-5 rounds.
- Grid search: thresholds 1.00x through 1.50x in 0.01 increments, skip counts 1-5, and progression factors 3/4/5.

The previous +0.63465 SOL reference came from a different 194-round sample and is shown only as a comparison point, not as a directly equivalent baseline. This is a historical backtest, not a forecast. Random crash outcomes and aggressive progression can still exhaust a bankroll.
