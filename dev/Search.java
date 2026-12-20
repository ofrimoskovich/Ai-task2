import java.util.List;
import java.lang.management.ManagementFactory;
import com.sun.management.OperatingSystemMXBean;
import java.util.function.LongSupplier;
import java.util.function.BooleanSupplier;

/**
 * Negamax with alpha-beta, iterative deepening and adaptive CPU-time allocation.
 * Fixed-depth searches are deterministic and untimed; competition moves
 * retain the last fully finished iteration.
 */
final class Search {
    private static final int WIN_SCORE = 1_000_000;
    private static final int INF = 2_000_000;
    private static final int NO_MOVE = -1;
    // Every legal move advances a pawn; even the full game is finite.
    private static final int MAX_SEARCH_DEPTH = 96;
    private static final BooleanSupplier NEVER_STOP = () -> false;
    // Wins are much larger than the bounded nonterminal evaluation.
    private static final int MAX_EVALUATION = 10_000;
    // AI5: bounded transposition table, aspiration windows, PVS, killers & history.
    private static final int ASPIRATION_WINDOW = 120;
    private static final int PVS_MIN_DEPTH = 4;
    private static final int MAX_HISTORY_SCORE = 30_000;
    private static final int TT_BITS = 16;
    private static final int EXACT = 1, LOWER = 2, UPPER = 3;

    /**
     * Direct-mapped, collision-checked table with ply-normalized terminal scores.
     * Equal-depth entries (and shallower proven EXACT terminal entries) may affect
     * scores while preserving exact minimax values and mate distances.
     * Shallower nonterminal entries supply a hash move only. Epochs isolate roots.
     */
    private static final class Transpositions {
        private static final int SIZE = 1 << TT_BITS;
        final long[] white = new long[SIZE], black = new long[SIZE];
        final int[] tag = new int[SIZE], epoch = new int[SIZE], depth = new int[SIZE],
                score = new int[SIZE], move = new int[SIZE], bound = new int[SIZE];
        int generation;
        void begin() {
            if (++generation == 0) {
                java.util.Arrays.fill(epoch, 0);
                generation = 1;
            }
        }
        static int metadata(Game s) {
            return s.whiteFlags() | (s.blackFlags() << 2) | (s.turn() << 4);
        }
        static int index(Game s) {
            long x = s.white() * 0x9e3779b97f4a7c15L
                    ^ Long.rotateLeft(s.black() * 0xc2b2ae3d27d4eb4fL, 23)
                    ^ (metadata(s) * 0x165667b19e3779f9L);
            x ^= x >>> 33;
            x *= 0xff51afd7ed558ccdL;
            return (int) (x ^ (x >>> 32)) & (SIZE - 1);
        }
        boolean matches(Game s, int i) {
            return epoch[i] == generation && white[i] == s.white()
                    && black[i] == s.black() && tag[i] == metadata(s);
        }
        void save(Game s, int i, int d, int value, int bestMove, int kind) {
            // Prefer a deeper result for a matching position; different positions
            // may replace it (no correctness dependence on a cache hit).
            if (matches(s, i) && depth[i] > d) return;
            white[i] = s.white(); black[i] = s.black(); tag[i] = metadata(s);
            depth[i] = d; score[i] = value;
            move[i] = bestMove; bound[i] = kind; epoch[i] = generation;
        }
    }
    // Lazy allocation, reused across sequential turns without retaining usable entries.
    private static final class TableHolder {
        static final Transpositions TABLE = new Transpositions();
    }
    private static final long FILE_A = 0x0101010101010101L;
    private static final long FILE_H = 0x8080808080808080L;
    // Reserve for process-clock granularity, JVM overhead and sending the reply.
    private static final int CPU_RESERVE_MS = 16;
    private static final long CPU_SAMPLE_INTERVAL_NANOS = 500_000L;

    record Result(int move, int score, long visitedNodes) {}

    /**
     * Internal O3 test/diagnostic outcome. When completedDepth is 0 in a
     * nonterminal position, score is a placeholder and move is the legal fallback.
     * visitedNodes includes work in the cancelled iteration, if any.
     */
    record IterativeResult(int move, int completedDepth, int score, long visitedNodes) {}

    private static final class SearchCancelled extends RuntimeException {
        private static final long serialVersionUID = 1L;
        SearchCancelled() {
            super(null, null, false, false);
        }
    }

    /** Per-search state, so node counts and heuristics cannot leak between calls. */
    private static final class SearchContext {
        final boolean useMoveOrdering;
        final BooleanSupplier stopRequested;
        final Transpositions table;
        final int[] killer1;
        final int[] killer2;
        final int[][] history;
        long visitedNodes;

        SearchContext(boolean useMoveOrdering, BooleanSupplier stopRequested) {
            this(useMoveOrdering, stopRequested, null, null);
        }

        SearchContext(boolean useMoveOrdering, BooleanSupplier stopRequested,
                      Transpositions table, int[][] history) {
            this.useMoveOrdering = useMoveOrdering;
            this.stopRequested = stopRequested;
            this.table = table;
            this.history = history;
            if (useMoveOrdering) {
                this.killer1 = new int[MAX_SEARCH_DEPTH];
                this.killer2 = new int[MAX_SEARCH_DEPTH];
                java.util.Arrays.fill(this.killer1, NO_MOVE);
                java.util.Arrays.fill(this.killer2, NO_MOVE);
            } else {
                this.killer1 = null;
                this.killer2 = null;
            }
        }

        void recordCutoff(Game state, int move, int depth, int ply) {
            if (!useMoveOrdering || !Evaluation.isQuietNonPromotion(state, move)) {
                return;
            }
            if (ply >= 0 && ply < MAX_SEARCH_DEPTH && killer1[ply] != move) {
                killer2[ply] = killer1[ply];
                killer1[ply] = move;
            }
            if (history != null) {
                int side = state.turn();
                int updated = history[side][move] + depth * depth;
                history[side][move] = Math.min(updated, MAX_HISTORY_SCORE);
            }
        }

        void checkCancelled() {
            if (stopRequested.getAsBoolean()) throw new SearchCancelled();
        }

        void enterNode() {
            checkCancelled();
            visitedNodes++;
        }
    }

    private Search() {}

    /**
     * Use the supplied remaining process CPU time, not an assumed time per turn.
     * A root with one legal move needs no search. Very small budgets return
     * the legal fallback without initializing the platform CPU clock.
     */
    static int chooseMove(Game state, int remainingMs) {
        long entryWall = System.nanoTime();
        List<Integer> legal = state.moves();
        if (legal.isEmpty()) return NO_MOVE;
        if (legal.size() == 1) return legal.get(0);
        // A proven one-ply win is optimal even if the clock would cancel
        // depth one before it completes (cold JVM, scheduling or scarcity).
        // Below 3 ms, prioritize the cheapest legal fallback.
        if (remainingMs >= 3) {
            int winning = immediateWinningMove(state, legal);
            if (winning != NO_MOVE) return winning;
        }
        int allocation = allocateTimeMs(state, remainingMs);
        if (allocation == 0) return legal.get(0);
        // On the course's single core, monotonic elapsed time bounds process
        // CPU for short searches. In this range, avoid expensive first-use
        // initialization of the management bean (and charge all startup work).
        // Larger allocations retain the process CPU clock and wall safeguard.
        LongSupplier clock = allocation <= 80 ? () -> -1L : ProcessCpuClock::nowNanos;
        TimeBudget budget = new TimeBudget(allocation, remainingMs - CPU_RESERVE_MS, entryWall,
                clock, System::nanoTime);
        return searchIteratively(state, MAX_SEARCH_DEPTH, budget).move();
    }

    private static int immediateWinningMove(Game state, List<Integer> legal) {
        for (int move : legal) {
            Game next = state.play(move);
            int winner = flagWinner(next);
            if (winner == state.turn()
                    || (winner == NO_MOVE && !hasAnyLegalMove(next))) return move;
        }
        return NO_MOVE;
    }

    /**
     * Heuristic estimate of remaining own turns from the distances to the
     * end ranks. A race for a missing flag can justify a larger share.
     * Never assume that remainingMs == 250 denotes a standalone test.
     */
    static int allocateTimeMs(Game state, int remainingMs) {
        if (remainingMs <= CPU_RESERVE_MS) return 0;
        int usable = remainingMs - CPU_RESERVE_MS;
        int whiteSteps = stepsToFinish(state.white(), 0);
        int blackSteps = stepsToFinish(state.black(), 1);
        int estimate = Math.max(2, Math.min(18, 2 + (Math.min(whiteSteps, blackSteps) + 2) / 3));
        if (state.whiteFlags() != 0 || state.blackFlags() != 0) {
            estimate = Math.max(2, estimate - 1);
        }
        // Preserve a modest search even under a small remaining budget.
        // The floor is bounded at 30 ms, not a special case for test positions.
        int scarcityFloor = Math.min(30, Math.max(3, usable / 8));
        int share = Math.max(scarcityFloor, usable / estimate);
        if (nearMissingFlag(state.white(), state.whiteFlags(), 0)
                || nearMissingFlag(state.black(), state.blackFlags(), 1)) {
            share = share + share / 2;
        }
        int allocation = Math.min(usable, Math.min(300, share));
        return allocation >= 3 ? allocation : 0;
    }

    private static int stepsToFinish(long pawns, int side) {
        int distance = 0;
        while (pawns != 0) {
            int row = Long.numberOfTrailingZeros(pawns) / 8;
            distance += side == 0 ? 7 - row : row;
            pawns &= pawns - 1;
        }
        return distance;
    }

    private static boolean nearMissingFlag(long pawns, int flags, int side) {
        while (pawns != 0) {
            int square = Long.numberOfTrailingZeros(pawns);
            int row = square / 8;
            int wing = square % 8 < 4 ? Game.LEFT : Game.RIGHT;
            if ((flags & wing) == 0 && (side == 0 ? 7 - row : row) <= 2) {
                return true;
            }
            pawns &= pawns - 1;
        }
        return false;
    }

    /** Lazily initialize the standard JDK process CPU clock, if supported. */
    private static final class ProcessCpuClock {
        private static final OperatingSystemMXBean BEAN = findBean();

        private static OperatingSystemMXBean findBean() {
            try {
                var bean = ManagementFactory.getOperatingSystemMXBean();
                return bean instanceof OperatingSystemMXBean os ? os : null;
            } catch (RuntimeException | LinkageError unavailable) {
                return null;
            }
        }

        static long nowNanos() {
            if (BEAN == null) return -1L;
            try {
                return BEAN.getProcessCpuTime();
            } catch (RuntimeException unavailable) {
                return -1L;
            }
        }
    }

    /**
     * Time guard with injectable clocks for deterministic tests. Sample CPU
     * at wall-time intervals to avoid a native clock query at every node.
     * Charge initialization wall time conservatively; if CPU timing is not
     * available, use elapsed monotonic wall time. The secondary wall limit
     * also prevents an indefinitely stalled or frozen CPU clock.
     */
    static final class TimeBudget implements BooleanSupplier {
        private final long budgetNanos;
        private final long wallLimitNanos;
        private final long entryWall;
        private final LongSupplier cpuClock;
        private final LongSupplier wallClock;
        private final long initialCpu;
        private final long startupNanos;
        private long lastSampleWall;
        private long lastCpu;
        private boolean cpuAvailable;
        private boolean expired;

        TimeBudget(int budgetMs, int hardLimitMs, long entryWall,
                   LongSupplier cpuClock, LongSupplier wallClock) {
            this.budgetNanos = Math.max(0L, budgetMs) * 1_000_000L;
            this.wallLimitNanos = Math.min(Math.max(0L, hardLimitMs) * 1_000_000L,
                    budgetNanos * 3 + 20_000_000L);
            this.entryWall = entryWall;
            this.cpuClock = cpuClock;
            this.wallClock = wallClock;
            this.initialCpu = cpuClock.getAsLong();
            this.lastCpu = initialCpu;
            this.lastSampleWall = wallClock.getAsLong();
            this.startupNanos = Math.max(0L, lastSampleWall - entryWall);
            this.cpuAvailable = initialCpu >= 0;
        }

        @Override
        public boolean getAsBoolean() {
            if (expired) return true;
            long now = wallClock.getAsLong();
            long wallElapsed = Math.max(0L, now - entryWall);
            // Wall time can exceed process CPU under scheduling contention.
            // Keep a generous secondary cap rather than ignoring stalls.
            if (startupNanos >= budgetNanos ||
                    wallElapsed >= wallLimitNanos) return expired = true;
            if (!cpuAvailable) return expired = wallElapsed >= budgetNanos;
            if (now - lastSampleWall >= CPU_SAMPLE_INTERVAL_NANOS) {
                lastSampleWall = now;
                long cpu = cpuClock.getAsLong();
                if (cpu < lastCpu) {
                    cpuAvailable = false;
                    return expired = wallElapsed >= budgetNanos;
                }
                lastCpu = cpu;
                if (cpu - initialCpu + startupNanos >= budgetNanos) return expired = true;
            }
            return false;
        }
    }

    /**
     * Testable iterative deepening driver. The stop callback can be a clock
     * check in production or a deterministic cancellation trigger in tests.
     * Only completed results may replace the fallback/previous best move.
     */
    static IterativeResult searchIteratively(Game state, int maxDepth,
                                             BooleanSupplier stopRequested) {
        return searchIterativelyConfigured(state, maxDepth, stopRequested, true, ASPIRATION_WINDOW);
    }

    /** Internal ablation hook: zero window disables aspiration; no table is the original search. */
    static IterativeResult searchIterativelyConfigured(Game state, int maxDepth,
            BooleanSupplier stopRequested, boolean useTable, int window) {
        if (window < 0) throw new IllegalArgumentException("window must be nonnegative");
        if (maxDepth < 1) throw new IllegalArgumentException("maxDepth must be positive");
        if (stopRequested == null) throw new IllegalArgumentException("stopRequested is null");

        int winner = flagWinner(state);
        if (winner != NO_MOVE) {
            return new IterativeResult(NO_MOVE, 0, terminalScore(state, winner, 0), 0);
        }
        List<Integer> legalMoves = state.moves();
        if (legalMoves.isEmpty()) return new IterativeResult(NO_MOVE, 0, -WIN_SCORE, 0);

        int bestMove = legalMoves.get(0);
        int bestScore = 0;
        int completedDepth = 0;
        long totalNodes = 0;
        Transpositions table = useTable ? TableHolder.TABLE : null;
        if (table != null) table.begin();
        int[][] history = new int[2][4096];
        int depthLimit = Math.min(maxDepth, MAX_SEARCH_DEPTH);
        for (int depth = 1; depth <= depthLimit; depth++) {
            SearchContext context = new SearchContext(true, stopRequested, table, history);
            try {
                int preferredMove = completedDepth == 0 ? NO_MOVE : bestMove;
                Result candidate;
                if (window > 0 && completedDepth >= 2 && Math.abs(bestScore) < MAX_EVALUATION) {
                    int low = bestScore - window;
                    int high = bestScore + window;
                    candidate = searchRoot(state, depth, preferredMove, context, low, high);
                    // A bound is not an exact root result. Re-search the full
                    // window; on cancellation retain the last completed depth.
                    if (candidate.score() <= low || candidate.score() >= high) {
                        context.checkCancelled();
                        candidate = searchRoot(state, depth, preferredMove, context);
                    }
                } else {
                    candidate = searchRoot(state, depth, preferredMove, context);
                }
                // The entire root search must have returned before adoption.
                context.checkCancelled();
                bestMove = candidate.move();
                bestScore = candidate.score();
                completedDepth = depth;
            } catch (SearchCancelled cancelled) {
                // A cutoff returns no partial score: keep the previous result.
                break;
            } finally {
                totalNodes += context.visitedNodes;
            }

            // A score above the heuristic bound represents a proven positive
            // terminal outcome. Do not stop early for a merely favorable state.
            if (bestScore > MAX_EVALUATION && bestScore >= WIN_SCORE - depth) break;
        }
        return new IterativeResult(bestMove, completedDepth, bestScore, totalNodes);
    }

    /**
     * Search to a positive depth using alpha-beta, optionally ordering moves.
     * visitedNodes counts entries, including the root and evaluated leaves.
     */
    static Result searchAtDepth(Game state, int depth, boolean useMoveOrdering) {
        if (depth < 1) throw new IllegalArgumentException("depth must be positive");
        return searchRoot(state, depth, NO_MOVE, new SearchContext(useMoveOrdering, NEVER_STOP));
    }

    private static Result searchRoot(Game state, int depth, int preferredMove,
                                     SearchContext context) {
        return searchRoot(state, depth, preferredMove, context, -INF, INF);
    }

    private static Result searchRoot(Game state, int depth, int preferredMove,
                                     SearchContext context, int alpha, int beta) {
        context.enterNode();
        int flagWinner = flagWinner(state);
        if (flagWinner != NO_MOVE) {
            return new Result(NO_MOVE, terminalScore(state, flagWinner, 0),
                              context.visitedNodes);
        }

        List<Integer> legalMoves = state.moves();
        if (legalMoves.isEmpty()) {
            return new Result(NO_MOVE, -WIN_SCORE, context.visitedNodes);
        }

        int bestScore = -INF;
        int bestMove = NO_MOVE;
        int[] moves = movesForSearch(state, legalMoves, preferredMove, 0, context);
        boolean usePvs = context.useMoveOrdering && depth >= PVS_MIN_DEPTH;
        boolean firstMove = true;
        for (int move : moves) {
            Game child = state.play(move);
            // A child is evaluated from its own (opposite) point of view.
            int score;
            if (usePvs && !firstMove) {
                score = -negamax(child, depth - 1, -alpha - 1, -alpha, 1, context);
                if (score > alpha && score < beta) {
                    score = -negamax(child, depth - 1, -beta, -alpha, 1, context);
                }
            } else {
                score = -negamax(child, depth - 1, -beta, -alpha, 1, context);
            }
            firstMove = false;
            if (score > bestScore) {
                bestScore = score;
                bestMove = move;
            }
            alpha = Math.max(alpha, bestScore);
            // Root has the full window; retain the same rule as internal nodes.
            if (alpha >= beta) break;
        }
        return new Result(bestMove, bestScore, context.visitedNodes);
    }

    private static int negamax(Game state, int depth, int alpha, int beta,
                               int ply, SearchContext context) {
        context.enterNode();

        // Terminal states must be scored before the depth cutoff, even at depth 0.
        int flagWinner = flagWinner(state);
        if (flagWinner != NO_MOVE) {
            return terminalScore(state, flagWinner, ply);
        }
        // At a leaf, only existence of a move is needed. Avoid building a
        // list and boxing every legal move just to call isEmpty().
        if (depth == 0) {
            return hasAnyLegalMove(state) ? Evaluation.evaluate(state) : -WIN_SCORE + ply;
        }
        int originalAlpha = alpha, originalBeta = beta;
        Transpositions table = context.table;
        int slot = -1, preferredMove = NO_MOVE;
        if (table != null) {
            slot = Transpositions.index(state);
            if (table.matches(state, slot)) {
                preferredMove = table.move[slot];
                int entryDepth = table.depth[slot];
                int rawScore = table.score[slot];
                int kind = table.bound[slot];
                if (entryDepth == depth) {
                    int value = scoreFromTT(rawScore, ply);
                    if (kind == EXACT || (kind == LOWER && value >= beta)
                            || (kind == UPPER && value <= alpha)) return value;
                } else if (entryDepth < depth && kind == EXACT
                        && Math.abs(rawScore) > MAX_EVALUATION) {
                    return scoreFromTT(rawScore, ply);
                }
            }
        }
        List<Integer> legalMoves = state.moves();
        if (legalMoves.isEmpty()) return -WIN_SCORE + ply;
        int bestScore = -INF, bestMove = NO_MOVE;
        int[] moves = movesForSearch(state, legalMoves, preferredMove, ply, context);
        boolean usePvs = context.useMoveOrdering && depth >= PVS_MIN_DEPTH;
        boolean firstMove = true;
        for (int move : moves) {
            Game child = state.play(move);
            int score;
            if (usePvs && !firstMove) {
                score = -negamax(child, depth - 1, -alpha - 1, -alpha, ply + 1, context);
                if (score > alpha && score < beta) {
                    score = -negamax(child, depth - 1, -beta, -alpha, ply + 1, context);
                }
            } else {
                score = -negamax(child, depth - 1, -beta, -alpha, ply + 1, context);
            }
            firstMove = false;
            if (score > bestScore) {
                bestScore = score;
                bestMove = move;
            }
            alpha = Math.max(alpha, bestScore);
            // Remaining siblings cannot affect the ancestor's decision.
            if (alpha >= beta) {
                context.recordCutoff(state, move, depth, ply);
                break;
            }
        }
        if (table != null) {
            int kind = bestScore <= originalAlpha ? UPPER
                    : bestScore >= originalBeta ? LOWER : EXACT;
            table.save(state, slot, depth, scoreToTT(bestScore, ply), bestMove, kind);
        }
        return bestScore;
    }

    private static int scoreToTT(int score, int ply) {
        if (score > MAX_EVALUATION) return score + ply;
        if (score < -MAX_EVALUATION) return score - ply;
        return score;
    }

    private static int scoreFromTT(int score, int ply) {
        if (score > MAX_EVALUATION) return score - ply;
        if (score < -MAX_EVALUATION) return score + ply;
        return score;
    }

    /** Equivalent to !Game.moves().isEmpty(); engine remains authoritative for moves.
     * The bit tests are the existing engine's three legal-move masks, without allocation.
     */
    static boolean hasAnyLegalMove(Game state) {
        if (state.whiteFlags() == 3 || state.blackFlags() == 3) return false;
        long white = state.white();
        long black = state.black();
        long free = ~(white | black);
        if (state.turn() == 0) {
            return (white & (free >>> 8)) != 0
                    || (white & ~FILE_A & (black >>> 7)) != 0
                    || (white & ~FILE_H & (black >>> 9)) != 0;
        }
        return (black & (free << 8)) != 0
                || (black & ~FILE_A & (white << 9)) != 0
                || (black & ~FILE_H & (white << 7)) != 0;
    }

    /** Same precedence as Game.winner(), without regenerating legal moves. */
    private static int flagWinner(Game state) {
        if (state.whiteFlags() == 3) return 0;
        if (state.blackFlags() == 3) return 1;
        return NO_MOVE;
    }

    private static int terminalScore(Game state, int winner, int ply) {
        return winner == state.turn() ? WIN_SCORE - ply : -WIN_SCORE + ply;
    }

    private static int[] movesForSearch(Game state, List<Integer> legalMoves,
                                       int preferredMove, int ply, SearchContext context) {
        if (context.useMoveOrdering) {
            int k1 = (context.killer1 != null && ply >= 0 && ply < MAX_SEARCH_DEPTH)
                    ? context.killer1[ply] : NO_MOVE;
            int k2 = (context.killer2 != null && ply >= 0 && ply < MAX_SEARCH_DEPTH)
                    ? context.killer2[ply] : NO_MOVE;
            int[] sideHistory = context.history != null ? context.history[state.turn()] : null;
            return Evaluation.orderMoves(state, legalMoves, preferredMove, k1, k2, sideHistory);
        }
        int[] moves = new int[legalMoves.size()];
        for (int i = 0; i < legalMoves.size(); i++) moves[i] = legalMoves.get(i);
        return moves;
    }
}
