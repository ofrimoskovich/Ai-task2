import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

/**
 * L5 unit and contract tests for Evaluation.evaluate and Evaluation.orderMoves.
 * Covers material, new vs repeat flags, advancement, missing-front switching,
 * d/e diagonal crossover, White/Black and horizontal symmetry, turn-flip negation,
 * threats without double-counting, mobility/blocking, bounds, move ordering
 * permutation invariants, and cost measurement.
 */
public final class EvaluationTest {
    private static final int MAX_EVAL = 10_000;
    private static int passed;

    private static void check(boolean condition, String description) {
        if (!condition) {
            throw new AssertionError("FAILED: " + description);
        }
        passed++;
    }

    private static int sq(String square) {
        int col = square.charAt(0) - 'a';
        int row = square.charAt(1) - '1';
        return (row << 3) | col;
    }

    private static long bit(String square) {
        return 1L << sq(square);
    }

    private static long pieces(String... squares) {
        long mask = 0L;
        for (String square : squares) {
            mask |= bit(square);
        }
        return mask;
    }

    private static int move(String from, String to) {
        return (sq(from) << 6) | sq(to);
    }

    private static Game state(int turn, int whiteFlags, int blackFlags, long white, long black) {
        return new Game(white, black, whiteFlags, blackFlags, turn);
    }

    private static Game flipTurn(Game s) {
        return new Game(s.white(), s.black(), s.whiteFlags(), s.blackFlags(), 1 - s.turn());
    }

    private static long mirrorVertical(long bb) {
        long out = 0L;
        while (bb != 0L) {
            int s = Long.numberOfTrailingZeros(bb);
            int row = s >>> 3;
            int col = s & 7;
            out |= 1L << (((7 - row) << 3) | col);
            bb &= bb - 1;
        }
        return out;
    }

    private static long mirrorHorizontal(long bb) {
        long out = 0L;
        while (bb != 0L) {
            int s = Long.numberOfTrailingZeros(bb);
            int row = s >>> 3;
            int col = s & 7;
            out |= 1L << ((row << 3) | (7 - col));
            bb &= bb - 1;
        }
        return out;
    }

    private static int swapFlags(int flags) {
        int left = (flags & Game.LEFT) != 0 ? Game.RIGHT : 0;
        int right = (flags & Game.RIGHT) != 0 ? Game.LEFT : 0;
        return left | right;
    }

    private static Game mirrorColors(Game s) {
        return new Game(
                mirrorVertical(s.black()),
                mirrorVertical(s.white()),
                s.blackFlags(),
                s.whiteFlags(),
                1 - s.turn()
        );
    }

    private static Game mirrorFiles(Game s) {
        return new Game(
                mirrorHorizontal(s.white()),
                mirrorHorizontal(s.black()),
                swapFlags(s.whiteFlags()),
                swapFlags(s.blackFlags()),
                s.turn()
        );
    }

    /** 1. Material, new flag vs repeat flag, and pawn advancement with other factors controlled. */
    private static void testMaterialFlagsAndAdvancement() {
        // Material: adding a white pawn in an already-won front isolates material + mobility.
        Game base = state(0, Game.LEFT, Game.LEFT, pieces("a2", "h2"), pieces("a7", "h7"));
        Game extraPawn = state(0, Game.LEFT, Game.LEFT, pieces("a2", "b2", "h2"), pieces("a7", "h7"));
        check(Evaluation.evaluate(extraPawn) > Evaluation.evaluate(base),
                "extra material strictly increases score");

        // New flag vs no flag (identical board).
        Game noFlag = state(0, 0, 0, pieces("c4", "f4"), pieces("c5", "f5"));
        Game withFlag = state(0, Game.LEFT, 0, pieces("c4", "f4"), pieces("c5", "f5"));
        check(Evaluation.evaluate(withFlag) > Evaluation.evaluate(noFlag),
                "owning a flag increases score");

        // Scoring a new missing flag vs promoting into an already-won front (repeat flag).
        Game beforeNewFlag = state(0, 0, 0, pieces("a7", "h3"), pieces("d5", "f5"));
        Game afterNewFlag = beforeNewFlag.play(move("a7", "a8"));
        // After White moves, it is Black's turn, so White's perspective is -evaluate(after).
        int whiteScoreBefore = Evaluation.evaluate(beforeNewFlag);
        int whiteScoreAfterNewFlag = -Evaluation.evaluate(afterNewFlag);
        check(whiteScoreAfterNewFlag > whiteScoreBefore,
                "scoring a new missing flag is strictly better than waiting on rank 7");

        Game beforeRepeatFlag = state(0, Game.LEFT, 0, pieces("a7", "h3"), pieces("d5", "f5"));
        Game afterRepeatFlag = beforeRepeatFlag.play(move("a7", "a8"));
        int whiteScoreBeforeRepeat = Evaluation.evaluate(beforeRepeatFlag);
        int whiteScoreAfterRepeat = -Evaluation.evaluate(afterRepeatFlag);
        int newFlagDelta = whiteScoreAfterNewFlag - whiteScoreBefore;
        int repeatFlagDelta = whiteScoreAfterRepeat - whiteScoreBeforeRepeat;
        check(newFlagDelta > 0 && repeatFlagDelta < 0 && newFlagDelta > repeatFlagDelta,
                "new flag move yields a positive gain while repeat flag move yields a loss");

        // Advancement monotonicity (same front, no captures/threats, constant mobility).
        int prev = Integer.MIN_VALUE;
        for (int rank = 2; rank <= 6; rank++) {
            Game s = state(0, Game.LEFT, Game.LEFT,
                    pieces("a" + rank, "h2"), pieces("d7", "e7"));
            int score = Evaluation.evaluate(s);
            check(score > prev, "white pawn advancement strictly increases score at rank " + rank);
            prev = score;
        }
        prev = Integer.MIN_VALUE;
        for (int rank = 7; rank >= 3; rank--) {
            Game s = state(1, Game.LEFT, Game.LEFT,
                    pieces("d2", "e2"), pieces("a" + rank, "h7"));
            int score = Evaluation.evaluate(s);
            check(score > prev, "black pawn advancement strictly increases score at rank " + rank);
            prev = score;
        }
    }

    /** 2. Switching missing front reverses move preference; empty front d/e diagonal crossover. */
    private static void testMissingFrontAndCrossover() {
        // Exact PDF page 7 / practice.py test scenario: White a6, h6 vs Black c3.
        Game needRight = state(0, Game.LEFT, Game.RIGHT, pieces("a6", "h6"), pieces("c3"));
        int afterH6H7 = -Evaluation.evaluate(needRight.play(move("h6", "h7")));
        int afterA6A7 = -Evaluation.evaluate(needRight.play(move("a6", "a7")));
        check(afterH6H7 > afterA6A7,
                "when LEFT flag is owned, advancing h6->h7 in missing RIGHT front is preferred over a6->a7");

        Game needLeft = state(0, Game.RIGHT, Game.RIGHT, pieces("a6", "h6"), pieces("c3"));
        int afterA6A7Left = -Evaluation.evaluate(needLeft.play(move("a6", "a7")));
        int afterH6H7Left = -Evaluation.evaluate(needLeft.play(move("h6", "h7")));
        check(afterA6A7Left > afterH6H7Left,
                "when RIGHT flag is owned, advancing a6->a7 in missing LEFT front is preferred over h6->h7");

        // Empty missing RIGHT front: d4 can capture onto e5 (crossover) > d4 border pawn > a4 isolated.
        // White b3 stays constant in already-won LEFT (blocking Black b6 from being passed in all 3 states),
        // and blackFlags = RIGHT keeps Black's missingFrontScore identical across all 3 states.
        Game crossoverCap = state(0, Game.LEFT, Game.RIGHT, pieces("b3", "d4"), pieces("b6", "e5"));
        Game borderOnly = state(0, Game.LEFT, Game.RIGHT, pieces("b3", "d4"), pieces("b6", "g5"));
        Game noBorder = state(0, Game.LEFT, Game.RIGHT, pieces("b3", "a4"), pieces("b6", "g5"));
        int sCap = Evaluation.evaluate(crossoverCap);
        int sBorder = Evaluation.evaluate(borderOnly);
        int sNone = Evaluation.evaluate(noBorder);
        check(sCap > sBorder && sBorder > sNone,
                "empty missing RIGHT front ranks d->e crossover capture > border file d > no border pawn");
        check(Math.abs(sNone) <= MAX_EVAL,
                "empty missing front is penalized but not treated as terminal loss");

        // Mirror check for empty missing LEFT front: e4 capturing onto d5 > e4 border > h4 isolated.
        Game leftCross = state(0, Game.RIGHT, Game.LEFT, pieces("g3", "e4"), pieces("g6", "d5"));
        Game leftBorder = state(0, Game.RIGHT, Game.LEFT, pieces("g3", "e4"), pieces("g6", "b5"));
        Game leftNone = state(0, Game.RIGHT, Game.LEFT, pieces("g3", "h4"), pieces("g6", "b5"));
        check(Evaluation.evaluate(leftCross) > Evaluation.evaluate(leftBorder)
                        && Evaluation.evaluate(leftBorder) > Evaluation.evaluate(leftNone),
                "empty missing LEFT front ranks e->d crossover capture > border file e > no border pawn");

        // Rank-aware border check: White rank 7 (d7/e7) and Black rank 2 (d2/e2) cannot cross
        // because opponent pawns never occupy the promotion rank; they must score the same as
        // a non-border pawn (-5), unlike rank 6 / rank 3 border pawns (-3).
        Game wD7 = state(0, Game.LEFT, Game.RIGHT, pieces("d7"), pieces("g6"));
        Game wA7 = state(0, Game.LEFT, Game.RIGHT, pieces("a7"), pieces("g6"));
        Game wD6 = state(0, Game.LEFT, Game.RIGHT, pieces("d6"), pieces("g6"));
        Game wA6 = state(0, Game.LEFT, Game.RIGHT, pieces("a6"), pieces("g6"));
        check(Evaluation.evaluate(wD7) == Evaluation.evaluate(wA7),
                "White d7 cannot cross into empty RIGHT front (scored same as non-border a7)");
        check(Evaluation.evaluate(wD6) > Evaluation.evaluate(wA6),
                "White d6 retains potential-crossover advantage over a6 for empty RIGHT front");

        // Mirror file: White e7 vs h7 (empty missing LEFT front).
        check(Evaluation.evaluate(mirrorFiles(wD7)) == Evaluation.evaluate(mirrorFiles(wA7)),
                "White e7 cannot cross into empty LEFT front (scored same as non-border h7)");
        check(Evaluation.evaluate(mirrorFiles(wD6)) > Evaluation.evaluate(mirrorFiles(wA6)),
                "White e6 retains potential-crossover advantage over h6 for empty LEFT front");

        // Mirror color: Black d2 vs a2 (empty missing RIGHT front).
        check(Evaluation.evaluate(mirrorColors(wD7)) == Evaluation.evaluate(mirrorColors(wA7)),
                "Black d2 cannot cross into empty RIGHT front (scored same as non-border a2)");
        check(Evaluation.evaluate(mirrorColors(wD6)) > Evaluation.evaluate(mirrorColors(wA6)),
                "Black d3 retains potential-crossover advantage over a3 for empty RIGHT front");

        // Mirror color + file: Black e2 vs h2 (empty missing LEFT front).
        check(Evaluation.evaluate(mirrorFiles(mirrorColors(wD7))) == Evaluation.evaluate(mirrorFiles(mirrorColors(wA7))),
                "Black e2 cannot cross into empty LEFT front (scored same as non-border h2)");
        check(Evaluation.evaluate(mirrorFiles(mirrorColors(wD6))) > Evaluation.evaluate(mirrorFiles(mirrorColors(wA6))),
                "Black e3 retains potential-crossover advantage over h3 for empty LEFT front");

        // Reachable regression from PR review: White b5,b6,d7 vs Black c3,d3,f4,h3,h5; d7d8 gains LEFT flag.
        Game reachableD7 = new Game(2254007426875392L, 550301859840L, 0, 0, 0);
        int beforeD7D8 = Evaluation.evaluate(reachableD7);
        int afterD7D8 = -Evaluation.evaluate(reachableD7.play(move("d7", "d8")));
        check(afterD7D8 > beforeD7D8,
                "reachable d7d8 new-flag promotion improves White evaluation after rank-7 border fix");

        Game reachableE7 = mirrorFiles(reachableD7);
        int beforeE7E8 = Evaluation.evaluate(reachableE7);
        int afterE7E8 = -Evaluation.evaluate(reachableE7.play(move("e7", "e8")));
        check(afterE7E8 == afterD7D8 && beforeE7E8 == beforeD7D8 && afterE7E8 > beforeE7E8,
                "mirrored e7e8 new-flag promotion matches d7d8 and improves White evaluation");

        Game reachableD2 = mirrorColors(reachableD7);
        int beforeD2D1 = Evaluation.evaluate(reachableD2);
        int afterD2D1 = -Evaluation.evaluate(reachableD2.play(move("d2", "d1")));
        check(afterD2D1 == afterD7D8 && beforeD2D1 == beforeD7D8 && afterD2D1 > beforeD2D1,
                "mirrored Black d2d1 new-flag promotion matches d7d8 and improves Black evaluation");

        Game reachableE2 = mirrorFiles(reachableD2);
        int beforeE2E1 = Evaluation.evaluate(reachableE2);
        int afterE2E1 = -Evaluation.evaluate(reachableE2.play(move("e2", "e1")));
        check(afterE2E1 == afterD7D8 && beforeE2E1 == beforeD7D8 && afterE2E1 > beforeE2E1,
                "mirrored Black e2e1 new-flag promotion matches d7d8 and improves Black evaluation");
    }

    /** 3. Color symmetry, horizontal symmetry, and exact turn-flip sign negation. */
    private static void testSymmetryAndTurnFlip() {
        check(Evaluation.evaluate(Game.START) == 0, "symmetric opening evaluates to 0");

        List<Game> samples = new ArrayList<>();
        samples.add(Game.START);
        samples.add(state(0, Game.LEFT, 0, pieces("a6", "d4", "g3"), pieces("b5", "e6", "h4")));
        samples.add(state(1, Game.RIGHT, Game.LEFT, pieces("b3", "c5", "h6"), pieces("a4", "f5")));
        samples.add(state(0, 0, Game.RIGHT, pieces("d4"), pieces("e5", "c6")));

        Random rng = new Random(2026);
        for (int g = 0; g < 15; g++) {
            Game s = Game.START;
            int plies = 1 + rng.nextInt(24);
            for (int p = 0; p < plies && s.winner() == -1; p++) {
                List<Integer> legal = s.moves();
                s = s.play(legal.get(rng.nextInt(legal.size())));
            }
            if (s.winner() == -1) {
                samples.add(s);
            }
        }

        for (int i = 0; i < samples.size(); i++) {
            Game s = samples.get(i);
            int val = Evaluation.evaluate(s);
            int flipped = Evaluation.evaluate(flipTurn(s));
            int colorMirrored = Evaluation.evaluate(mirrorColors(s));
            int fileMirrored = Evaluation.evaluate(mirrorFiles(s));

            check(val == -flipped, "turn flip negates score on sample #" + i);
            check(val == colorMirrored, "vertical color mirror preserves score on sample #" + i);
            check(val == fileMirrored, "horizontal file mirror preserves score on sample #" + i);
            check(Math.abs(val) <= MAX_EVAL, "score within [-10000, 10000] on sample #" + i);
            check(Evaluation.evaluate(s) == val, "evaluation is deterministic on sample #" + i);
        }
    }

    /** 4. Threats (undefended vs defended, no double-counting), blocking/mobility, and bounds. */
    private static void testThreatsMobilityAndBounds() {
        // Threats: supported attacker (a3 defends b4) attacking undefended c5 (+15) > no threat (0).
        // Both sides already own LEFT flag so passed-pawn bonuses in LEFT do not confound the comparison.
        Game noThreat = state(0, Game.LEFT, Game.LEFT, pieces("a3", "b4", "g2"), pieces("d5", "g7"));
        Game undefendedThreat = state(0, Game.LEFT, Game.LEFT, pieces("a3", "b4", "g2"), pieces("c5", "g7"));
        Game targetDefended = state(0, Game.LEFT, Game.LEFT, pieces("a3", "b4", "g2"), pieces("c5", "d6", "g7"));
        Game targetUndefended = state(0, Game.LEFT, Game.LEFT, pieces("a3", "b4", "g2"), pieces("c5", "a6", "g7"));
        check(Evaluation.evaluate(undefendedThreat) > Evaluation.evaluate(noThreat),
                "threatening an undefended enemy pawn with a supported attacker scores higher than no threat");
        check(Evaluation.evaluate(targetUndefended) > Evaluation.evaluate(targetDefended),
                "threatening an undefended target scores higher than a defended target");

        // No double-counting: 2 pawns piling onto 1 target (b4 & d4 -> c5, while c5 threatens both)
        // scores strictly lower than 2 pawns attacking 2 distinct targets (b4 -> a5, f4 -> g5).
        Game doubleAttackOneTarget = state(0, 0, 0, pieces("b4", "d4", "f4"), pieces("c5", "h5"));
        Game twoDistinctTargets = state(0, 0, 0, pieces("b4", "d4", "f4"), pieces("a5", "g5"));
        check(Evaluation.evaluate(twoDistinctTargets) > Evaluation.evaluate(doubleAttackOneTarget),
                "two distinct targets score better than two pawns piling onto one target (no double count)");

        // Blocking / mobility: Black d6 blocked by Black d5 (2 moves) vs unblocked b6 (3 moves),
        // with identical material, ranks, missing fronts, and zero threats.
        Game blackUnblocked = state(0, 0, 0, pieces("a2", "h2"), pieces("b6", "d5", "h7"));
        Game blackSelfBlocked = state(0, 0, 0, pieces("a2", "h2"), pieces("d6", "d5", "h7"));
        check(Evaluation.evaluate(blackSelfBlocked) > Evaluation.evaluate(blackUnblocked),
                "reducing opponent mobility (blocking) increases evaluation");

        // Extreme artificial state stays within [-10_000, 10_000].
        Game extremeWhite = state(0, Game.LEFT, 0,
                pieces("a7", "b7", "c7", "d7", "e7", "f7", "g7", "h7"), pieces("a2"));
        Game extremeBlack = mirrorColors(extremeWhite);
        int ew = Evaluation.evaluate(extremeWhite);
        int eb = Evaluation.evaluate(extremeBlack);
        check(ew <= MAX_EVAL && ew >= -MAX_EVAL, "extreme white state bounded");
        check(eb <= MAX_EVAL && eb >= -MAX_EVAL, "extreme black state bounded");
        check(ew == eb, "extreme states respect color symmetry");
    }

    /** 5 & 6. orderMoves permutation invariants, tactical ordering, edge cases, and search equivalence. */
    private static void testMoveOrderingAndEdgeCases() {
        // Empty legalMoves -> empty array (with -1 and with arbitrary preferred).
        check(Evaluation.orderMoves(Game.START, List.of(), -1).length == 0,
                "empty legalMoves with -1 returns empty array");
        check(Evaluation.orderMoves(Game.START, List.of(), move("a2", "a3")).length == 0,
                "empty legalMoves with preferred move returns empty array");

        // Permutation, immutability, preferredMove first, illegal preferred ignored, order-independence.
        Random rng = new Random(99);
        Game s = Game.START;
        for (int step = 0; step < 30 && s.winner() == -1; step++) {
            List<Integer> legal = s.moves();
            List<Integer> snapshot = new ArrayList<>(legal);

            int pref = legal.get(legal.size() - 1);
            int[] withPref = Evaluation.orderMoves(s, legal, pref);
            check(legal.equals(snapshot), "orderMoves does not mutate legalMoves");
            check(withPref.length == legal.size(), "ordered length matches legalMoves");
            check(withPref[0] == pref, "legal preferredMove placed first");
            check(toSet(withPref).equals(new HashSet<>(legal)), "exact permutation with preferredMove");

            int[] withoutPref = Evaluation.orderMoves(s, legal, -1);
            check(withoutPref.length == legal.size() && toSet(withoutPref).equals(new HashSet<>(legal)),
                    "exact permutation with -1");

            // Illegal preferred move must be ignored and never added.
            int illegalMove = 0; // a1 -> a1 is never legal
            int[] withIllegal = Evaluation.orderMoves(s, legal, illegalMove);
            check(Arrays.equals(withoutPref, withIllegal),
                    "illegal preferredMove ignored identically to -1");

            // Reversed input order must yield identical deterministic output.
            List<Integer> reversed = new ArrayList<>(legal);
            Collections.reverse(reversed);
            int[] fromReversed = Evaluation.orderMoves(s, reversed, -1);
            check(Arrays.equals(withoutPref, fromReversed),
                    "tie-breaking is deterministic and independent of input order");

            s = s.play(legal.get(rng.nextInt(legal.size())));
        }

        // Tactical priority: immediate 2nd-flag win ordered first; wasteful repeat-flag ordered last.
        Game winPos = state(0, Game.LEFT, 0,
                pieces("a7", "c4", "f5", "h7"), pieces("d5", "b6"));
        int[] orderedWin = Evaluation.orderMoves(winPos, winPos.moves(), -1);
        check(orderedWin[0] == move("h7", "h8"),
                "immediate 2nd-flag winning move h7->h8 ordered first");
        check(orderedWin[orderedWin.length - 1] == move("a7", "a8"),
                "wasteful repeat-flag move a7->a8 ordered last");

        // Tactical priority: immediate immobilization win ordered before 1st-flag promotion.
        Game immobPos = state(0, 0, 0, pieces("a7", "c4"), pieces("d5"));
        int[] orderedImmob = Evaluation.orderMoves(immobPos, immobPos.moves(), -1);
        check(orderedImmob[0] == move("c4", "d5"),
                "immediate immobilization capture win c4xd5 ordered before 1st-flag promotion a7->a8");

        // Tactical priority: 1st missing flag (non-winning) > capture > missing-front quiet advance.
        Game firstFlagPos = state(0, 0, 0, pieces("c4", "f4", "h7"), pieces("d5", "a6"));
        int[] orderedFirstFlag = Evaluation.orderMoves(firstFlagPos, firstFlagPos.moves(), -1);
        check(indexOf(orderedFirstFlag, move("h7", "h8")) < indexOf(orderedFirstFlag, move("c4", "d5")),
                "1st missing flag ordered before capture");
        check(indexOf(orderedFirstFlag, move("c4", "d5")) < indexOf(orderedFirstFlag, move("f4", "f5")),
                "capture ordered before missing-front quiet advance");

        // Tactical priority: missing-front quiet advance > already-won-front quiet advance.
        Game frontQuietPos = state(0, Game.LEFT, 0, pieces("b4", "c4", "f4"), pieces("d5", "a6"));
        int[] orderedFrontQuiet = Evaluation.orderMoves(frontQuietPos, frontQuietPos.moves(), -1);
        check(indexOf(orderedFrontQuiet, move("c4", "d5")) < indexOf(orderedFrontQuiet, move("f4", "f5")),
                "capture ordered before missing-front quiet advance");
        check(indexOf(orderedFrontQuiet, move("f4", "f5")) < indexOf(orderedFrontQuiet, move("b4", "b5")),
                "missing-front quiet advance ordered before already-won-front advance");

        // Fixed-depth search equivalence: ordering must NEVER change Minimax score.
        Game mid = Game.START.play(move("e2", "e3")).play(move("d7", "d6"))
                .play(move("b2", "b3")).play(move("g7", "g6"));
        Search.Result plain = Search.searchAtDepth(mid, 4, false);
        Search.Result sorted = Search.searchAtDepth(mid, 4, true);
        check(plain.score() == sorted.score(),
                "searchAtDepth(4) returns identical score with and without move ordering");
        check(sorted.visitedNodes() <= plain.visitedNodes(),
                "move ordering does not increase visited nodes on opening test position");
    }

    /** 6 (cont.). Cost measurement for evaluate() and orderMoves(). */
    private static void measureCost() {
        Game[] positions = {
                Game.START,
                state(0, Game.LEFT, 0, pieces("a6", "d4", "f5", "h6"), pieces("b5", "c3", "e6", "g5")),
                state(1, Game.RIGHT, Game.LEFT, pieces("b3", "c5", "e4", "h6"), pieces("a4", "d5", "f5", "g3")),
                state(0, 0, 0, pieces("a3", "b4", "d4", "f3", "h4"), pieces("a6", "c5", "e5", "g6", "h5"))
        };
        List<List<Integer>> moveLists = new ArrayList<>();
        for (Game p : positions) {
            moveLists.add(p.moves());
        }

        // Warmup
        long sink = 0;
        for (int i = 0; i < 20_000; i++) {
            Game p = positions[i & 3];
            sink += Evaluation.evaluate(p);
            int[] ord = Evaluation.orderMoves(p, moveLists.get(i & 3), -1);
            sink += ord.length;
        }

        int evalIters = 200_000;
        long t0 = System.nanoTime();
        for (int i = 0; i < evalIters; i++) {
            sink += Evaluation.evaluate(positions[i & 3]);
        }
        long evalNanos = System.nanoTime() - t0;

        int orderIters = 50_000;
        long t1 = System.nanoTime();
        for (int i = 0; i < orderIters; i++) {
            int[] ord = Evaluation.orderMoves(positions[i & 3], moveLists.get(i & 3), -1);
            sink += ord[0];
        }
        long orderNanos = System.nanoTime() - t1;

        double evalNsPerCall = (double) evalNanos / evalIters;
        double orderNsPerCall = (double) orderNanos / orderIters;
        check(sink != Long.MIN_VALUE, "prevent dead-code elimination");
        check(evalNsPerCall < 50_000.0, "evaluate() stays lightweight (< 50 us/call)");
        check(orderNsPerCall < 200_000.0, "orderMoves() stays lightweight (< 200 us/call)");
        System.out.printf("Cost benchmark: evaluate=%.1f ns/call, orderMoves=%.1f ns/call%n",
                evalNsPerCall, orderNsPerCall);
    }

    private static Set<Integer> toSet(int[] arr) {
        Set<Integer> set = new HashSet<>();
        for (int v : arr) {
            set.add(v);
        }
        return set;
    }

    private static int indexOf(int[] arr, int target) {
        for (int i = 0; i < arr.length; i++) {
            if (arr[i] == target) {
                return i;
            }
        }
        return -1;
    }

    public static void main(String[] args) {
        testMaterialFlagsAndAdvancement();
        testMissingFrontAndCrossover();
        testSymmetryAndTurnFlip();
        testThreatsMobilityAndBounds();
        testMoveOrderingAndEdgeCases();
        measureCost();
        System.out.println("EvaluationTest passed: " + passed + " checks");
    }
}
