import java.util.*;

/** Immutable state. White = 0, Black = 1. Bit 0 is a1 and bit 63 is h8.
 * Flag 1 covers files a-d, flag 2 covers e-h. A move is 64*source+destination.
 */
public record Game(long white, long black, int whiteFlags, int blackFlags, int turn) {
    public static final Game START = new Game(0xff00L,0xff000000000000L,0,0,0);
    public static final int LEFT = 1, RIGHT = 2;
    private static final long A=0x0101010101010101L, H=0x8080808080808080L;
    private static void group(List<Integer> result, long pieces, int delta) {
        while(pieces!=0) {
            int from=Long.numberOfTrailingZeros(pieces);
            result.add(65*from+delta);
            pieces&=pieces-1;
        }
    }
    public List<Integer> moves() {
        List<Integer> result=new ArrayList<>(12);
        if(whiteFlags==3 || blackFlags==3) return result;
        long free=~(white|black);
        if(turn==0) {
            group(result,white & (free>>>8),8);
            group(result,white & ~A & (black>>>7),7);
            group(result,white & ~H & (black>>>9),9);
        } else {
            group(result,black & (free<<8),-8);
            group(result,black & ~A & (white<<9),-9);
            group(result,black & ~H & (white<<7),-7);
        }
        return result;
    }
    /** Only pass a legal move from moves(). */
    public Game play(int move) {
        int from=move>>>6, to=move&63;
        int flag=(to%8<4) ? LEFT : RIGHT;
        long src=1L<<from, dst=1L<<to;
        if(turn==0) return new Game((white^src)|(to>=56?0:dst),black & ~dst,
                whiteFlags|(to>=56?flag:0),blackFlags,1);
        return new Game(white & ~dst,(black^src)|(to<8?0:dst),whiteFlags,
                blackFlags|(to<8?flag:0),0);
    }
    /** Returns 0 for White, 1 for Black and -1 if play continues. */
    public int winner() {
        if(whiteFlags==3) return 0;
        if(blackFlags==3) return 1;
        return moves().isEmpty()?1-turn:-1;
    }
    private static String square(int i) {
        return ""+(char)('a'+i%8)+(i/8+1);
    }
    public static String notation(int move) {
        return square(move>>>6)+square(move&63);
    }
}
