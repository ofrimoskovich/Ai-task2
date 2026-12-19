# Final integration and tuning

Baseline: reviewed Lior branch commit `73d05b0f0e8b7b982ab0201be10cf026189ecd81`,
which already contains Ofri's O1–O4/O7 implementation. Earlier Ofri comparator:
`a967e7ec80269462ec26eb21a3d708811d687163`. Starter: unchanged `java/Agent.java`.
All experiments are local; there is no information from the official grader.

## Method

AI5 covers weighted features, bitboards, move ordering (including hash moves),
alpha-beta, time-limited iterative deepening, and aspiration search. The final
search implements a collision-checked, bounded, epoch-isolated transposition
table with EXACT/LOWER/UPPER entries and exact depth/ply score reuse, plus a
120-point aspiration half-window after depth 2. Failed narrow searches are
re-searched at full bounds. This preserves terminal distances and never adopts
a partially searched iteration. Fixed depth reference remains uncached.

The initial screen was deliberately separated from validation. Each opening
was selected by a seeded random *legal* playout and played twice, swapping
colors. Fixed-depth games isolate evaluation quality, not CPU. A second CPU
screen used 500 ms/side, not the official budget, to select promising variants.
Three candidates were compared to the prior integrated baseline at the official
2,000 ms/side on different positions (seed 771209). The final candidate was
then tested on the four provided openings and four further seeded positions
(seed 551202) against three prior opponents. Every full-budget game has recorded
moves and measured per-color CPU. These are not official tournament results.

## Weight screen (material fixed at 100)

| Name | Flags | Advancement | Missing front | Mobility | Threat | Passed bonus |
|---|---:|---:|---:|---:|---:|---:|
| baseline/table | 650 | 4 | 45 | 5 | 15 | 2 |
| race | 850 | 4 | 85 | 5 | 15 | 2 |
| mobility | 650 | 4 | 45 | 20 | 20 | 2 |
| structure | 650 | 3 | 70 | 8 | 20 | 4 |
| fast | 500 | 7 | 50 | 8 | 15 | 3 |
| defense | 650 | 3 | 45 | 12 | 35 | 2 |
| light (final) | 500 | 3 | 35 | 8 | 20 | 2 |

All use the same feature definitions except the stated passed-pawn bonus.
"more" variants increase the original allocation by 1.35 with a 400 ms cap,
instead of the 300 ms cap. All keep the hard remaining-time reserve.

Fixed depth 5, 12 seeded positions, both colors vs baseline with the same
depth/search: race 14/24, mobility 15/24, structure 13/24, fast 12/24,
defense 13/24, light 15/24. Seed 123476.
The following screen used the improved search in every candidate, against
the old integrated agent and budget 500 ms (seed 90611).

| Candidate | Score /10 | Peak own CPU ms | Own failures |
|---|---:|---:|---:|
| table | 5 | 470 | 0 |
| mobility | 7 | 460 | 0 |
| light | 9 | 380 | 0 |
| race | 6 | 420 | 0 |
| table_more | 8 | 480 | 0 |
| mobility_more | 5 | 470 | 0 |

Full-budget validation:

| Candidate | Wins /8 | Peak own CPU ms | Own failures |
|---|---:|---:|---:|
| light | 7 | 1120 | 0 |
| table_more | 5 | 1530 | 0 |
| mobility | 7 | 1280 | 0 |

Selected light based on the combined fixed-depth, screening and full-budget
results: tied best on validation, better screen results, lower observed peak
CPU than mobility. We retain the original time allocation. The relative
flag bonus is still a design preference, not a universal monotonicity claim.

## Exactness and empirical verification

Final regression suite: 61,952 existing Java checks plus 2,192 new checks
(64,144 total); 10 Python builder tests. `AdvancedSearchTest` checks exact
scores and selected-move optimality against uncached search under four
configurations, narrow-window repair, and cancellation at multiple points.
At 120 seeded positions (depths 3–6) with final weights:

| Iterative search variant | Visited nodes |
|---|---:|
| Plain | 193,055 |
| Table only | 127,330 |
| Aspiration only | 182,396 |
| Combined | 117,700 |

39.0% fewer visited nodes with the combination than plain iterative search.
This measures nodes, not an asserted wall-clock speedup. All exact scores matched.
Earlier L6 move-ordering comparison separately measured 79.2% fewer nodes
at depth 5 using the then-current heuristic; do not multiply these reductions.

`EndgameCorpus` generates 32 fresh, legally reachable states, each with at
least one winning and one losing legal move. It uses exact terminal Minimax
(no heuristic), complete search or rejection on its explicit expansion limit.
The final agent solved 32/32 and the starter solved 27/32 under 250 ms.
Final peak measured CPU: 80 ms. The corpus seed is 8128603; it is not the
official hidden test set.

## Final independent comparison (seed 551202)

See `REPORT.md` and `results/final_vs_*.json`: 16/16 vs the starter,
16/16 vs Ofri O4/O7, 11/16 vs the prior integrated agent, with zero candidate
failures. The candidate's highest recorded CPU was 1,570 ms. The final
standalone course practice legality and self-play checks passed.
The four supplied openings were included for each opponent; the four random
positions were not used during screening or validation.

## Reproduction

Extract the original course starter separately. Check out the two exact
historical revisions in separate worktrees. From the final repo root:

```bash
python experiments/final/fixed_depth_screen.py --baseline /path/to/reviewed
python experiments/final/prepare_candidates.py --baseline /path/to/reviewed --ofri /path/to/ofri --out build/variants
python experiments/final/cpu_league.py --starter-dir /path/to/course --candidates build/variants --names table mobility light race table_more mobility_more --seed 90611 --positions 5 --budget 500 --out build/screen.json
python experiments/final/cpu_league.py --starter-dir /path/to/course --candidates build/variants --names light table_more mobility --seed 771209 --positions 4 --budget 2000 --out build/validation.json
# Repeat this command using each opponent: starter, ofri, base.
python experiments/final/cpu_league.py --starter-dir /path/to/course --candidates build/variants --names final --opponent starter --seed 551202 --positions 4 --include-practice --budget 2000 --out build/final_vs_starter.json
javac -d build java/Game.java experiments/final/EndgameCorpus.java
java -Xmx192m -cp build EndgameCorpus 32 > build/endgames.txt
python experiments/final/check_puzzles.py --starter-dir /path/to/course --agent my/Agent.java --corpus build/endgames.txt
```

For the exactness suite, follow the root README. The CPU league uses the
unmodified course practice adapter and Linux /proc process CPU ticks. It
launches a clean process per game/player, supplies measured remaining
CPU, rejects illegal replies, and records overruns. Tick granularity and cold JVM
costs affect timed decisions; reproduce under equal conditions but do not
expect identical timed games on every machine. No background computation is
performed by the submission. Keep course-provided files and identified
theoretical submission private.
