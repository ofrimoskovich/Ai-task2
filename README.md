# AI Task 2 – Two Fronts

Java 21 single-file competition agent. The original course starter is preserved in
`java/Agent.java`; only `my/Agent.java` is the generated submission.
The supplied game and runner are unchanged. There is no package declaration.
No external libraries, network, background computing, or file access are used by the agent.

## Build and run

Install JDK 21 and Python 3.10+. From the repository root:

```bash
python tools/build_agent.py --verify
python tools/build_agent.py --check
```

The builder deterministically combines `dev/Agent.java`, `dev/Search.java`,
and `dev/Evaluation.java`, compiles the standalone file against the supplied
engine, checks the public API, and runs self-play. It must not overwrite the
original starter. The submitted method is:

```java
public static int chooseMove(Game state, int remainingMs)
```

The assignment's original `practice.py`, `python/` and `java/` files are
available in the course package. For official-style local practice, extract
that package separately (do not publish course materials), and run its
unmodified tool with absolute paths to the submitted and original agents:

```bash
python /path/to/course/practice.py check /path/to/repo/my/Agent.java
python /path/to/course/practice.py match /path/to/repo/my/Agent.java /path/to/repo/java/Agent.java --log match.json
```

The check validates legality and self-play; practice timestamps are not official CPU measurements.

## Design

- Negamax / alpha-beta with exact terminal values and depth-limited weighted
  heuristic evaluation.
- Iterative deepening with a legal fallback, adaptive allocation from remaining
  process CPU, reserve and wall-clock safeguard. A canceled search never
  replaces the last fully completed result.
- AI5 transposition table: bounded direct-mapped arrays, full state verification
  (both bitboards, both flags and turn), exact-depth and ply-aware bounds;
  hash moves improve ordering without changing minimax. Table epochs isolate roots.
- AI5 aspiration windows around the previous exact score; a failed window is
  re-searched at full bounds before the result may be adopted.
- Lior's game-aware evaluation: material, flag ownership, advancement,
  missing-front runners and crossover, exact mobility, distinct threats.
  Tactical ordering prioritizes winning moves, new flags and captures.
  Weights were evaluated empirically on paired, seeded games.
- Engine-authoritative transitions, deterministic tie-breaking, and
  allocation-free leaf move-existence/evaluation checks.

See `experiments/final/REPORT.md` for the concise submission report and
`experiments/final/README.md` for experiment methods, raw evidence, and reproduction.
Earlier O4 and L6 results are historical baselines, not current final-agent results.

## Regression suite

```bash
mkdir -p build
javac -Xlint:all -encoding UTF-8 -d build java/Game.java java/Runner.java dev/*.java tests/*.java
java -ea -cp build ContractSmokeTest
java -ea -cp build SearchTest
java -ea -cp build IterativeDeepeningTest
java -ea -cp build TimeBudgetTest
java -ea -cp build EvaluationTest
java -ea -cp build AdvancedSearchTest
python -m unittest discover -s tests -p test_build_agent.py -v
```

Tests compare alpha-beta against full minimax, validate move ordering and
evaluation contracts, exercise cancellation and CPU allocation, and compare
cache/window ablations against uncached fixed-depth search. Run the experiment
scripts separately; they are never included in the submitted agent.

## Course constraints

2,000 ms CPU per side per game, 250 ms per test position; one core, 512 MiB
process memory, 192 MiB Java heap. Local Linux CPU measurements are estimates.
Class tournament opponents and the official hidden positions are not known in
advance. Only the generated agent, run instructions, concise experiment report
and theoretical solutions belong in the final submission ZIP; add student
details privately, not to this public repository.
