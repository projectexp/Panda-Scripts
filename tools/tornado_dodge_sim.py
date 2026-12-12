#!/usr/bin/env python3
"""Deterministic grid simulation for the ReasonPS per-tick tornado dodge policy.

This mirrors the Java planner's cardinal movement, immediate danger map,
three-tick tornado projection, escape-exit scoring, and emergency fallback.
Run with: python tools/tornado_dodge_sim.py
"""
from dataclasses import dataclass

MOVES = ((1, 0), (-1, 0), (0, 1), (0, -1))


def chebyshev(a, b):
    return max(abs(a[0] - b[0]), abs(a[1] - b[1]))


@dataclass
class Arena:
    bounds: tuple
    walls: set

    def legal(self, p):
        x0, x1, y0, y1 = self.bounds
        return x0 <= p[0] <= x1 and y0 <= p[1] <= y1 and p not in self.walls


def choose_step(player, tornado, velocity, arena, failed=()):
    """Return the best one-tile move; re-run after every simulated game tick."""
    projected = (tornado[0] + 2 * velocity[0], tornado[1] + 2 * velocity[1])
    danger = set()
    for centre in (tornado, projected):
        for dx in range(-1, 2):
            for dy in range(-1, 2):
                danger.add((centre[0] + dx, centre[1] + dy))

    best_safe = best_emergency = None
    safe_score = emergency_score = float("-inf")
    for dx, dy in MOVES:
        candidate = (player[0] + dx, player[1] + dy)
        if not arena.legal(candidate):
            continue

        min_clearance = 99
        for tick in range(1, 4):
            future_base = (tornado[0] + velocity[0] * tick,
                           tornado[1] + velocity[1] * tick)
            future_damage = (future_base[0] + velocity[0] * 2,
                             future_base[1] + velocity[1] * 2)
            min_clearance = min(min_clearance,
                                chebyshev(candidate, future_base),
                                chebyshev(candidate, future_damage))

        exits = sum(1 for ex, ey in MOVES
                    if arena.legal((candidate[0] + ex, candidate[1] + ey)))
        score = min_clearance * 100 + exits * 8
        if candidate in danger or candidate in failed:
            if score > emergency_score:
                best_emergency, emergency_score = candidate, score
        elif score > safe_score:
            best_safe, safe_score = candidate, score

    return best_safe if best_safe is not None else best_emergency, danger


def simulate(name, player, tornado, velocities, arena, expected_moves=True):
    history = []
    for tick, velocity in enumerate(velocities):
        next_tile, danger = choose_step(player, tornado, velocity, arena)
        assert next_tile is not None, f"{name}: planner found no legal move on tick {tick}"
        if expected_moves:
            assert next_tile != player, f"{name}: planner did not issue a next step"
        history.append((player, tornado, next_tile, next_tile in danger))
        player = next_tile
        tornado = (tornado[0] + velocity[0], tornado[1] + velocity[1])
    unsafe = sum(1 for _, _, _, selected_in_danger in history if selected_in_danger)
    print(f"PASS {name}: {len(history)} ticks, {unsafe} emergency-in-danger selections")
    for before, threat, chosen, emergency in history:
        print(f"  player={before} tornado={threat} -> next={chosen}"
              f"{' [emergency]' if emergency else ''}")


def main():
    simulate("moving tornado / open arena", (5, 5), (10, 5),
             [(-1, 0)] * 10, Arena((0, 15, 0, 10), set()))
    simulate("corner escape", (1, 1), (5, 1),
             [(-1, 0)] * 8, Arena((0, 10, 0, 10), set()))
    walls = {(4, y) for y in range(0, 9)}
    simulate("wall blocks direct route", (2, 4), (7, 4),
             [(-1, 0)] * 8, Arena((0, 10, 0, 10), walls))
    simulate("tornado pauses and turns", (6, 5), (10, 5),
             [(0, 0), (0, 0), (-1, 0), (-1, 0), (-1, 0), (0, 1), (0, 1)],
             Arena((0, 12, 0, 10), set()))


if __name__ == "__main__":
    main()
