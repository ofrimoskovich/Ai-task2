"""Two Fronts. a1 is bit 0, h8 bit 63. White is 0, Black is 1.
A state is (white, black, white_flags, black_flags, turn). Flag bits: a-d=1, e-h=2.
Use moves(state), play(state, move), winner(state) and notation(move).
"""
START = (0xff00, 0xff000000000000, 0, 0, 0)
LEFT, RIGHT = 1, 2
A, H = 0x0101010101010101, 0x8080808080808080

def notation(move):
    def square(i):
        return "abcdefgh"[i % 8] + str(i // 8 + 1)
    return square(move >> 6) + square(move & 63)

def moves(s):
    """Return legal moves as integers (source * 64 + destination)."""
    w, b, fw, fb, side = s
    if fw == 3 or fb == 3:
        return []
    free = ~(w | b)
    if side == 0:
        groups = ((w & (free >> 8), 8), (w & ~A & (b >> 7), 7),
                  (w & ~H & (b >> 9), 9))
    else:
        groups = ((b & (free << 8), -8), (b & ~A & (w << 9), -9),
                  (b & ~H & (w << 7), -7))
    result = []
    for origins, step in groups:
        while origins:
            first = origins & -origins
            result.append((first.bit_length()-1)*65 + step)
            origins ^= first
    return result

def play(s, move):
    """Fast transition. The caller must choose a move returned by moves(s)."""
    w, b, fw, fb, side = s
    src, dst = move >> 6, move & 63
    target = 1 << dst
    flag = 1 if (dst % 8) < 4 else 2
    if side == 0:
        w ^= 1 << src
        if dst >= 56:
            fw |= flag
        else:
            w |= target
        return w, b & ~target, fw, fb, 1
    b ^= 1 << src
    if dst < 8:
        fb |= flag
    else:
        b |= target
    return w & ~target, b, fw, fb, 0

def winner(s):
    """0 White, 1 Black, None if the game continues."""
    if s[2] == 3: return 0
    if s[3] == 3: return 1
    return None if moves(s) else 1 - s[4]

def parse(s, text):
    for m in moves(s):
        if notation(m) == text:
            return m
    raise ValueError("Illegal move: " + repr(text))

def board(s):
    rows = []
    for r in reversed(range(8)):
        cells = ['W' if s[0] >> i & 1 else 'B' if s[1] >> i & 1 else '.'
                 for i in range(r*8, r*8+8)]
        rows.append(str(r+1)+'  '+' '.join(cells[:4])+' | '+' '.join(cells[4:]))
    return '\n'.join(rows + ['   a b c d | e f g h',
         f'Flags W={s[2]} B={s[3]}   Turn={"Black" if s[4] else "White"}'])
