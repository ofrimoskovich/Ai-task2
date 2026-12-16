import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.atomic.AtomicInteger;

/** Exact-score, optimal-move and cancellation regressions for AI5 search optimizations. */
public final class AdvancedSearchTest {
    private static int checks;
    private static final int WIN = 1_000_000;

    private static void check(boolean ok, String description) {
        if (!ok) throw new AssertionError(description);
        checks++;
    }

    static List<Game> positions(long seed, int count) {
        Random r = new Random(seed);
        List<Game> positions = new ArrayList<>();
        for (int j=0; positions.size()<count; j++) {
            Game s=Game.START;
            for (int i=0, n=4+4*(j%7); i<n && s.winner()<0; i++) {
                var legal=s.moves();
                s=s.play(legal.get(r.nextInt(legal.size())));
            }
            if (s.winner()<0 && s.moves().size()>1) positions.add(s);
        }
        return positions;
    }

    /** Fixed-depth reference score of a child, corrected to its root's ply. */
    private static int moveValue(Game state, int selected, int depth) {
        Game child=state.play(selected);
        int score;
        if (child.winner()>=0) score=child.winner()==child.turn()?WIN:-WIN;
        else if (depth==1) score=Evaluation.evaluate(child);
        else score=Search.searchAtDepth(child,depth-1,false).score();
        if (score>10_000) score--;
        if (score< -10_000) score++;
        return -score;
    }

    public static void main(String[] args) {
        var positions=positions(772091,120);
        long[] totalNodes=new long[4];
        int i=0;
        for (Game state:positions) {
            int depth=3+(i++%4);
            var reference=Search.searchAtDepth(state,depth,false);
            for (int config=0;config<4;config++) {
                boolean table=(config&1)!=0;
                int window=(config&2)!=0?120:0;
                var result=Search.searchIterativelyConfigured(state,depth,()->false,table,window);
                int d=result.completedDepth();
                check(d>=1 && d<=depth,"completed depth");
                check(state.moves().contains(result.move()),"legal move");
                int exact= d==depth?reference.score():Search.searchAtDepth(state,d,false).score();
                check(exact==result.score(),"exact score for config "+config+" depth "+d);
                check(moveValue(state,result.move(),d)==exact,"selected move is optimal at completed depth");
                if (d<depth) check(result.score()>=WIN-d,"early stop only after proven win");
                totalNodes[config]+=result.visitedNodes();
            }
            // A width of one forces repeated fail-high/low in nontrivial positions.
            var narrow=Search.searchIterativelyConfigured(state,depth,()->false,true,1);
            int exact=Search.searchAtDepth(state,narrow.completedDepth(),false).score();
            check(narrow.score()==exact,"narrow window always repaired");
            check(moveValue(state,narrow.move(),narrow.completedDepth())==exact,"narrow selected move exact");
        }
        // Deterministic cancellation at many points, including failed aspiration searches.
        Game s=Game.START;
        for(int limit:new int[]{1,5,20,50,100,200,500,1000,2000,4000,5000,10000}) {
            AtomicInteger calls=new AtomicInteger();
            var r=Search.searchIterativelyConfigured(s,7,()->calls.incrementAndGet()>limit,true,1);
            check(s.moves().contains(r.move()),"legal cancellation fallback");
            if(r.completedDepth()>0){
                var exact=Search.searchAtDepth(s,r.completedDepth(),false);
                check(r.score()==exact.score(),"cancel only publishes completed exact value");
                check(moveValue(s,r.move(),r.completedDepth())==exact.score(),"cancel only publishes optimal move");
            }
        }
        System.out.printf("AdvancedSearchTest: %d checks, ablation nodes plain=%d table=%d window=%d combined=%d%n",
                checks,totalNodes[0],totalNodes[1],totalNodes[2],totalNodes[3]);
    }
}
