import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * L6 controlled evaluation & move-ordering experiment harness.
 *
 * <p>Compares:
 * <ol>
 *   <li>V1 (new Evaluation, depth 2, no move ordering) vs V0 (course starter Agent logic, depth 2)</li>
 *   <li>V1 vs V0-same-search (same Negamax/terminal scoring, starter evaluation) at depth 2 and depth 4</li>
 *   <li>V2 (V1 + move ordering) vs V1 node-count and wall-time reduction at depth 2, 4, and 5</li>
 *   <li>Missing-front preference demonstration (a6, h6 vs c3 with LEFT vs RIGHT flag)</li>
 * </ol>
 */
public final class EvalExperiment {
    private static final String[][] OPENINGS = {
            {},
            {"e2e3", "d7d6", "b2b3", "g7g6"},
            {"b2b3", "f7f6", "b3b4", "f6f5", "b4b5", "f5f4", "b5b6", "f4f3", "b6a7", "f3g2", "a7a8", "g2g1"},
            {"g2g3", "c7c6", "c2c3", "g7g6", "g3g4", "c6c5", "c3c4", "g6g5"}
    };

    private static int parseMove(Game state, String notation) {
        for (int move : state.moves()) {
            if (Game.notation(move).equals(notation)) {
                return move;
            }
        }
        throw new IllegalArgumentException("Illegal opening move: " + notation);
    }

    private static Game applyOpening(String[] seq) {
        Game state = Game.START;
        for (String moveStr : seq) {
            state = state.play(parseMove(state, moveStr));
        }
        return state;
    }

    /** Exact replica of java/Agent.java (V0 baseline) so it can be run without class-name collision. */
    private static int evalV0(Game s) {
        int score = 100 * (Long.bitCount(s.white()) - Long.bitCount(s.black()))
                + 160 * (Integer.bitCount(s.whiteFlags()) - Integer.bitCount(s.blackFlags()));
        return s.turn() == 0 ? score : -score;
    }

    private record V0Res(int value, int move) {}

    private static V0Res searchV0(Game s, int depth, int alpha, int beta) {
        List<Integer> legal = s.moves();
        if (legal.isEmpty()) return new V0Res(-10_000, -1);
        if (depth == 0) return new V0Res(evalV0(s), -1);
        int best = -20_000;
        int choice = legal.get(0);
        for (int m : legal) {
            int val = -searchV0(s.play(m), depth - 1, -beta, -alpha).value();
            if (val > best) {
                best = val;
                choice = m;
            }
            alpha = Math.max(alpha, best);
            if (alpha >= beta) break;
        }
        return new V0Res(best, choice);
    }

    private static int chooseV0(Game state) {
        return searchV0(state, 2, -20_000, 20_000).move();
    }

    /** Controlled O1 baseline using identical Negamax + terminal scoring to Search.java. */
    private static int chooseO1SameSearch(Game state, int depth) {
        List<Integer> legal = state.moves();
        int alpha = -2_000_000;
        int beta = 2_000_000;
        int best = -2_000_000;
        int bestMove = legal.get(0);
        for (int m : legal) {
            int score = -negamaxO1(state.play(m), depth - 1, -beta, -alpha, 1);
            if (score > best) {
                best = score;
                bestMove = m;
            }
            alpha = Math.max(alpha, best);
            if (alpha >= beta) break;
        }
        return bestMove;
    }

    private static int negamaxO1(Game s, int depth, int alpha, int beta, int ply) {
        if (s.whiteFlags() == 3) return s.turn() == 0 ? 1_000_000 - ply : -1_000_000 + ply;
        if (s.blackFlags() == 3) return s.turn() == 1 ? 1_000_000 - ply : -1_000_000 + ply;
        List<Integer> legal = s.moves();
        if (legal.isEmpty()) return -1_000_000 + ply;
        if (depth == 0) return evalV0(s);
        int best = -2_000_000;
        for (int m : legal) {
            int score = -negamaxO1(s.play(m), depth - 1, -beta, -alpha, ply + 1);
            if (score > best) best = score;
            if (best > alpha) alpha = best;
            if (alpha >= beta) break;
        }
        return best;
    }

    private static void runMatchVsBaseline(String label, int depth, boolean useOrdering, boolean sameSearchBaseline) {
        int winsTotal = 0;
        int winsWhite = 0;
        int winsBlack = 0;
        int flagsScoredTotal = 0;
        long totalNodes = 0;
        long totalNanos = 0;

        System.out.println("=== " + label + " ===");
        int gameIdx = 0;
        for (int o = 0; o < OPENINGS.length; o++) {
            for (int ourColor = 0; ourColor <= 1; ourColor++) {
                gameIdx++;
                Game s = applyOpening(OPENINGS[o]);
                long gameNodes = 0;
                long gameNanos = 0;
                int plies = 0;
                while (s.winner() == -1 && plies < 120) {
                    int move;
                    if (s.turn() == ourColor) {
                        long t0 = System.nanoTime();
                        Search.Result r = Search.searchAtDepth(s, depth, useOrdering);
                        gameNanos += System.nanoTime() - t0;
                        gameNodes += r.visitedNodes();
                        move = r.move();
                    } else {
                        move = sameSearchBaseline ? chooseO1SameSearch(s, depth) : chooseV0(s);
                    }
                    if (!s.moves().contains(move)) {
                        throw new AssertionError("Illegal move produced in game " + gameIdx);
                    }
                    s = s.play(move);
                    plies++;
                }
                int w = s.winner();
                boolean won = w == ourColor;
                if (won) {
                    winsTotal++;
                    if (ourColor == 0) winsWhite++; else winsBlack++;
                }
                int ourFlags = Integer.bitCount(ourColor == 0 ? s.whiteFlags() : s.blackFlags());
                flagsScoredTotal += ourFlags;
                totalNodes += gameNodes;
                totalNanos += gameNanos;
                System.out.printf("Game %d (opening=%d, ourColor=%s): winner=%s, ourFlags=%d, nodes=%d, wall_ms=%.2f%n",
                        gameIdx, o, ourColor == 0 ? "White" : "Black",
                        w == 0 ? "White" : "Black", ourFlags, gameNodes, gameNanos / 1e6);
            }
        }
        System.out.printf("Summary %s: %d/8 wins (White %d/4, Black %d/4), totalFlags=%d, totalNodes=%d, totalWallMs=%.2f%n%n",
                label, winsTotal, winsWhite, winsBlack, flagsScoredTotal, totalNodes, totalNanos / 1e6);
    }

    private static void compareMoveOrderingNodes() {
        System.out.println("=== V1 (unordered) vs V2 (ordered) Node & Wall-Time Reduction ===");
        List<Game> suite = new ArrayList<>();
        for (String[] op : OPENINGS) {
            suite.add(applyOpening(op));
        }
        Random rng = new Random(12345);
        for (int i = 0; i < 6; i++) {
            Game s = Game.START;
            for (int p = 0; p < 10 && s.winner() == -1; p++) {
                List<Integer> legal = s.moves();
                s = s.play(legal.get(rng.nextInt(legal.size())));
            }
            if (s.winner() == -1) suite.add(s);
        }

        // Warmup
        for (Game s : suite) {
            Search.searchAtDepth(s, 3, false);
            Search.searchAtDepth(s, 3, true);
        }

        for (int depth : new int[]{2, 4, 5}) {
            long n1 = 0, n2 = 0;
            long t1 = 0, t2 = 0;
            for (Game s : suite) {
                long a = System.nanoTime();
                Search.Result r1 = Search.searchAtDepth(s, depth, false);
                t1 += System.nanoTime() - a;

                long b = System.nanoTime();
                Search.Result r2 = Search.searchAtDepth(s, depth, true);
                t2 += System.nanoTime() - b;

                if (r1.score() != r2.score()) {
                    throw new AssertionError("Score mismatch at depth " + depth
                            + ": unordered=" + r1.score() + ", ordered=" + r2.score());
                }
                n1 += r1.visitedNodes();
                n2 += r2.visitedNodes();
            }
            double nodeRed = 100.0 * (1.0 - (double) n2 / n1);
            double timeRed = 100.0 * (1.0 - (double) t2 / t1);
            System.out.printf("Depth %d (%d positions): V1_nodes=%d, V2_nodes=%d (%.1f%% fewer nodes), V1_ms=%.2f, V2_ms=%.2f (%.1f%% faster)%n",
                    depth, suite.size(), n1, n2, nodeRed, t1 / 1e6, t2 / 1e6, timeRed);
        }
        System.out.println();
    }

    private static void printMissingFrontCaseStudy() {
        System.out.println("=== Missing-Front Case Study (White a6, h6 vs Black c3) ===");
        long white = (1L << 40) | (1L << 47); // a6, h6
        long black = 1L << 18;                // c3

        Game needRight = new Game(white, black, Game.LEFT, Game.RIGHT, 0);
        int h6h7 = (47 << 6) | 55;
        int a6a7 = (40 << 6) | 48;
        int scoreH6H7Right = -Evaluation.evaluate(needRight.play(h6h7));
        int scoreA6A7Right = -Evaluation.evaluate(needRight.play(a6a7));
        int v0Right = chooseV0(needRight);
        Search.Result rRight = Search.searchAtDepth(needRight, 2, true);
        System.out.printf("whiteFlags=1 (LEFT owned, RIGHT missing): eval(h6->h7)=%d, eval(a6->a7)=%d, V0_choice=%s, V2_choice=%s%n",
                scoreH6H7Right, scoreA6A7Right, Game.notation(v0Right), Game.notation(rRight.move()));

        Game needLeft = new Game(white, black, Game.RIGHT, Game.RIGHT, 0);
        int scoreA6A7Left = -Evaluation.evaluate(needLeft.play(a6a7));
        int scoreH6H7Left = -Evaluation.evaluate(needLeft.play(h6h7));
        int v0Left = chooseV0(needLeft);
        Search.Result rLeft = Search.searchAtDepth(needLeft, 2, true);
        System.out.printf("whiteFlags=2 (RIGHT owned, LEFT missing): eval(a6->a7)=%d, eval(h6->h7)=%d, V0_choice=%s, V2_choice=%s%n",
                scoreA6A7Left, scoreH6H7Left, Game.notation(v0Left), Game.notation(rLeft.move()));
    }

    public static void main(String[] args) {
        runMatchVsBaseline("V1 (depth 2, unordered) vs V0 (course starter)", 2, false, false);
        runMatchVsBaseline("V2 (depth 2, ordered) vs V0 (course starter)", 2, true, false);
        runMatchVsBaseline("V1 (depth 2, unordered) vs O1 (same Search, starter eval)", 2, false, true);
        runMatchVsBaseline("V2 (depth 4, ordered) vs O1 (same Search, starter eval)", 4, true, true);
        compareMoveOrderingNodes();
        printMissingFrontCaseStudy();
    }
}
