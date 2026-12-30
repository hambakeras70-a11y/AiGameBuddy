#!/usr/bin/env python3
"""Historical crash-game strategy grid search. For analysis only; not a prediction."""
from itertools import product
import csv
from pathlib import Path

# Results in descending game-ID order: 9941094 down to 9940895.
DESCENDING = [
23.60,1.20,1.89,1.58,21.28,6.26,3.71,7.32,1.10,19.87,
2.05,1.16,1.52,17.44,1.00,4.91,1.14,1.92,1.55,1.09,
22.84,4.23,1.86,5.69,1.28,1.30,2.66,1.00,7.53,1.03,
1.21,1.00,1.36,1.00,1.67,1.13,6.43,1.53,1.82,1.18,
1.75,2.87,1.38,2.87,1.00,1.60,1.59,1.56,1.01,2.52,
1.06,1.38,2.90,1.53,1.24,1.36,1.89,28.74,1.77,1.08,
1.89,2.04,1.81,2.28,1.03,2.23,1.28,2.15,2.28,5.16,
14.93,120.13,1.37,8.01,1.51,1.02,1.48,1.10,1.37,3.35,
5.92,1.45,2.00,1.28,1.78,1.52,1.72,2.16,2.90,2.42,
1.30,4.50,4.28,1.77,8.69,1.69,10.87,9.34,6.99,1.04,
9.23,1.42,2.38,2.90,2.18,3.67,1.14,10.38,11.90,3.40,
3.91,1.19,1.37,3.74,1.57,3.33,3.05,12.35,1.30,2.73,
2.72,1.83,7.24,17.19,1.02,1.03,1.55,5.45,2.52,1.13,
1.41,1.38,1.19,1.36,1.10,4.45,29.03,2.18,2.92,70.27,
1.57,14.25,5.11,1.60,1.16,1.07,1.00,1.70,1.87,7.54,
1.05,8.15,2.81,15.28,259.95,8.89,1.11,2.18,1.75,1.13,
2.17,8.68,2.59,1.44,1.00,2.20,1.38,1.09,2.48,3.56,
1.03,1.18,261.86,4.17,3.90,2.61,1.06,1.83,1.92,1.06,
1.68,2.26,1.71,1.28,101.35,6.42,1.83,2.28,5.36,32.11,
1.48,1.70,9.67,2.51,1.17,1.50,1.76,1.19,1.70,1.14
]

START_ID, END_ID = 9940895, 9941094
BANKROLL, BASE_BET, CASHOUT = 0.5, 0.009, 1.50
OLD_BEST_PROFIT = 0.63465


def simulate(rounds, skip_n, threshold, increase):
    balance, bet = BANKROLL, BASE_BET
    wins = losses = skips = bets = 0
    lowest, max_bet, pause, stopped_at = balance, 0.0, 0, None

    for game_id, crash in rounds:
        if pause:
            pause -= 1
            skips += 1
            continue
        if bet > balance + 1e-12:
            stopped_at = game_id
            break

        bets += 1
        max_bet = max(max_bet, bet)
        if crash >= CASHOUT:
            balance += bet * (CASHOUT - 1.0)
            wins += 1
            bet = BASE_BET
        else:
            balance -= bet
            losses += 1
            bet *= increase

        lowest = min(lowest, balance)
        if crash < threshold:
            pause = skip_n

    return {
        "profit": balance - BANKROLL, "balance": balance, "bets": bets,
        "wins": wins, "losses": losses, "skips": skips,
        "max_bet": max_bet, "lowest_balance": lowest,
        "stopped_at": stopped_at, "completed": stopped_at is None,
        "skip_n": skip_n, "threshold": threshold, "increase": increase,
    }


def main():
    if len(DESCENDING) != 200:
        raise SystemExit(f"Data error: expected 200 results, found {len(DESCENDING)}")
    rounds = list(zip(range(END_ID, START_ID - 1, -1), DESCENDING))
    rounds.reverse()

    results = [
        simulate(rounds, skip_n, cents / 100, increase)
        for skip_n, cents, increase in product(range(1, 6), range(100, 151), (3, 4, 5))
    ]
    results.sort(key=lambda r: (r["profit"], r["completed"], -r["max_bet"]), reverse=True)
    best = results[0]

    output = Path("simulation")
    output.mkdir(exist_ok=True)
    with (output / "simulation_results.csv").open("w", newline="", encoding="utf-8") as f:
        writer = csv.DictWriter(f, fieldnames=list(best.keys()))
        writer.writeheader()
        writer.writerows(results)

    print(f"DATA_ROUNDS={len(rounds)} IDs={rounds[0][0]}..{rounds[-1][0]}")
    print(f"MODEL: bankroll={BANKROLL:.5f}, base_bet={BASE_BET:.5f}, cashout={CASHOUT:.2f}x")
    print("LOSS progression: next stake = previous stake x 3/4/5; win resets to base bet.")
    print("If crash < threshold on a bet round, skip the next N rounds.")
    print(f"OLD_REFERENCE_PROFIT={OLD_BEST_PROFIT:.5f} SOL (different 194-round sample)")
    print("\nTOP 15 COMBINATIONS")
    for i, r in enumerate(results[:15], 1):
        status = "COMPLETE" if r["completed"] else f"STOP@{r['stopped_at']}"
        print(f"{i:02d}. profit={r['profit']:+.5f} balance={r['balance']:.5f} "
              f"skip={r['skip_n']} threshold<{r['threshold']:.2f}x increase={r['increase']}x "
              f"bets={r['bets']} W/L={r['wins']}/{r['losses']} skips={r['skips']} "
              f"max_bet={r['max_bet']:.5f} low_balance={r['lowest_balance']:.5f} {status}")

    print("\nBEST BY SKIP COUNT")
    for n in range(1, 6):
        r = max((x for x in results if x["skip_n"] == n), key=lambda x: x["profit"])
        print(f"skip={n}: profit={r['profit']:+.5f} balance={r['balance']:.5f} "
              f"threshold<{r['threshold']:.2f}x increase={r['increase']}x "
              f"max_bet={r['max_bet']:.5f} low_balance={r['lowest_balance']:.5f} "
              f"{'COMPLETE' if r['completed'] else 'STOP'}")

    print("\nBEST BY INCREASE FACTOR")
    for factor in (3, 4, 5):
        r = max((x for x in results if x["increase"] == factor), key=lambda x: x["profit"])
        print(f"increase={factor}x: profit={r['profit']:+.5f} balance={r['balance']:.5f} "
              f"skip={r['skip_n']} threshold<{r['threshold']:.2f}x "
              f"max_bet={r['max_bet']:.5f} low_balance={r['lowest_balance']:.5f} "
              f"{'COMPLETE' if r['completed'] else 'STOP'}")


if __name__ == "__main__":
    main()
