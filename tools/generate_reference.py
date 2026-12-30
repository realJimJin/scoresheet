#!/usr/bin/env python3
"""Generate synthetic reference cases using python-chess 1.11.2 (optional dev tool)."""
import random
from pathlib import Path
import chess

def main():
    rng = random.Random(20261229)
    rows = []
    for game in range(12):
        board = chess.Board()
        moves = []
        for ply in range(64):
            if board.is_game_over(claim_draw=False):
                break
            move = rng.choice(sorted(board.legal_moves, key=lambda m: m.uci()))
            board.push(move)
            moves.append(move.uci())
            if ply in (7, 23, 47, 63):
                rows.append("\t".join([
                    f"synthetic-{game}-{ply+1}",
                    " ".join(moves),
                    board.fen(en_passant="fen"),
                    str(board.can_claim_threefold_repetition()).lower(),
                    " ".join(sorted(m.uci() for m in board.legal_moves))
                ]))
    # Independent paired oracle: same boundary FEN, same six recent plies,
    # same final FEN, but different repetition rights.
    tail = "b1c3 b8c6 g1f3 g8f6 c3b1 c6b8".split()
    pairs = [
        ("recent-window-threefold", "g1f3 g8f6 f3g1 f6g8 g1f3 g8f6 f3g1 f6g8", True, [2, 6, 14]),
        ("recent-window-twofold", "g1f3 g8f6 b1c3 b8c6 f3g1 f6g8 c3b1 c6b8", False, [2, 14]),
    ]
    boundaries, finals = [], []
    for name, prefix, expected, occurrences in pairs:
        board = chess.Board()
        history = [board.fen(en_passant="fen").split()[:4]]
        moves = prefix.split() + tail
        for index, uci in enumerate(moves, 1):
            assert not board.is_game_over(claim_draw=False)
            board.push_uci(uci)
            history.append(board.fen(en_passant="fen").split()[:4])
            if index == len(moves) - len(tail):
                boundaries.append(board.fen(en_passant="fen"))
        finals.append(board.fen(en_passant="fen"))
        assert board.can_claim_threefold_repetition() == expected
        assert [i for i, pos in enumerate(history) if pos == history[-1]] == occurrences
        rows.append("\t".join([name, " ".join(moves), finals[-1], str(expected).lower(),
                                " ".join(sorted(m.uci() for m in board.legal_moves))]))
    assert len(set(boundaries)) == len(set(finals)) == 1
    out = Path(__file__).resolve().parent.parent / "fixtures" / "reference.tsv"
    out.write_text("# id\tuci history\tfull FEN (raw ep)\tthreefold claim\tlegal UCI moves\n" + "\n".join(rows) + "\n")
    print(f"Generated {len(rows)} cases at {out}")
if __name__ == "__main__":
    main()
