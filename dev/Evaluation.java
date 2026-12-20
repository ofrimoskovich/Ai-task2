import java.util.List;

/**
 * Heuristic evaluation and move ordering for Two Fronts (L1–L4).
 *
 * <p>Contract:
 * <ul>
 *   <li>{@link #evaluate(Game)} scores nonterminal states from {@code state.turn()}'s
 *       perspective in {@code [-10_000, 10_000]} with zero heap allocations.</li>
 *   <li>{@link #orderMoves(Game, List, int)} returns a deterministic permutation of
 *       {@code legalMoves} without mutating the input list, placing a legal
 *       {@code preferredMove} first.</li>
 * </ul>
 */
final class Evaluation {
    private static final int MAX_EVALUATION = 10_000;

    // Bitboard masks matching Game's bit layout (bit 0 = a1, bit 63 = h8).
    private static final long FILE_A = 0x0101010101010101L;
    private static final long FILE_D = 0x0808080808080808L;
    private static final long FILE_E = 0x1010101010101010L;
    private static final long FILE_H = 0x8080808080808080L;
    private static final long LEFT_FILES = 0x0F0F0F0F0F0F0F0FL;
    private static final long RIGHT_FILES = 0xF0F0F0F0F0F0F0F0L;
    private static final long RANK_2 = 0x000000000000FF00L;
    private static final long RANK_7 = 0x00FF000000000000L;

    // Final weights selected by paired fixed-depth and CPU-budget experiments (experiments/final).
    private static final int W_MATERIAL = 100;
    private static final int W_FLAGS = 500;
    private static final int W_ADVANCEMENT = 3;
    private static final int W_MISSING_FRONT = 35;
    private static final int W_MOBILITY = 8;
    private static final int W_THREAT = 20;

    // Move-ordering priority tiers (higher is searched first).
    private static final int PRIO_WIN = 600_000;
    private static final int PRIO_NEW_FLAG = 500_000;
    private static final int PRIO_CAPTURE = 400_000;
    private static final int PRIO_KILLER = 350_000;
    private static final int PRIO_MISSING_FRONT_QUIET = 300_000;
    private static final int MAX_HISTORY_BONUS = 30_000;
    private static final int PRIO_OTHER_QUIET = 200_000;
    private static final int PRIO_REPEAT_FLAG = 100_000;

    // Precomputed passed-pawn masks: PASSED_MASKS[side][sq] contains all squares ahead
    // of sq on its file and adjacent files where an opponent pawn could block or capture it.
    private static final long[][] PASSED_MASKS = buildPassedMasks();

    private Evaluation() {}

    private static long[][] buildPassedMasks() {
        long[][] masks = new long[2][64];
        for (int sq = 0; sq < 64; sq++) {
            int row = sq >>> 3;
            int col = sq & 7;
            int minCol = Math.max(0, col - 1);
            int maxCol = Math.min(7, col + 1);
            long whiteMask = 0L;
            for (int r = row + 1; r < 8; r++) {
                for (int c = minCol; c <= maxCol; c++) {
                    whiteMask |= 1L << ((r << 3) | c);
                }
            }
            long blackMask = 0L;
            for (int r = 0; r < row; r++) {
                for (int c = minCol; c <= maxCol; c++) {
                    blackMask |= 1L << ((r << 3) | c);
                }
            }
            masks[0][sq] = whiteMask;
            masks[1][sq] = blackMask;
        }
        return masks;
    }

    /**
     * Evaluates a nonterminal state from the perspective of {@code state.turn()}.
     * Pure, deterministic, symmetric between colors, and bounded to [-10_000, 10_000].
     */
    static int evaluate(Game state) {
        int whiteScore = scoreSide(state, 0);
        int blackScore = scoreSide(state, 1);
        int score = state.turn() == 0 ? whiteScore - blackScore : blackScore - whiteScore;
        return Math.max(-MAX_EVALUATION, Math.min(MAX_EVALUATION, score));
    }

    /** Applies feature weights once per side; independent of {@code state.turn()}. */
    private static int scoreSide(Game state, int side) {
        return W_MATERIAL * materialScore(state, side)
                + W_FLAGS * flagScore(state, side)
                + W_ADVANCEMENT * advancementScore(state, side)
                + W_MISSING_FRONT * missingFrontScore(state, side)
                + W_MOBILITY * mobilityScore(state, side)
                + W_THREAT * threatScore(state, side);
    }

    /** Raw pawn count for {@code side}. */
    private static int materialScore(Game state, int side) {
        long own = side == 0 ? state.white() : state.black();
        return Long.bitCount(own);
    }

    /** Raw count of distinct fronts scored by {@code side} (0, 1, or 2). */
    private static int flagScore(Game state, int side) {
        int flags = side == 0 ? state.whiteFlags() : state.blackFlags();
        return Integer.bitCount(flags);
    }

    /**
     * Sum of nonlinear progress relative to the starting rank (distance 6 -> 0,
     * distance 1 -> 25). Rewards advanced runners disproportionately while preserving
     * strict monotonicity and exact White/Black symmetry.
     */
    private static int advancementScore(Game state, int side) {
        long own = side == 0 ? state.white() : state.black();
        int sum = 0;
        while (own != 0L) {
            int row = Long.numberOfTrailingZeros(own) >>> 3;
            int dist = side == 0 ? (7 - row) : row;
            int progress = 6 - dist;
            sum += progress >= 0 ? (progress * progress) : progress;
            own &= own - 1;
        }
        return sum;
    }

    /**
     * Front-aware score over missing fronts only (never rewards already-won flags).
     * For each missing front:
     * <ul>
     *   <li>If occupied: scores the best runner's closeness + passed-pawn bonus + up to 2 backup candidates.</li>
     *   <li>If empty: assigns a low score (not a terminal loss), distinguishing whether a pawn
     *       on the adjacent border file (d/e) can immediately capture across, potentially cross
     *       (excluding White rank 7 / Black rank 2, which cannot cross onto the promotion rank),
     *       or if no crossing-capable border pawn exists.</li>
     * </ul>
     */
    private static int missingFrontScore(Game state, int side) {
        int flags = side == 0 ? state.whiteFlags() : state.blackFlags();
        long own = side == 0 ? state.white() : state.black();
        long opp = side == 0 ? state.black() : state.white();
        int score = 0;
        if ((flags & Game.LEFT) == 0) {
            score += scoreSingleMissingFront(own, opp, side, true);
        }
        if ((flags & Game.RIGHT) == 0) {
            score += scoreSingleMissingFront(own, opp, side, false);
        }
        return score;
    }

    private static int scoreSingleMissingFront(long own, long opp, int side, boolean isLeft) {
        long frontMask = isLeft ? LEFT_FILES : RIGHT_FILES;
        long frontPawns = own & frontMask;
        if (frontPawns != 0L) {
            int bestRunner = -1;
            int count = 0;
            long[] passedTable = PASSED_MASKS[side];
            while (frontPawns != 0L) {
                int sq = Long.numberOfTrailingZeros(frontPawns);
                int row = sq >>> 3;
                int dist = side == 0 ? (7 - row) : row;
                int closeness = Math.max(0, 6 - dist);
                boolean passed = (opp & passedTable[sq]) == 0L;
                int runnerValue = closeness + (passed ? 2 : 0);
                if (runnerValue > bestRunner) {
                    bestRunner = runnerValue;
                }
                count++;
                frontPawns &= frontPawns - 1;
            }
            int backupCandidates = Math.min(count - 1, 2);
            return bestRunner + backupCandidates;
        }

        // Empty missing front: check diagonal crossover potential between files d and e.
        // Pawns on White's rank 7 or Black's rank 2 can never cross because opponent pawns
        // cannot occupy the promotion rank.
        long borderFile = isLeft ? FILE_E : FILE_D;
        long canCrossMask = side == 0 ? ~RANK_7 : ~RANK_2;
        long borderPawns = own & borderFile & canCrossMask;
        if (borderPawns == 0L) {
            return -5;
        }
        long crossoverCapture;
        if (side == 0) {
            crossoverCapture = (isLeft ? (borderPawns << 7) : (borderPawns << 9)) & opp;
        } else {
            crossoverCapture = (isLeft ? (borderPawns >>> 9) : (borderPawns >>> 7)) & opp;
        }
        return crossoverCapture != 0L ? -1 : -3;
    }

    /**
     * Exact legal-move count for {@code side} via bitboards, matching {@link Game#moves()}
     * without allocating lists or child states.
     */
    private static int mobilityScore(Game state, int side) {
        if (state.whiteFlags() == 3 || state.blackFlags() == 3) {
            return 0;
        }
        long white = state.white();
        long black = state.black();
        long free = ~(white | black);
        if (side == 0) {
            return Long.bitCount(white & (free >>> 8))
                    + Long.bitCount(white & ~FILE_A & (black >>> 7))
                    + Long.bitCount(white & ~FILE_H & (black >>> 9));
        }
        return Long.bitCount(black & (free << 8))
                + Long.bitCount(black & ~FILE_A & (white << 9))
                + Long.bitCount(black & ~FILE_H & (white << 7));
    }

    /**
     * Counts distinct opponent pawns attacked by {@code side} without double-counting
     * multi-attacked targets, giving extra weight to undefended (hanging) targets while
     * keeping a threat strictly smaller than an actual capture (material).
     */
    private static int threatScore(Game state, int side) {
        long white = state.white();
        long black = state.black();
        long whiteAttacks = ((white & ~FILE_A) << 7) | ((white & ~FILE_H) << 9);
        long blackAttacks = ((black & ~FILE_A) >>> 9) | ((black & ~FILE_H) >>> 7);
        long ownAttacks = side == 0 ? whiteAttacks : blackAttacks;
        long oppAttacks = side == 0 ? blackAttacks : whiteAttacks;
        long opp = side == 0 ? black : white;
        long targets = ownAttacks & opp;
        long undefendedTargets = targets & ~oppAttacks;
        return Long.bitCount(targets) + Long.bitCount(undefendedTargets);
    }

    /**
     * Returns true if {@code move} is a quiet non-promotion advance (neither a capture
     * nor reaching the promotion rank), eligible for killer/history heuristics.
     */
    static boolean isQuietNonPromotion(Game state, int move) {
        int to = move & 63;
        int side = state.turn();
        boolean promotes = side == 0 ? (to >= 56) : (to < 8);
        if (promotes) {
            return false;
        }
        long opp = side == 0 ? state.black() : state.white();
        return (opp & (1L << to)) == 0L;
    }

    /**
     * Orders {@code legalMoves} from highest to lowest tactical priority to improve
     * alpha-beta pruning. Places {@code preferredMove} first if and only if it is legal.
     * Never mutates {@code legalMoves}; deterministic tie-breaking by move encoding.
     */
    static int[] orderMoves(Game state, List<Integer> legalMoves, int preferredMove) {
        return orderMoves(state, legalMoves, preferredMove, -1, -1, null);
    }

    /**
     * Orders {@code legalMoves} with optional AI5 killer-move and history heuristics
     * for quiet moves, preserving tactical tiers and deterministic tie-breaking.
     */
    static int[] orderMoves(Game state, List<Integer> legalMoves, int preferredMove,
                            int killer1, int killer2, int[] history) {
        int n = legalMoves.size();
        if (n == 0) {
            return new int[0];
        }

        int[] ordered = new int[n];
        int[] priorities = new int[n];
        int preferredIdx = -1;
        for (int i = 0; i < n; i++) {
            int move = legalMoves.get(i);
            ordered[i] = move;
            if (move == preferredMove) {
                preferredIdx = i;
            }
        }

        int startSort = 0;
        if (preferredIdx >= 0) {
            if (preferredIdx != 0) {
                int tmp = ordered[0];
                ordered[0] = ordered[preferredIdx];
                ordered[preferredIdx] = tmp;
            }
            startSort = 1;
        }

        long oppAttacks = state.turn() == 0
                ? (((state.black() & ~FILE_A) >>> 9) | ((state.black() & ~FILE_H) >>> 7))
                : (((state.white() & ~FILE_A) << 7) | ((state.white() & ~FILE_H) << 9));

        for (int i = startSort; i < n; i++) {
            priorities[i] = movePriority(state, ordered[i], oppAttacks, killer1, killer2, history);
        }

        // Insertion sort on small primitive arrays avoids boxing overhead.
        for (int i = startSort + 1; i < n; i++) {
            int move = ordered[i];
            int prio = priorities[i];
            int j = i - 1;
            while (j >= startSort
                    && (priorities[j] < prio || (priorities[j] == prio && ordered[j] > move))) {
                ordered[j + 1] = ordered[j];
                priorities[j + 1] = priorities[j];
                j--;
            }
            ordered[j + 1] = move;
            priorities[j + 1] = prio;
        }
        return ordered;
    }

    /**
     * Heuristic priority of a legal move (highest to lowest):
     * immediate win (2nd flag or opponent immobilized) > new missing flag >
     * capture > killer move > missing-front advance > other quiet advance > repeat flag.
     */
    private static int movePriority(Game state, int move, long oppAttacks,
                                    int killer1, int killer2, int[] history) {
        int from = move >>> 6;
        int to = move & 63;
        long src = 1L << from;
        long dst = 1L << to;
        int toRow = to >>> 3;
        int toCol = to & 7;
        int front = toCol < 4 ? Game.LEFT : Game.RIGHT;
        int fromFront = (from & 7) < 4 ? Game.LEFT : Game.RIGHT;

        int side = state.turn();
        long white = state.white();
        long black = state.black();
        int ownFlags = side == 0 ? state.whiteFlags() : state.blackFlags();
        int oppFlags = side == 0 ? state.blackFlags() : state.whiteFlags();
        long opp = side == 0 ? black : white;

        boolean promotes = side == 0 ? (to >= 56) : (to < 8);
        int nextFlags = ownFlags | (promotes ? front : 0);
        if (nextFlags == 3) {
            return PRIO_WIN;
        }

        // Cheap bitboard check: does this move leave the opponent with zero legal moves?
        if (side == 0) {
            long nextWhite = (white ^ src) | (promotes ? 0L : dst);
            long nextBlack = black & ~dst;
            long nextFree = ~(nextWhite | nextBlack);
            boolean oppHasMove = (nextBlack & (nextFree << 8)) != 0L
                    || (nextBlack & ~FILE_A & (nextWhite << 9)) != 0L
                    || (nextBlack & ~FILE_H & (nextWhite << 7)) != 0L;
            if (!oppHasMove) {
                return PRIO_WIN;
            }
        } else {
            long nextWhite = white & ~dst;
            long nextBlack = (black ^ src) | (promotes ? 0L : dst);
            long nextFree = ~(nextWhite | nextBlack);
            boolean oppHasMove = (nextWhite & (nextFree >>> 8)) != 0L
                    || (nextWhite & ~FILE_A & (nextBlack >>> 7)) != 0L
                    || (nextWhite & ~FILE_H & (nextBlack >>> 9)) != 0L;
            if (!oppHasMove) {
                return PRIO_WIN;
            }
        }

        boolean missingTargetFront = (ownFlags & front) == 0;
        if (promotes && missingTargetFront) {
            return PRIO_NEW_FLAG;
        }

        int ownProgress = side == 0 ? toRow : (7 - toRow);
        int oppProgress = side == 0 ? (7 - toRow) : toRow;
        if ((opp & dst) != 0L) {
            int score = PRIO_CAPTURE + 2_000 * oppProgress + 1_000 * ownProgress;
            if ((oppFlags & front) == 0) {
                score += 15_000;
            }
            if (missingTargetFront) {
                score += 5_000;
                if (fromFront != front) {
                    score += 10_000;
                }
            }
            return score;
        }

        if (promotes) {
            return PRIO_REPEAT_FLAG;
        }

        if (move == killer1) {
            return PRIO_KILLER + 1;
        }
        if (move == killer2) {
            return PRIO_KILLER;
        }

        int safeBonus = (oppAttacks & dst) == 0L ? 1_000 : 0;
        int historyBonus = history != null ? Math.min(history[move], MAX_HISTORY_BONUS) : 0;

        if (missingTargetFront) {
            return PRIO_MISSING_FRONT_QUIET + 2_000 * ownProgress + safeBonus + historyBonus;
        }
        return PRIO_OTHER_QUIET + 1_000 * ownProgress + safeBonus + historyBonus;
    }
}
