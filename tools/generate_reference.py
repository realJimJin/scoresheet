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
    out = Path(__file__).resolve().parent.parent / "fixtures" / "reference.tsv"
    out.write_text("# id\tuci history\tfull FEN (raw ep)\tthreefold claim\tlegal UCI moves\n" + "\n".join(rows) + "\n")
    print(f"Generated {len(rows)} cases at {out}")
if __name__ == "__main__":
    main()
