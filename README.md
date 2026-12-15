# AI Task 2 – Two Fronts

Java 21 agent project. The original course starter files are in `java/` and `python/`. Develop only `my/Agent.java`, keeping `public static int chooseMove(Game state, int remainingMs)` and no package declaration.

## Setup

Install JDK 21 and Python 3.10 or newer. No external libraries are needed. Run from the repository root:

```bash
python practice.py check my/Agent.java
python practice.py match my/Agent.java java/Agent.java --log match.json
python practice.py replay match.json 1
```

Use `python3` if necessary. The local check validates legal moves and self-play; official CPU timing is checked separately. The match runs eight games from four training positions, with both colors.

## Course constraints

- 2,000 ms CPU per side per game; 250 ms per test position.
- Official environment: Java 21, one core, 512 MiB process memory, 192 MiB Java heap.
- No external packages, background computation, network, file writes or external game engines in the agent.
- Return one legal move; do not read stdin or write stdout from the agent.

The original assignment PDF and lecture slides are kept separately rather than published in this public repository. Consult the original course instructions for full requirements.
