import java.util.HashSet;
import java.util.Random;
import java.util.Set;

/** AI5 terminal utility and safe fallback: check against the unmodified Game. */
public final class ImmediateWinTest {
    private static int checks;
    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
        checks++;
    }
    public static void main(String[] args) {
        Random random = new Random(251219);
        int wins = 0, flagWins = 0, immobilizationWins = 0;
        int[] bySide = new int[2];
        for (int trial = 0; trial < 500; trial++) {
            Game state = Game.START;
            while (state.winner() < 0) {
                var legal = state.moves();
                Set<Integer> winning = new HashSet<>();
                for (int move : legal) {
                    if (state.play(move).winner() == state.turn()) winning.add(move);
                }
                if (legal.size() > 1) {
                    int chosen = Agent.chooseMove(state, 5);
                    check(legal.contains(chosen), "always legal");
                    if (!winning.isEmpty()) {
                        check(winning.contains(chosen), "immediate win must not be missed at 5 ms");
                        for (int time : new int[]{3, 5, 16, 18, 19, 20, 25, 35, 50, 100, 250, 2000}) {
                            check(winning.contains(Agent.chooseMove(state, time)), "immediate win at " + time + " ms");
                        }
                        wins++;
                        bySide[state.turn()]++;
                        Game after = state.play(chosen);
                        if (after.whiteFlags() == 3 || after.blackFlags() == 3) flagWins++;
                        else immobilizationWins++;
                    } else {
                        check(chosen == legal.get(0), "nonwinning zero-allocation fallback preserved");
                    }
                }
                state = state.play(legal.get(random.nextInt(legal.size())));
            }
        }
        check(wins > 0 && flagWins > 0 && immobilizationWins > 0, "both termination mechanisms tested");
        check(bySide[0] > 0 && bySide[1] > 0, "both colors tested");
        System.out.printf("ImmediateWinTest: %d checks, %d immediate-win positions, White=%d Black=%d, flags=%d immobilizations=%d%n",
                checks, wins, bySide[0], bySide[1], flagWins, immobilizationWins);
    }
}
