"""Edit this file. Keep the public function signature and return a legal move."""
from game import moves, play

def evaluate(s):
    """Static value for the side to move. Improve this simple baseline."""
    w, b, fw, fb, turn = s
    score = 100*(w.bit_count()-b.bit_count()) + 160*(fw.bit_count()-fb.bit_count())
    return -score if turn else score

def search(s, depth, alpha, beta):
    legal = moves(s)
    if not legal:
        return -10000, None  # Our opponent has won.
    if depth == 0:
        return evaluate(s), None
    best, choice = -20000, legal[0]
    for m in legal:
        value = -search(play(s, m), depth-1, -beta, -alpha)[0]
        if value > best:
            best, choice = value, m
        alpha = max(alpha, best)
        if alpha >= beta:
            break
    return best, choice

def choose_move(state, remaining_ms):
    """remaining_ms is the available CPU time for the rest of this game."""
    return search(state, 2, -20000, 20000)[1]
