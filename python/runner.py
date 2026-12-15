"""Supplied adapter. One input line per decision. Diagnostics go to stderr."""
import sys, os
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from game import START, moves, play, notation


def main():
    if '--check' not in sys.argv: print('READY',flush=True)

    if '--check' in sys.argv:
        import agent
        s = START
        for _ in range(96):
            if not moves(s): break
            m = agent.choose_move(s, 2000)
            if m not in moves(s): raise ValueError('Illegal move')
            s = play(s,m)
        assert not moves(s)
        print('Self-play OK')
        return
    for line in sys.stdin:
        import agent
        a = list(map(int,line.split()))
        state = tuple(a[:5])
        move = agent.choose_move(state,a[5])
        if move not in moves(state): raise ValueError('Illegal move')
        print(notation(move), flush=True)
if __name__=='__main__': main()


