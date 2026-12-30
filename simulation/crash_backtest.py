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

# New user-supplied results, descending IDs 9941151..9941095.
LATEST_57 = [
2.57,2.56,1.23,2.67,2.51,33.49,4.39,3.51,3.91,2.94,
2.62,4.42,1.49,4.51,1.38,1.29,1.11,1.34,1.72,1.14,
3.16,1.16,2.35,12.25,17.52,2.74,1.87,1.01,4.10,1.53,
1.77,3.48,3.18,7.41,3.79,1.05,23.22,1.54,2.51,2.07,
4.13,12.63,4.19,1.37,2.98,1.74,1.03,2.11,60.28,1.04,
2.24,1.51,4.11,4.77,5.00,1.84,6.29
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
    if len(DESCENDING) != 200 or len(LATEST_57) != 57:
        raise SystemExit(f"Data error: old={len(DESCENDING)} (expected 200), latest={len(LATEST_57)} (expected 57)")
    old_rounds = list(zip(range(END_ID, START_ID - 1, -1), DESCENDING))
    old_rounds.reverse()
    # New window is IDs 9940958..9941151 (194 rounds), sharing 137 rounds
    # with the old sample. The first 57 results are newly supplied.
    new_descending = LATEST_57 + DESCENDING[:137]
    new_rounds = list(zip(range(9941151, 9940957, -1), new_descending))
    new_rounds.reverse()
    if len(new_rounds) != 194 or new_rounds[0][0] != 9940958 or new_rounds[-1][0] != 9941151:
        raise SystemExit("New dataset ID range/count validation failed")

    configurations = list(product(range(1, 6), range(100, 151), (3, 4, 5)))
    def grid(rounds):
        rows = [simulate(rounds, n, cents / 100, factor)
                for n, cents, factor in configurations]
        rows.sort(key=lambda r: (r["profit"], r["completed"], -r["max_bet"]), reverse=True)
        return rows

    old_results, new_results = grid(old_rounds), grid(new_rounds)
    output = Path("simulation")
    output.mkdir(exist_ok=True)
    for filename, rows in (("old_200_results.csv", old_results), ("new_194_results.csv", new_results)):
        with (output / filename).open("w", newline="", encoding="utf-8") as f:
            writer = csv.DictWriter(f, fieldnames=list(rows[0].keys()))
            writer.writeheader()
            writer.writerows(rows)

    def report(label, rounds, rows):
        print(f"\\n{label}: rounds={len(rounds)} IDs={rounds[0][0]}..{rounds[-1][0]}")
        print("TOP 10")
        for i, r in enumerate(rows[:10], 1):
            status = "COMPLETE" if r["completed"] else f"STOP@{r['stopped_at']}"
            print(f"{i:02d}. profit={r['profit']:+.5f} balance={r['balance']:.5f} "
                  f"skip={r['skip_n']} threshold<{r['threshold']:.2f}x factor={r['increase']}x "
                  f"bets={r['bets']} W/L={r['wins']}/{r['losses']} skips={r['skips']} "
                  f"max_bet={r['max_bet']:.5f} low_balance={r['lowest_balance']:.5f} {status}")
        print("BEST BY SKIP COUNT")
        for n in range(1, 6):
            r = max((x for x in rows if x["skip_n"] == n), key=lambda x: x["profit"])
            print(f"skip={n}: profit={r['profit']:+.5f} threshold<{r['threshold']:.2f}x "
                  f"factor={r['increase']}x max_bet={r['max_bet']:.5f} "
                  f"{'COMPLETE' if r['completed'] else 'STOP'}")
        print("BEST BY FACTOR")
        for factor in (3, 4, 5):
            r = max((x for x in rows if x["increase"] == factor), key=lambda x: x["profit"])
            print(f"factor={factor}x: profit={r['profit']:+.5f} skip={r['skip_n']} "
                  f"threshold<{r['threshold']:.2f}x max_bet={r['max_bet']:.5f} "
                  f"{'COMPLETE' if r['completed'] else 'STOP'}")
        return rows[0]

    print(f"MODEL: bankroll={BANKROLL:.5f} SOL, base_bet={BASE_BET:.5f} SOL, cashout={CASHOUT:.2f}x")
    print("Grid: skip 1-5; threshold 1.00x-1.50x (0.01); loss progression 3x/4x/5x; 765 configs per dataset.")
    old_best = report("OLD DATA", old_rounds, old_results)
    new_best = report("NEW DATA", new_rounds, new_results)
    print("\\nDIRECT COMPARISON (each dataset's best in-sample configuration)")
    for label, best in (("OLD", old_best), ("NEW", new_best)):
        print(f"{label}: profit={best['profit']:+.5f} balance={best['balance']:.5f} "
              f"skip={best['skip_n']} threshold<{best['threshold']:.2f}x factor={best['increase']}x "
              f"max_bet={best['max_bet']:.5f} complete={best['completed']}")
    print("CAVEAT: these are separate historical windows; each best is selected on its own sample, not a forecast.")



if __name__ == "__main__":
    main()
