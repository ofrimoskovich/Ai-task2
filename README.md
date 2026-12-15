# AI Task 2 – Two Fronts

Java 21 agent project. The original course starter files are in `java/` and `python/`. Develop in the shared `dev/` scaffold and generate the final single-file submission later in `my/Agent.java`, keeping `public static int chooseMove(Game state, int remainingMs)` and no package declaration.

## Setup

Install JDK 21 and Python 3.10 or newer. No external libraries are needed. Run from the repository root:

```bash
python practice.py check my/Agent.java
python practice.py match my/Agent.java java/Agent.java --log match.json
python practice.py replay match.json 1
```

Use `python3` if necessary. The local check validates legal moves and self-play; official CPU timing is checked separately. The match runs eight games from four training positions, with both colors.

## Shared development (O1–O4)

- Ofri owns `dev/Search.java` and `dev/Agent.java`.
- Lior owns `dev/Evaluation.java` after the shared O1 commit.
- Do not edit the original engine or runner. Do not edit the generated submission during parallel development.
- O2 implements fixed-depth Negamax with alpha-beta pruning and terminal scoring. O3 uses iterative deepening, the previous completed best move and a legal fallback. The current material/flag evaluation and move ordering are still the O1 placeholders. O4 allocates the remaining process CPU time adaptively, reserves headroom, samples the JDK process CPU clock when supported, and uses monotonic wall-clock safeguards. Leaf terminal checks avoid constructing a move list; equivalence to the supplied engine is tested. This is not the final submission.

Compile and run the common contract checks from the repository root with JDK 21:

```bash
mkdir -p build
javac -encoding UTF-8 -d build java/Game.java java/Runner.java dev/Agent.java dev/Search.java dev/Evaluation.java tests/ContractSmokeTest.java tests/SearchTest.java tests/IterativeDeepeningTest.java tests/TimeBudgetTest.java
java -ea -cp build ContractSmokeTest
java -ea -cp build SearchTest
java -ea -cp build IterativeDeepeningTest
java -ea -cp build TimeBudgetTest
java -cp build Runner --check
```

`Evaluation.evaluate(Game)` scores a nonterminal state from the side-to-move perspective, in [-10000, 10000]. `Evaluation.orderMoves(Game, List<Integer>, int)` returns an exact permutation without mutating the list; put a legal preferred move first, or pass -1 for no preference.
`Search.searchAtDepth(Game, int, boolean)` returns `Search.Result(move, score, visitedNodes)`; valid depth is at least 1. The result includes the root in visitedNodes. `Search.chooseMove(Game, int)` returns a legal move, or -1 when none exists. `Agent.chooseMove(Game, int)` is the public entry point.

Lior should branch from the updated `main` after the shared PR is merged (or from the exact O1 commit `5f5b2bfb81dd08b3566a9888ea1690f799ef0aaf` if starting before merge). Do not edit Search or Agent on Lior's branch. Search correctness and iterative cancellation checks are present; O4 clock, allocation, and leaf-equivalence tests are present. Official grader timing cannot be guaranteed by local tests; Evaluation tests, the build script, and final integrated experiments remain subsequent tasks. The `my/Agent.java` practice commands above still run the original starter agent until the consolidated file is generated.

## Course constraints

- 2,000 ms CPU per side per game; 250 ms per test position.
- Official environment: Java 21, one core, 512 MiB process memory, 192 MiB Java heap.
- No external packages, background computation, network, file writes or external game engines in the agent.
- Return one legal move; do not read stdin or write stdout from the agent.

The original assignment PDF and lecture slides are kept separately rather than published in this public repository. Consult the original course instructions for full requirements.
