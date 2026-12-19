import java.io.*;

/** Supplied adapter. Send diagnostic messages only to System.err. */
public final class Runner {
    public static void main(String[] args) throws Exception {
        if(args.length>0 && args[0].equals("--check")) {
            Game s=Game.START;
            for(int n=0; n<96 && s.winner()==-1; n++) {
                int m=Agent.chooseMove(s,2000);
                if(!s.moves().contains(m)) throw new IllegalArgumentException("Illegal move");
                s=s.play(m);
            }
            if(s.winner()==-1) throw new AssertionError("Game did not terminate");
            System.out.println("Self-play OK");
            return;
        }
        BufferedReader in=new BufferedReader(new InputStreamReader(System.in));
        System.out.println("READY");
        for(String line; (line=in.readLine())!=null;) {
            String[] a=line.split(" ");
            Game s=new Game(Long.parseLong(a[0]),Long.parseLong(a[1]),Integer.parseInt(a[2]),
                            Integer.parseInt(a[3]),Integer.parseInt(a[4]));
            int move=Agent.chooseMove(s,Integer.parseInt(a[5]));
            if(!s.moves().contains(move)) throw new IllegalArgumentException("Illegal move");
            System.out.println(Game.notation(move));
        }
    }
}
