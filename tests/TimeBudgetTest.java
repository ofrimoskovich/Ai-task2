import java.util.List;
import java.util.Random;

/** O4: deterministic clock checks, allocation invariants and engine equivalence. */
public final class TimeBudgetTest {
    private static int passed;
    private static final long MS = 1_000_000L;

    private static final class FakeClock {
        long cpu, wall;
    }

    private static void check(boolean condition, String description) {
        if (!condition) throw new AssertionError(description);
        passed++;
    }

    private static long bit(String square) {
        return 1L << (8 * (square.charAt(1) - '1') + square.charAt(0) - 'a');
    }

    private static void clockTests() {
        FakeClock f = new FakeClock();
        Search.TimeBudget t = new Search.TimeBudget(20, 100, 0, () -> f.cpu, () -> f.wall);
        check(!t.getAsBoolean(), "fresh budget");
        f.wall = 8 * MS; f.cpu = 7 * MS;
        check(!t.getAsBoolean(), "CPU below deadline");
        f.wall = 60 * MS; f.cpu = 12 * MS;
        check(!t.getAsBoolean(), "allow preemption when CPU time remains");
        f.wall = 61 * MS; f.cpu = 20 * MS;
        check(t.getAsBoolean(), "CPU deadline reached");
        check(t.getAsBoolean(), "expiration is sticky");

        FakeClock missing = new FakeClock();
        missing.cpu = -1;
        Search.TimeBudget fallback = new Search.TimeBudget(15, 40, 0,
                () -> missing.cpu, () -> missing.wall);
        missing.wall = 14 * MS;
        check(!fallback.getAsBoolean(), "wall fallback below budget");
        missing.wall = 15 * MS;
        check(fallback.getAsBoolean(), "wall fallback at deadline");

        FakeClock regressed = new FakeClock();
        regressed.cpu = 10 * MS;
        Search.TimeBudget broken = new Search.TimeBudget(10, 40, 0,
                () -> regressed.cpu, () -> regressed.wall);
        regressed.cpu = 2 * MS; regressed.wall = 11 * MS;
        check(broken.getAsBoolean(), "regressing CPU clock falls back to wall");

        FakeClock frozen = new FakeClock();
        Search.TimeBudget hard = new Search.TimeBudget(30, 40, 0, () -> 0L, () -> frozen.wall);
        frozen.wall = 39 * MS;
        check(!hard.getAsBoolean(), "secondary hard wall cap below limit");
        frozen.wall = 40 * MS;
        check(hard.getAsBoolean(), "frozen CPU cannot exceed hard wall limit");

        FakeClock cold = new FakeClock();
        cold.wall = 8 * MS;
        Search.TimeBudget startup = new Search.TimeBudget(10, 50, 0,
                () -> cold.cpu, () -> cold.wall);
        check(!startup.getAsBoolean(), "startup charged within budget");
        cold.cpu = 2 * MS; cold.wall = 10 * MS;
        check(startup.getAsBoolean(), "clock initialization charged");

        FakeClock coldOver = new FakeClock();
        coldOver.wall = 20 * MS;
        Search.TimeBudget exhausted = new Search.TimeBudget(10, 50, 0,
                () -> coldOver.cpu, () -> coldOver.wall);
        check(exhausted.getAsBoolean(), "abort after over-budget initialization");
    }

    private static void allocationTests() {
        Game opening = Game.START;
        Game endgame = new Game(bit("h6") | bit("a6"), bit("c3"), 1, 2, 0);
        Game midgame = new Game(bit("a3") | bit("d4") | bit("h2"),
                bit("b6") | bit("e5") | bit("g7"), 0, 0, 1);
        check(Search.allocateTimeMs(opening, 2000) > 25,
              "opening uses more CPU than O3 provisional cap");
        check(Search.allocateTimeMs(opening, 50) > 0,
              "small remaining budget still permits a short search");
        check(Search.allocateTimeMs(endgame, 250) > Search.allocateTimeMs(opening, 250),
              "allocate more to urgent endgame than opening with equal remaining CPU");

        for (Game state : List.of(opening, endgame, midgame)) {
            int previous = 0;
            for (int remaining = 0; remaining <= 2000; remaining++) {
                int budget = Search.allocateTimeMs(state, remaining);
                check(budget >= 0 && budget <= Math.max(0, remaining - 16),
                      "allocation never consumes reserve");
                check(budget >= previous, "monotone budget for same state");
                previous = budget;
            }
            for (int remaining : new int[]{0, 1, 5, 10, 16, 20, 50, 250, 2000}) {
                check(state.moves().contains(Agent.chooseMove(state, remaining)),
                      "legal move for remaining CPU " + remaining);
            }
        }
        Game forced = new Game(bit("a3"), bit("h7"), 0, 0, 0);
        check(forced.moves().size() == 1 && Agent.chooseMove(forced, 1) == forced.moves().get(0),
              "only legal move returned without search");
        Game terminal = new Game(0, bit("h7"), 0, 0, 0);
        check(Agent.chooseMove(terminal, 250) == -1, "terminal state sentinel");
    }

    private static void engineEquivalenceTests() {
        Random random = new Random(20261215);
        for (int i = 0; i < 20_000; i++) {
            long white = random.nextLong() & 0x00ffffffffffff00L;
            long black = random.nextLong() & 0x00ffffffffffff00L & ~white;
            int whiteFlags = random.nextInt(4), blackFlags = random.nextInt(4);
            for (int turn = 0; turn <= 1; turn++) {
                Game state = new Game(white, black, whiteFlags, blackFlags, turn);
                check(Search.hasAnyLegalMove(state) == !state.moves().isEmpty(),
                      "allocation-free leaf legal-move check " + i + "/" + turn);
            }
        }
        for (int game = 0; game < 100; game++) {
            Game s = Game.START;
            while (true) {
                List<Integer> legal = s.moves();
                check(Search.hasAnyLegalMove(s) == !legal.isEmpty(),
                      "reachable position equivalence " + game);
                if (legal.isEmpty()) break;
                s = s.play(legal.get(random.nextInt(legal.size())));
            }
        }
    }

    public static void main(String[] args) {
        clockTests();
        allocationTests();
        engineEquivalenceTests();
        System.out.println("O4 clock/allocation/leaf equivalence checks passed: " + passed);
    }
}
