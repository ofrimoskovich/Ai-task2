import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
/** Independent minimax oracle and targeted terminal/flag/time boundaries. */
public final class EdgeOracleTest {
    static final int WIN=1_000_000;
    static long checks, nodes;
    static void check(boolean ok, String label) { if (!ok) throw new AssertionError(label); checks++; }
    static int oracle(Game s, int depth, int ply) {
        nodes++;
        int winner=s.winner();
        if (winner>=0) return winner==s.turn()?WIN-ply:-WIN+ply;
        if (depth==0) return Evaluation.evaluate(s);
        int best=-2*WIN;
        for (int m:s.moves()) best=Math.max(best,-oracle(s.play(m),depth-1,ply+1));
        return best;
    }
    static long bits(String squares) { long bits=0; for(String a:squares.split(" ")) if(!a.isEmpty()) bits|=1L<<((a.charAt(1)-'1')*8+a.charAt(0)-'a'); return bits; }
    static Game g(String w,String b,int wf,int bf,int turn) {return new Game(bits(w),bits(b),wf,bf,turn);}
    static Game reflect(Game s) {return new Game(Long.reverseBytes(s.black()),Long.reverseBytes(s.white()),s.blackFlags(),s.whiteFlags(),1-s.turn());}
    static void crossCheck(Game s,int depth) {
        int expected=oracle(s,depth,0);
        for(boolean order: new boolean[]{false,true}) {
            var result=Search.searchAtDepth(s,depth,order);
            check(result.score()==expected,"fixed exact: "+s+" depth="+depth);
            if(s.winner()>=0) check(result.move()==-1,"terminal sentinel");
            else {
                check(s.moves().contains(result.move()),"fixed legal");
                check(-oracle(s.play(result.move()),depth-1,1)==expected,"fixed optimal move");
            }
        }
        for(int window:new int[]{0,1,120}) {
            var result=Search.searchIterativelyConfigured(s,depth,()->false,true,window);
            if(s.winner()>=0) {check(result.move()==-1&&result.score()==expected,"iter terminal");continue;}
            check(s.moves().contains(result.move()),"iter legal");
            check(result.completedDepth()>0,"nonempty completed depth");
            int d=result.completedDepth();
            int ref=d==depth?expected:oracle(s,d,0);
            check(result.score()==ref,"iter exact: "+s+" depth="+d);
            check(-oracle(s.play(result.move()),d-1,1)==ref,"iter optimal move");
        }
        if(s.winner()<0) {
            check(Evaluation.evaluate(s)==Evaluation.evaluate(reflect(s)),"color/rank symmetry");
            for(int m:s.moves()) {
                Game next=s.play(m);
                check((next.white()&next.black())==0,"nonoverlap after move");
                check((next.whiteFlags()&s.whiteFlags())==s.whiteFlags()&&(next.blackFlags()&s.blackFlags())==s.blackFlags(),"persistent flags");
            }
        }
    }
    public static void main(String[] args) {
        var positions=new ArrayList<Game>();
        // terminal: flag wins, turn immobility, forced capture, edges, repeat flag, cross-front, same board with different flags
        for(Game s:List.of(g("a2 h7","b6",1,0,0),g("a2 h7","b6",2,0,0),g("d4","e5",0,0,0),g("a4","a5",0,0,0),g("h4","h5",0,0,1),g("a2","h7",3,0,1),g("a2","h7",0,3,0),g("","h7",0,0,0),g("a7 d7 h7","b5 f5",1,2,0),g("d4 e4","d5 e5",0,0,0),g("a4 h4","a5 h5",0,0,0),g("h6 a6","c3",1,2,0))) {positions.add(s);positions.add(reflect(s));}
        Random rng=new Random(6331972);
        for (int i=0;i<180;i++) {
            Game s=Game.START;
            int steps=4+rng.nextInt(75);
            for(int j=0;j<steps&&s.winner()<0;j++){var ms=s.moves();s=s.play(ms.get(rng.nextInt(ms.size())));}
            positions.add(s);positions.add(reflect(s));
        }
        int n=0;for(Game s:positions) crossCheck(s, 1+(n++%4));
        // Cancellation is deterministic, including before first node and during a narrow-window retry.
        for(Game s:positions.subList(0,24)) for(int cutoff:new int[]{0,1,2,3,5,10,20,50,100,300,1000}) {
            AtomicInteger calls=new AtomicInteger();
            var r=Search.searchIterativelyConfigured(s,5,()->calls.incrementAndGet()>cutoff,true,1);
            if(s.winner()>=0) {check(r.move()==-1,"cancel terminal");continue;}
            check(s.moves().contains(r.move()),"cancel legal");
            if(r.completedDepth()>0){int d=r.completedDepth(); int ref=oracle(s,d,0);check(r.score()==ref,"cancel score");check(-oracle(s.play(r.move()),d-1,1)==ref,"cancel optimal");}
        }
        System.out.printf("EdgeOracleTest: %,d checks; %,d independent oracle nodes; %d roots%n",checks,nodes,positions.size());
    }
}
