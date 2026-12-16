# Two Fronts – Experimental report

## Method and rationale

We preserve the supplied depth-2 agent as a baseline. Our Java agent uses
Negamax with alpha-beta and iterative deepening; deterministic tactical move
ordering prioritizes wins, new flags and captures. The weighted heuristic
combines material, flags, quadratic advancement, missing-front runners and
crossover, mobility, and distinct threats. Unlike material alone, this rewards
progress in the front required for victory. Final weights are
100, 500, 3, 35, 8 and 20 respectively (passed-pawn bonus 2).

From AI5, we added a bounded transposition table (verified full state;
depth/ply-specific bounds; a stored move for ordering) and aspiration search.
A failed narrow window is re-searched at full bounds; incomplete iterations
never replace a completed move. Adaptive per-turn CPU allocation reserves time
for later turns. The optimizations allow deeper search without changing the
fixed-depth minimax value.

We screened six weight alternatives at depth 5, then six configurations at
500 ms per side. Our final variant won 15/24 at fixed depth and 9/10 in the CPU
screen versus the previous integrated agent. A separate full-budget validation
on four new positions, each played in both colors, yielded 7/8; another
variant tied 7/8 but had a higher observed peak CPU (1,280 vs 1,120 ms).
We therefore chose the former, retaining the original CPU allocation.

## Results

Final trial: four supplied practice openings and four distinct seeded legal
midgame openings, each in both colors. Local Linux process-CPU approximation,
2,000 ms per player per game.

| Opponent | Wins | White | Black | Peak own CPU (ms) |
|---|---:|---:|---:|---:|
| Supplied starter | 16/16 | 8/8 | 8/8 | 1490 |
| Ofri O4/O7 | 16/16 | 8/8 | 8/8 | 1430 |
| Previous integrated V3 | 11/16 | 4/8 | 7/8 | 1570 |

No illegal moves, crashes or measured CPU overruns by the final agent.
On 120 positions (depths 3–6), table plus aspiration reduced cumulative
iterative-search entries from 193,055 to 117,700 (39.0% fewer), with identical
exact scores at each completed depth. The 32 independently solved local
terminal-Minimax puzzles yielded 32/32 for our agent versus 27/32 for the
starter, within the 250 ms budget (our measured peak 80 ms).
The test suite passed 64,144 Java checks and all 10 builder tests.

## Changed decision: independent endgame position

White: a4, d7, e2, g5; Black: c4, e3, h4. White to move; White owns LEFT,
Black owns RIGHT. The starter chose **a4a5**, which loses with best play
(e.g., a4a5 c4c3 a5a6 c3c2 g5g6 c2c1). Our agent chooses **g5g6**;
the winning line g5g6 c4c3 g6g7 c3c2 g7g8 scores the missing flag first.
Exhaustive terminal Minimax establishes that g5g6 is the unique winning move,
whereas a4a5 and d7d8 both lose. This is not merely a higher heuristic value:
the improved agent identifies the winning race. The state is No. 22 in the
reproducible local oracle corpus.

## Conclusion

The improved agent outperformed all tested reference opponents overall and
solved all local test positions. These are seed-controlled local comparisons;
CPU ticks are approximate, and neither the actual tournament opponents nor
the hidden grader positions are known. See the repository experiment README
for exact commands, seeds and raw game records.
